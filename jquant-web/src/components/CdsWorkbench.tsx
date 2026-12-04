import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  CdsCreditMode,
  CdsDateGenerationRule,
  CdsEngine,
  CdsPillar,
  CdsPreset,
  CdsQuoteConvention,
  CdsSide,
  CdsSingleNameRequest,
  CdsSingleNameResponse,
  OisBootstrapRequest,
} from '../types/api';

const CDS_TENORS = ['6M', '1Y', '2Y', '3Y', '5Y', '7Y', '10Y'];

/**
 * Illustrative USD senior single-name par-spread grid identical to the
 * service's `usd-snr-par-spreads-demo` preset. These are demo levels, not a
 * live market surface. Keeping the grid local means a fresh visit with a
 * session OIS curve can auto-analyze once without waiting for the preset
 * fetch. The preset endpoint can replace it later.
 */
const DEMO_PILLARS_BP: CdsPillarInput[] = [
  { tenor: '6M', parSpreadBp: 45 },
  { tenor: '1Y', parSpreadBp: 50 },
  { tenor: '2Y', parSpreadBp: 60 },
  { tenor: '3Y', parSpreadBp: 70 },
  { tenor: '5Y', parSpreadBp: 90 },
  { tenor: '7Y', parSpreadBp: 105 },
  { tenor: '10Y', parSpreadBp: 120 },
];

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

const CREDIT_INTERP_LABEL: Record<string, string> = {
  BACKWARD_FLAT: 'Backward-flat hazard',
  FLAT_HAZARD: 'Flat hazard',
};

const creditModeLabel = (mode: string) =>
  mode === 'FLAT_HAZARD' ? 'Flat hazard' : 'Par spreads';

const requestEngineLabel = (engine: CdsEngine) =>
  engine === 'MIDPOINT' ? 'Mid-point' : 'ISDA';

interface CdsPillarInput {
  tenor: string;
  parSpreadBp: number;
}

interface CdsForm {
  creditMode: CdsCreditMode;
  side: CdsSide;
  notional: number;
  tenor: string;
  /** 100 or 500 bp; used in STANDARD_UPFRONT quote mode. */
  runningCouponBp: number;
  /** Quoted par spread in bp; used in PAR_SPREAD quote mode. */
  parSpreadBpText: string;
  /** Decimal upfront rate; used in STANDARD_UPFRONT quote mode. */
  upfrontText: string;
  quoteConvention: CdsQuoteConvention;
  /** Percent, e.g. 40 for 40%. */
  recoveryPctText: string;
  engine: CdsEngine;
  dateGenerationRule: CdsDateGenerationRule;
  pillars: CdsPillarInput[];
  /** Flat hazard in bp; blank until the user explicitly enters one. */
  flatHazardBpText: string;
}

const defaultForm = (): CdsForm => ({
  creditMode: 'PAR_SPREADS',
  side: 'BUY_PROTECTION',
  notional: 10_000_000,
  tenor: '5Y',
  runningCouponBp: 100,
  parSpreadBpText: '90',
  upfrontText: '0',
  quoteConvention: 'STANDARD_UPFRONT',
  recoveryPctText: '40',
  engine: 'ISDA',
  dateGenerationRule: 'CDS',
  pillars: DEMO_PILLARS_BP.map((pillar) => ({ ...pillar })),
  flatHazardBpText: '',
});

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtPct = (n: number, digits = 4) => `${(n * 100).toFixed(digits)}%`;

const fmtBps = (n: number, digits = 2) => `${n.toFixed(digits)} bp`;

/** Positive decimal from a text field; null when blank or invalid. */
const parsePositive = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
};

/** Decimal upfront rate; blank is treated as zero. */
const upfrontDecimal = (text: string): number | null => {
  const parsed = text.trim() === '' ? 0 : Number(text);
  if (!Number.isFinite(parsed) || parsed <= -0.999 || parsed >= 0.999) return null;
  return parsed;
};

/** Percent text to a decimal recovery rate. */
const recoveryDecimal = (text: string): number | null => {
  const percent = parsePositive(text);
  if (percent == null || percent >= 99.9) return null;
  return percent / 100;
};

const pillarsValid = (pillars: CdsPillarInput[]): boolean => {
  if (pillars.length === 0) return false;
  const seen = new Set<string>();
  let previousIndex = -1;
  for (const pillar of pillars) {
    const tenor = pillar.tenor.trim().toUpperCase();
    const index = CDS_TENORS.indexOf(tenor);
    if (index < 0 || seen.has(tenor) || index <= previousIndex) return false;
    if (!Number.isFinite(pillar.parSpreadBp) || pillar.parSpreadBp < 0) return false;
    seen.add(tenor);
    previousIndex = index;
  }
  return true;
};

const rateToPercentText = (rate: number) => String(Number((rate * 100).toFixed(6)));

interface CdsWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. This tab never bootstraps, edits quotes, or falls back
   * to a flat discount curve when the session curve is absent.
   */
  sharedCurve: OisBootstrapRequest | null;
}

export const CdsWorkbench: React.FC<CdsWorkbenchProps> = ({ sharedCurve }) => {
  const [presets, setPresets] = useState<CdsPreset[]>([]);
  const [form, setForm] = useState<CdsForm>(defaultForm);
  const [result, setResult] = useState<CdsSingleNameResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null when the session curve or the
   * selected credit source is incomplete, so an invalid request is never
   * sent. The evaluation date is always the session curve as-of, and the
   * credit curve follows the curve currency.
   */
  const buildPayload = (
    ticket: CdsForm,
    curve: OisBootstrapRequest | null
  ): CdsSingleNameRequest | null => {
    if (!curve) return null;
    if (!Number.isFinite(ticket.notional) || ticket.notional <= 0) return null;
    if (!ticket.tenor.trim()) return null;

    const recovery = recoveryDecimal(ticket.recoveryPctText);
    if (recovery == null) return null;

    let runningCoupon: number;
    let upfront: number;
    if (ticket.quoteConvention === 'PAR_SPREAD') {
      const quotedParBp = parsePositive(ticket.parSpreadBpText);
      if (quotedParBp == null) return null;
      runningCoupon = quotedParBp / 10_000;
      upfront = 0;
    } else {
      runningCoupon = ticket.runningCouponBp / 10_000;
      const parsedUpfront = upfrontDecimal(ticket.upfrontText);
      if (parsedUpfront == null) return null;
      upfront = parsedUpfront;
    }

    let flatHazardRate: number | undefined;
    let wirePillars: CdsPillar[] | undefined;
    if (ticket.creditMode === 'FLAT_HAZARD') {
      const flatHazardBp = parsePositive(ticket.flatHazardBpText);
      if (flatHazardBp == null) return null;
      flatHazardRate = flatHazardBp / 10_000;
    } else {
      if (!pillarsValid(ticket.pillars)) return null;
      wirePillars = ticket.pillars.map((pillar) => ({
        tenor: pillar.tenor.trim().toUpperCase(),
        parSpread: pillar.parSpreadBp / 10_000,
      }));
    }

    return {
      evaluationDate: curve.evaluationDate,
      discountCurve: curve,
      creditMode: ticket.creditMode,
      creditCurve: {
        currency: curve.currency,
        recoveryRate: recovery,
        dayCounter: 'ACT_365F',
        interpolation: 'BACKWARD_FLAT',
        pillars: wirePillars,
      },
      flatHazardRate,
      side: ticket.side,
      notional: ticket.notional,
      tenor: ticket.tenor,
      runningCoupon,
      upfront,
      quoteConvention: ticket.quoteConvention,
      recoveryRate: recovery,
      engine: ticket.engine,
      dateGenerationRule: ticket.dateGenerationRule,
    };
  };

  const runAnalysis = async (payload: CdsSingleNameRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeSingleNameCds(payload);
      setResult(res);
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : 'Calculation failed');
    } finally {
      setLoading(false);
    }
  };

  const analyzeCurrent = () => {
    const payload = buildPayload(form, sharedCurve);
    if (!payload) return;
    void runAnalysis(payload);
  };

  useEffect(() => {
    api.getCdsPresets().then(setPresets).catch(() => {});
    // Auto-analyze once on mount only, and only when the request is already
    // valid. A session-curve change while this tab is open never auto-reprices;
    // the user must click Price & Analyze. App unmounts inactive tabs, so a
    // later visit is a fresh mount and may auto-analyze once.
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(defaultForm(), sharedCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const updateField = <K extends keyof CdsForm>(key: K, value: CdsForm[K]) => {
    setForm((prev) => ({ ...prev, [key]: value }));
  };

  const updatePillar = (index: number, patch: Partial<CdsPillarInput>) => {
    setForm((prev) => ({
      ...prev,
      pillars: prev.pillars.map((pillar, i) =>
        i === index ? { ...pillar, ...patch } : pillar
      ),
    }));
  };

  // The credit source changes what the price means, so a mode switch clears
  // the old result instead of relabelling it.
  const selectCreditMode = (next: CdsCreditMode) => {
    if (next === form.creditMode) return;
    setForm((prev) => ({ ...prev, creditMode: next }));
    setResult(null);
    setError(null);
  };

  // Standard upfront and par spread are different quote conventions; clear the
  // old result rather than showing it under the new convention.
  const selectQuoteConvention = (next: CdsQuoteConvention) => {
    if (next === form.quoteConvention) return;
    setForm((prev) => ({ ...prev, quoteConvention: next }));
    setResult(null);
    setError(null);
  };

  // The preset loads the demo pillar set and sample terms only. It keeps the
  // session curve and the current credit source (including FLAT_HAZARD), and
  // never fires a request.
  const applyPreset = (preset: CdsPreset) => {
    const request = preset.request;
    const presetPillars: CdsPillarInput[] = (request.creditCurve?.pillars ?? []).map(
      (pillar) => ({
        tenor: pillar.tenor.trim().toUpperCase(),
        parSpreadBp: Number((pillar.parSpread * 10_000).toFixed(4)),
      })
    );
    setForm((prev) => {
      const nextTenor = (request.tenor ?? prev.tenor).trim().toUpperCase();
      const matchingPillar = presetPillars.find(
        (pillar) => pillar.tenor === nextTenor
      );
      const presetCouponBp =
        request.runningCoupon != null
          ? Math.round(request.runningCoupon * 10_000)
          : prev.runningCouponBp;
      const presetRecovery =
        request.creditCurve?.recoveryRate ?? request.recoveryRate;
      return {
        ...prev,
        // Keep the user's credit source. Flat hazard stays flat hazard and
        // the loaded pillars wait for a later switch back to par spreads.
        creditMode: prev.creditMode,
        side:
          request.side === 'SELL_PROTECTION'
            ? 'SELL_PROTECTION'
            : 'BUY_PROTECTION',
        notional: request.notional > 0 ? request.notional : prev.notional,
        tenor: CDS_TENORS.includes(nextTenor) ? nextTenor : prev.tenor,
        runningCouponBp:
          presetCouponBp === 500 ? 500 : presetCouponBp === 100 ? 100 : prev.runningCouponBp,
        parSpreadBpText: matchingPillar
          ? String(matchingPillar.parSpreadBp)
          : prev.parSpreadBpText,
        upfrontText:
          request.upfront != null ? String(request.upfront) : prev.upfrontText,
        recoveryPctText:
          presetRecovery != null
            ? rateToPercentText(presetRecovery)
            : prev.recoveryPctText,
        engine:
          request.engine?.toUpperCase() === 'MIDPOINT' ? 'MIDPOINT' : 'ISDA',
        dateGenerationRule:
          request.dateGenerationRule?.toUpperCase() === 'CDS2015'
            ? 'CDS2015'
            : 'CDS',
        pillars: presetPillars.length > 0 ? presetPillars : prev.pillars,
      };
    });
    setResult(null);
    setError(null);
  };

  const curveMissing = !sharedCurve;
  const recovery = recoveryDecimal(form.recoveryPctText);
  const pillarsOk = pillarsValid(form.pillars);
  const flatHazardBp = parsePositive(form.flatHazardBpText);
  const creditMissing =
    form.creditMode === 'PAR_SPREADS' ? !pillarsOk : flatHazardBp == null;
  const quotedParBp = parsePositive(form.parSpreadBpText);
  const upfront = upfrontDecimal(form.upfrontText);
  const quoteValid =
    form.quoteConvention === 'PAR_SPREAD' ? quotedParBp != null : upfront != null;
  const canPrice =
    !curveMissing &&
    !creditMissing &&
    recovery != null &&
    quoteValid &&
    Number.isFinite(form.notional) &&
    form.notional > 0;

  const oisSummary = result?.discountCurve ?? null;
  const creditSummary = result?.creditCurve ?? null;

  const curveCurrency = oisSummary?.currency ?? sharedCurve?.currency ?? '—';
  const curveIndex = oisSummary?.overnightIndex ?? sharedCurve?.overnightIndex ?? '—';
  const curveInterpolation =
    oisSummary?.interpolation ?? sharedCurve?.interpolation ?? '—';
  const curveAsOf = oisSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const curveEnd = oisSummary?.curveEnd ?? '—';
  const curveSource = oisSummary
    ? oisSummary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const creditMode = creditSummary?.creditMode ?? form.creditMode;
  const creditRecovery = creditSummary?.recoveryRate ?? recovery;
  const creditInterpolation = creditSummary
    ? creditSummary.creditMode === 'FLAT_HAZARD'
      ? 'FLAT_HAZARD'
      : creditSummary.interpolation
    : form.creditMode === 'FLAT_HAZARD'
      ? 'FLAT_HAZARD'
      : 'BACKWARD_FLAT';
  const creditAsOf = creditSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const creditCurveEnd = creditSummary?.curveEnd ?? '—';
  const creditSource = creditSummary
    ? creditSummary.creditCurveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';
  const creditSize = creditSummary
    ? creditSummary.creditMode === 'FLAT_HAZARD'
      ? creditSummary.flatHazardRate != null
        ? `flat · ${fmtBps(creditSummary.flatHazardRate * 10_000, 1)}`
        : 'flat hazard'
      : `${creditSummary.pillarCount} pillars`
    : form.creditMode === 'FLAT_HAZARD'
      ? flatHazardBp != null
        ? `flat · ${fmtBps(flatHazardBp, 1)}`
        : 'flat hazard not entered'
      : `${form.pillars.length} pillars`;

  return (
    <div className="workbench-grid cds-grid">
      {/* Left: session OIS, credit source, standard CDS ticket */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>Single-Name CDS</h2>
          <span className="pill">
            {requestEngineLabel(form.engine)} · {form.dateGenerationRule}
          </span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Discount curve (required)</span>
            <span className="pill">Session OIS</span>
          </div>
          {sharedCurve ? (
            <p className="source-note">
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{sharedCurve.evaluationDate}</span> · attached from
              Yield Curves · used for discounting only
            </p>
          ) : (
            <p className="source-note warn">
              No bootstrapped curve in this session. Open <strong>Yield Curves</strong> and
              bootstrap one (the <span className="mono">USD SOFR</span> preset works as-is).
              This tab never falls back to a flat discount curve.
            </p>
          )}
        </div>

        {presets.length > 0 && (
          <>
            <div className="preset-row">
              {presets.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  className="preset-chip"
                  title={`${preset.description} · loads the pillar set and sample terms only`}
                  aria-label={`${preset.name}: ${preset.description}`}
                  onClick={() => applyPreset(preset)}
                >
                  {preset.name}
                </button>
              ))}
            </div>
            <p className="form-note preset-disclaimer">
              {presets[0].description}
            </p>
          </>
        )}

        <form
          className="param-form"
          onSubmit={(e) => {
            e.preventDefault();
            analyzeCurrent();
          }}
        >
          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Credit source (required)</span>
              <span
                className={`pill ${form.creditMode === 'PAR_SPREADS' ? '' : 'subtle'}`}
              >
                {form.creditMode === 'PAR_SPREADS'
                  ? 'Primary · par spreads'
                  : 'Secondary · flat hazard'}
              </span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.creditMode === 'PAR_SPREADS' ? 'active' : ''}
                onClick={() => selectCreditMode('PAR_SPREADS')}
              >
                Par-spread pillars
              </button>
              <button
                type="button"
                className={form.creditMode === 'FLAT_HAZARD' ? 'active' : ''}
                onClick={() => selectCreditMode('FLAT_HAZARD')}
              >
                Explicit flat hazard
              </button>
            </div>

            {form.creditMode === 'PAR_SPREADS' ? (
              <>
                <p className="source-note">
                  Demo 6M–10Y par-spread pillars, editable. Bootstrapped with
                  <span className="mono"> SpreadCdsHelper</span>. The session OIS curve is
                  never used as a hazard curve.
                </p>
                {!pillarsOk && (
                  <p className="source-note warn">
                    No valid par-spread pillar set. Price &amp; Analyze is disabled; this
                    tab never falls back to a flat hazard.
                  </p>
                )}
                <div className="cds-pillar-editor">
                  <div className="cds-pillar-head">
                    <span>Tenor</span>
                    <span>Par spread (bp)</span>
                  </div>
                  {form.pillars.map((pillar, index) => (
                    <div className="cds-pillar-input-row" key={`${index}-${pillar.tenor}`}>
                      <select
                        value={pillar.tenor}
                        onChange={(e) => updatePillar(index, { tenor: e.target.value })}
                      >
                        {CDS_TENORS.map((tenor) => (
                          <option key={tenor} value={tenor}>
                            {tenor}
                          </option>
                        ))}
                      </select>
                      <input
                        type="number"
                        step="1"
                        min={0}
                        value={pillar.parSpreadBp}
                        onChange={(e) =>
                          updatePillar(index, { parSpreadBp: Number(e.target.value) })
                        }
                      />
                    </div>
                  ))}
                </div>
              </>
            ) : (
              <>
                <p className="source-note">
                  Explicit flat hazard, secondary only. No pillar set is sent in this
                  mode. CS01 is not available because there is no par-spread curve to
                  bump.
                </p>
                <label>
                  <span>Flat Hazard (bp)</span>
                  <input
                    type="number"
                    step="1"
                    min={0}
                    placeholder="e.g. 125"
                    value={form.flatHazardBpText}
                    onChange={(e) => updateField('flatHazardBpText', e.target.value)}
                  />
                </label>
                {flatHazardBp == null && (
                  <p className="source-note warn">
                    Enter a positive flat hazard rate. Price &amp; Analyze is disabled;
                    there is no implicit flat hazard.
                  </p>
                )}
              </>
            )}
          </div>

          <div className="field-grid-2">
            <label>
              <span>Evaluation Date (curve as-of)</span>
              <input
                type="date"
                value={sharedCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Tenor</span>
              <select
                value={form.tenor}
                onChange={(e) => updateField('tenor', e.target.value)}
              >
                {CDS_TENORS.map((tenor) => (
                  <option key={tenor} value={tenor}>
                    {tenor}
                  </option>
                ))}
              </select>
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Protection Side</span>
              <select
                value={form.side}
                onChange={(e) => updateField('side', e.target.value as CdsSide)}
              >
                <option value="BUY_PROTECTION">Buy protection</option>
                <option value="SELL_PROTECTION">Sell protection</option>
              </select>
            </label>
            <label>
              <span>Notional</span>
              <input
                type="number"
                step="1000000"
                min={1}
                value={form.notional}
                onChange={(e) => updateField('notional', Number(e.target.value))}
              />
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Quote Convention</span>
              <select
                value={form.quoteConvention}
                onChange={(e) =>
                  selectQuoteConvention(e.target.value as CdsQuoteConvention)
                }
              >
                <option value="STANDARD_UPFRONT">Standard upfront</option>
                <option value="PAR_SPREAD">Par spread</option>
              </select>
            </label>
            <label>
              <span>Recovery (%)</span>
              <input
                type="number"
                step="1"
                min={0}
                max={99}
                value={form.recoveryPctText}
                onChange={(e) => updateField('recoveryPctText', e.target.value)}
              />
            </label>
          </div>

          {form.quoteConvention === 'STANDARD_UPFRONT' ? (
            <div className="field-grid-2">
              <label>
                <span>Running Coupon</span>
                <div className="segmented cols-2">
                  <button
                    type="button"
                    className={form.runningCouponBp === 100 ? 'active' : ''}
                    onClick={() => updateField('runningCouponBp', 100)}
                  >
                    100 bp
                  </button>
                  <button
                    type="button"
                    className={form.runningCouponBp === 500 ? 'active' : ''}
                    onClick={() => updateField('runningCouponBp', 500)}
                  >
                    500 bp
                  </button>
                </div>
              </label>
              <label>
                <span>Upfront (decimal; 0 = 0%)</span>
                <input
                  type="number"
                  step="0.001"
                  value={form.upfrontText}
                  onChange={(e) => updateField('upfrontText', e.target.value)}
                />
              </label>
            </div>
          ) : (
            <div className="field-grid-2">
              <label>
                <span>Quoted Par Spread (bp)</span>
                <input
                  type="number"
                  step="1"
                  min={0}
                  value={form.parSpreadBpText}
                  onChange={(e) => updateField('parSpreadBpText', e.target.value)}
                />
              </label>
              <label>
                <span>Upfront</span>
                <input type="number" value={0} disabled readOnly />
              </label>
            </div>
          )}

          <div className="field-grid-2">
            <label>
              <span>Engine</span>
              <select
                value={form.engine}
                onChange={(e) => updateField('engine', e.target.value as CdsEngine)}
              >
                <option value="ISDA">ISDA (default)</option>
                <option value="MIDPOINT">Mid-point</option>
              </select>
            </label>
            <label>
              <span>Date Generation</span>
              <select
                value={form.dateGenerationRule}
                onChange={(e) =>
                  updateField(
                    'dateGenerationRule',
                    e.target.value as CdsDateGenerationRule
                  )
                }
              >
                <option value="CDS">CDS (default)</option>
                <option value="CDS2015">CDS2015</option>
              </select>
            </label>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze CDS'}
          </button>
        </form>

        {curveMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a curve is bootstrapped in the Yield
            Curves tab. There is no silent flat-discount fallback.
          </p>
        )}

        {!curveMissing && creditMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a valid credit source is loaded:{' '}
            {form.creditMode === 'PAR_SPREADS'
              ? 'a par-spread pillar set is required (no silent flat-hazard fallback).'
              : 'a positive explicit flat hazard is required.'}
          </p>
        )}

        {!curveMissing && !creditMissing && recovery == null && (
          <p className="form-note source-footnote">
            Recovery must be between 0 and 99.9%.
          </p>
        )}

        {!curveMissing &&
          !creditMissing &&
          recovery != null &&
          !quoteValid && (
            <p className="form-note source-footnote">
              {form.quoteConvention === 'PAR_SPREAD'
                ? 'Quoted par spread must be a positive number of basis points.'
                : 'Upfront must be a finite decimal rate between -0.999 and 0.999.'}
            </p>
          )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, price / risk, legs, curve nodes, cash flows */}
      <section className="results-column">
        {sharedCurve && (
          <>
            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">OIS curve</span>
                <span className="prov-value mono">
                  {curveCurrency} · {curveIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">
                  {INTERP_LABEL[curveInterpolation] ?? curveInterpolation}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{curveAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{curveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">OIS source</span>
                <span className="prov-value">{curveSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">Credit mode</span>
                <span className="prov-value">{creditModeLabel(creditMode)}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Recovery</span>
                <span className="prov-value mono">
                  {creditRecovery != null ? fmtPct(creditRecovery, 2) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">
                  {CREDIT_INTERP_LABEL[creditInterpolation] ?? creditInterpolation}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve size</span>
                <span className="prov-value mono">{creditSize}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{creditAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{creditCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Credit source</span>
                <span className="prov-value">{creditSource}</span>
              </div>
            </div>
          </>
        )}

        {curveMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session curve required</div>
            <h3>No bootstrapped OIS curve in this session</h3>
            <p>
              Open the <strong>Yield Curves</strong> tab and bootstrap a curve. The{' '}
              <span className="mono">USD SOFR</span> preset loads and prices out of the box.
              The last successful bootstrap is attached here automatically as the discount
              curve.
            </p>
            <p className="muted">
              Quotes are never re-entered or re-bootstrapped on this tab. A CDS needs a
              rates curve and a separate credit curve; the session OIS curve is never used
              as a hazard curve, and there is no flat-discount fallback.
            </p>
          </div>
        )}

        {!curveMissing && creditMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Credit source required</div>
            <h3>
              {form.creditMode === 'PAR_SPREADS'
                ? 'No valid par-spread pillar set'
                : 'No explicit flat hazard entered'}
            </h3>
            <p>
              {form.creditMode === 'PAR_SPREADS'
                ? 'Load the demo pillar set or enter valid, increasing par spreads. Par-spread mode never falls back to a flat hazard.'
                : 'Enter a positive flat hazard in basis points. Flat hazard is used only in this explicit secondary mode.'}
            </p>
            <p className="muted">
              The session OIS curve supplies discounting only. The credit curve is always a
              separate input.
            </p>
          </div>
        )}

        {!curveMissing && !creditMissing && !result && (
          <div className="panel empty-state">
            <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
            <h3>{loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}</h3>
            <p className="muted">
              {loading
                ? 'The session curve and credit source are valid; the request is in flight.'
                : 'The ticket is valid. One POST sends the session OIS curve, the selected credit source, and the standard CDS terms above.'}
            </p>
          </div>
        )}

        {result && (
          <>
            <div className="bond-metrics-primary cds-metrics">
              <div className="metric-tile">
                <div className="metric-label">NPV</div>
                <div className="metric-value mono">{fmtMoney(result.npv)}</div>
                <div className="metric-note">
                  {result.side === 'SELL_PROTECTION' ? 'Sell' : 'Buy'} protection ·{' '}
                  <span className="mono">{fmtMoney(result.notional)}</span> notional
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair Spread</div>
                <div className="metric-value mono emerald">
                  {fmtBps(result.fairSpread * 10_000, 2)}
                </div>
                <div className="metric-note">par spread that sets NPV to zero</div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair Upfront</div>
                <div className="metric-value mono">{fmtPct(result.fairUpfront, 3)}</div>
                <div className="metric-note">fraction of notional · standard coupon</div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">
                  {result.quoteConvention === 'PAR_SPREAD'
                    ? 'Quoted Par'
                    : 'Quoted Upfront'}
                </div>
                <div className="metric-value mono">
                  {result.quoteConvention === 'PAR_SPREAD'
                    ? fmtBps(result.runningCoupon * 10_000, 1)
                    : fmtPct(result.upfront, 3)}
                </div>
                <div className="metric-note">
                  {result.quoteConvention === 'PAR_SPREAD'
                    ? 'par-spread quote · upfront 0'
                    : `${fmtBps(result.runningCoupon * 10_000, 0)} running coupon`}
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Credit Risk</h3>
                <span className="muted">{result.engine}</span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">CS01 · par-spread bump</span>
                  <span className="metric-v mono emerald">
                    {result.cs01 == null ? 'n/a' : fmtMoney(result.cs01)}
                  </span>
                  <span className="metric-note">
                    {result.cs01 == null
                      ? 'not available for flat-hazard credit'
                      : 'NPV change per +1 bp parallel par-spread bump'}
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Risky PV01</span>
                  <span className="metric-v mono">{fmtMoney(result.riskyPv01)}</span>
                  <span className="metric-note">official couponLegBPS · per 1 bp</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Conventional spread</span>
                  <span className="metric-v mono">
                    {result.conventionalSpread == null
                      ? '—'
                      : fmtBps(result.conventionalSpread * 10_000, 2)}
                  </span>
                  <span className="metric-note">
                    at ticket recovery {fmtPct(result.recoveryRate, 2)}
                  </span>
                </div>
                <div className="risk-cell quiet">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v">{result.engine}</span>
                  <span className="metric-note">
                    {result.dateGenerationRule} rule · {result.elapsedMs.toFixed(1)} ms
                  </span>
                </div>
              </div>
              <p className="form-note note-line">
                CS01 bumps every par-spread pillar by 1 bp and reprices the same ticket on
                an uncached credit curve. Risky PV01 is the official coupon-leg BPS and is
                shown for comparison.
              </p>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Leg Analytics</h3>
                <span className="muted">
                  {result.tenor ?? 'explicit maturity'} · {result.maturityDate}
                </span>
              </div>
              <div className="analytics-strip">
                <div className="analytics-cell">
                  <span className="metric-k">Premium Leg NPV</span>
                  <span className="metric-v mono">{fmtMoney(result.couponLegNpv)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Default Leg NPV</span>
                  <span className="metric-v mono">{fmtMoney(result.defaultLegNpv)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Upfront NPV</span>
                  <span className="metric-v mono">{fmtMoney(result.upfrontNpv)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Accrual Rebate NPV</span>
                  <span className="metric-v mono">{fmtMoney(result.accrualRebateNpv)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Recovery</span>
                  <span className="metric-v mono">{fmtPct(result.recoveryRate, 2)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Maturity</span>
                  <span className="metric-v mono">{result.maturityDate}</span>
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Credit Curve</h3>
                <span className="muted">
                  {creditSummary?.creditMode === 'FLAT_HAZARD'
                    ? 'flat hazard · no pillars'
                    : `${result.pillars.length} pillars · BackwardFlat · Act/365F`}
                </span>
              </div>
              <div className="cds-node-section">
                <span className="cds-node-label">Par-spread pillars</span>
                {result.pillars.length === 0 ? (
                  <p className="form-note">
                    No pillars were used in flat-hazard mode.
                  </p>
                ) : (
                  <div className="cds-node-row">
                    {result.pillars.map((pillar) => (
                      <span className="cds-node-chip" key={pillar.tenor}>
                        <span className="cds-node-tenor">{pillar.tenor}</span>
                        <span className="cds-node-value">
                          {fmtBps(pillar.parSpread * 10_000, 1)}
                        </span>
                      </span>
                    ))}
                  </div>
                )}
              </div>
              <div className="cds-node-section">
                <span className="cds-node-label">Hazard nodes</span>
                <div className="cds-node-row">
                  {result.hazardNodes.map((node) => (
                    <span className="cds-node-chip" key={node.date}>
                      <span className="cds-node-tenor">{node.date}</span>
                      <span className="cds-node-value">
                        {fmtBps(node.hazardRate * 10_000, 1)}
                      </span>
                    </span>
                  ))}
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Premium &amp; Settlement Cash Flows ({result.cashFlows.length})</h3>
                <span className="muted">Amount × discount factor × survival</span>
              </div>
              <div className="table-wrap">
                <table className="data-table cds-cashflow-table">
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>Payment Date</th>
                      <th>Type</th>
                      <th className="num">Amount</th>
                      <th className="num">Discount Factor</th>
                      <th className="num">Survival</th>
                      <th className="num">Present Value</th>
                    </tr>
                  </thead>
                  <tbody>
                    {result.cashFlows.map((cf) => (
                      <tr key={`${cf.index}-${cf.type}`}>
                        <td className="mono muted">{cf.index}</td>
                        <td className="mono">{cf.paymentDate}</td>
                        <td>
                          <span
                            className={`badge ${
                              cf.type === 'PREMIUM'
                                ? 'badge-cyan'
                                : cf.type === 'UPFRONT'
                                  ? 'badge-emerald'
                                  : 'badge-amber'
                            }`}
                          >
                            {cf.type}
                          </span>
                        </td>
                        <td className="num mono">{fmtMoney(cf.amount)}</td>
                        <td className="num mono">{cf.discountFactor.toFixed(6)}</td>
                        <td className="num mono">
                          {cf.survivalProbability.toFixed(6)}
                        </td>
                        <td className="num mono">{fmtMoney(cf.presentValue)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
