import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  OisBootstrapRequest,
  XccyCashFlowRow,
  XccyFxResetRow,
  XccyMode,
  XccyPreset,
  XccyRequest,
  XccyResponse,
  XccySide,
} from '../types/api';

const TENORS = ['6M', '1Y', '2Y', '3Y', '5Y', '7Y', '10Y', '15Y', '20Y', '30Y'];

const ESTR_TENORS = [
  '1M',
  '2M',
  '3M',
  '6M',
  '9M',
  '1Y',
  '18M',
  '2Y',
  '3Y',
  '4Y',
  '5Y',
  '7Y',
  '10Y',
  '12Y',
  '15Y',
  '20Y',
  '25Y',
  '30Y',
];

/**
 * Illustrative standalone ESTR OIS demo pillars, identical to the service's
 * `usd-eur-overnight-basis-demo` preset and the Yield Curves `eur-estr`
 * quotes. These are editable demo levels, not a cross-currency implied
 * discount curve and not live market data.
 */
const DEMO_ESTR_RATES = [
  0.0205, 0.0204, 0.0202, 0.0198, 0.0195, 0.0194, 0.0196, 0.0199, 0.0208,
  0.0216, 0.0223, 0.0235, 0.0248, 0.0255, 0.0262, 0.0268, 0.0266, 0.0262,
];

const DEFAULT_FX_SPOT = 1.1;
const DEFAULT_FX_SPOT_TEXT = '1.10';
const DEFAULT_USD_NOTIONAL = 10_000_000;

const rateToPercentText = (rate: number) =>
  String(Number((rate * 100).toFixed(6)));

const rateToBpText = (rate: number) =>
  String(Number((rate * 10_000).toFixed(6)));

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

const interpLabel = (interpolation: string) =>
  INTERP_LABEL[interpolation] ?? interpolation;

interface XccyPillarInput {
  tenor: string;
  /** Percent in the UI; sent as a decimal. */
  ratePctText: string;
}

const DEMO_ESTR_PILLARS: XccyPillarInput[] = ESTR_TENORS.map((tenor, index) => ({
  tenor,
  ratePctText: rateToPercentText(DEMO_ESTR_RATES[index]),
}));

const parsePositive = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
};

const parseFiniteNumber = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : null;
};

/** ESTR demo rate in percent; the service accepts (-5%, 30%) as decimals. */
const pillarRateDecimal = (text: string): number | null => {
  const percent = parseFiniteNumber(text);
  if (percent == null || percent <= -5 || percent >= 30) return null;
  return percent / 100;
};

const pillarsValid = (pillars: XccyPillarInput[]): boolean =>
  pillars.length === ESTR_TENORS.length &&
  pillars.every(
    (pillar, index) =>
      pillar.tenor === ESTR_TENORS[index] &&
      pillarRateDecimal(pillar.ratePctText) != null
  );

const isUsdSofrCurve = (curve: OisBootstrapRequest): boolean =>
  curve.currency.trim().toUpperCase() === 'USD' &&
  curve.overnightIndex.trim().toUpperCase() === 'SOFR';

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtBps = (n: number, digits = 2) => `${n.toFixed(digits)} bp`;

const fmtFx = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 4,
    maximumFractionDigits: 4,
  });

const fmtNotionalInput = (n: number) =>
  Number.isFinite(n) && n > 0 ? String(Number(n.toFixed(2))) : '';

/** Human FX convention label; the raw API enum never reaches UI copy. */
const fxConventionLabel = (convention: string) =>
  convention === 'DOMESTIC_PER_FOREIGN' ? 'USD per EUR' : convention;

const sideLabel = (side: string) =>
  side === 'PAY_DOMESTIC'
    ? 'Pay USD / receive EUR'
    : 'Pay EUR / receive USD';

const payLegLabel = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'Pay USD' : 'Pay EUR';

const receiveLegLabel = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'Receive EUR' : 'Receive USD';

const payLegCurrency = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'USD' : 'EUR';

const receiveLegCurrency = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'EUR' : 'USD';

/** Human mode label; the raw API enum never reaches UI copy. */
const modeLabel = (mode: string | null | undefined) =>
  mode === 'MARK_TO_MARKET' ? 'Mark-to-market' : 'Constant notional';

interface XccyForm {
  pillars: XccyPillarInput[];
  /** Required positive USD per EUR. Demo value only; never silently 1. */
  fxSpotText: string;
  usdNotional: number;
  eurNotionalText: string;
  /** Once the user edits EUR, the USD/FX sync stops. */
  eurOverridden: boolean;
  side: XccySide;
  /** Constant notional by default; MtM resets the USD domestic leg. */
  mode: XccyMode;
  tenor: string;
  /** Basis points in the UI; sent as a decimal. */
  foreignBasisBpText: string;
}

const defaultForm = (): XccyForm => ({
  pillars: DEMO_ESTR_PILLARS.map((pillar) => ({ ...pillar })),
  fxSpotText: DEFAULT_FX_SPOT_TEXT,
  usdNotional: DEFAULT_USD_NOTIONAL,
  eurNotionalText: fmtNotionalInput(DEFAULT_USD_NOTIONAL / DEFAULT_FX_SPOT),
  eurOverridden: false,
  side: 'PAY_FOREIGN',
  mode: 'CONSTANT_NOTIONAL',
  tenor: '5Y',
  foreignBasisBpText: '-25',
});

interface XccyWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. The XCCY tab never bootstraps and never falls back to a
   * flat discount curve or an FX of 1.
   */
  sharedCurve: OisBootstrapRequest | null;
}

interface XccyCashFlowTableProps {
  title: string;
  subtitle: string;
  rows: XccyCashFlowRow[];
}

const XccyCashFlowTable: React.FC<XccyCashFlowTableProps> = ({
  title,
  subtitle,
  rows,
}) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>{title}</h3>
      <span className="muted">{subtitle}</span>
    </div>
    <div className="table-wrap">
      <table className="data-table xccy-cashflow-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Payment Date</th>
            <th>Type</th>
            <th>Currency</th>
            <th className="num">Amount</th>
            <th className="num">Discount Factor</th>
            <th className="num">PV (Ccy)</th>
            <th className="num">PV (USD)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((cf) => (
            <tr key={`${title}-${cf.index}`}>
              <td className="mono muted">{cf.index}</td>
              <td className="mono">{cf.paymentDate}</td>
              <td>
                <span
                  className={`badge ${
                    cf.type === 'NOTIONAL_EXCHANGE'
                      ? 'badge-amber'
                      : 'badge-cyan'
                  }`}
                >
                  {cf.type}
                </span>
              </td>
              <td className="mono">{cf.currency}</td>
              <td className="num mono">{fmtMoney(cf.amount)}</td>
              <td className="num mono">{cf.discountFactor.toFixed(6)}</td>
              <td className="num mono">{fmtMoney(cf.presentValue)}</td>
              <td className="num mono">{fmtMoney(cf.presentValueUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  </div>
);

interface XccyFxResetTableProps {
  rows: XccyFxResetRow[];
  fixingDays: number | null | undefined;
}

const XccyFxResetTable: React.FC<XccyFxResetTableProps> = ({
  rows,
  fixingDays,
}) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>FX Resets ({rows.length})</h3>
      <span className="muted">USD domestic leg · projected</span>
    </div>
    <div className="table-wrap xccy-reset-wrap">
      <table className="data-table xccy-reset-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Reset Date</th>
            <th>Value Date</th>
            <th className="num">FX Rate (USD per EUR)</th>
            <th className="num">USD Notional</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((reset) => (
            <tr key={`reset-${reset.index}`}>
              <td className="mono muted">{reset.index}</td>
              <td className="mono">{reset.resetDate}</td>
              <td className="mono">{reset.valueDate}</td>
              <td className="num mono">{fmtFx(reset.fxRate)}</td>
              <td className="num mono">{fmtMoney(reset.notionalUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      The USD domestic leg resets each period while the EUR notional stays
      constant. Rates are projected <strong>USD per EUR</strong>; notionals are
      the reset USD amount for the following period
      {fixingDays != null
        ? `, with a ${fixingDays}-day fixing offset.`
        : '.'}
    </p>
  </div>
);

export const XccyWorkbench: React.FC<XccyWorkbenchProps> = ({
  sharedCurve,
}) => {
  const [presets, setPresets] = useState<XccyPreset[]>([]);
  const [form, setForm] = useState<XccyForm>(defaultForm);
  const [result, setResult] = useState<XccyResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null while the USD SOFR session
   * curve, the 18 EUR ESTR pillars, a positive FX spot, both notionals or
   * the basis are incomplete. Start and end are omitted on purpose: the
   * service locks the start to spot T+2 and applies the tenor.
   */
  const buildPayload = (
    ticket: XccyForm,
    curve: OisBootstrapRequest | null
  ): XccyRequest | null => {
    if (!curve || !isUsdSofrCurve(curve)) return null;
    if (!Number.isFinite(ticket.usdNotional) || ticket.usdNotional <= 0) {
      return null;
    }
    if (!TENORS.includes(ticket.tenor)) return null;
    if (!pillarsValid(ticket.pillars)) return null;

    const fxSpot = parsePositive(ticket.fxSpotText);
    const foreignNotional = parsePositive(ticket.eurNotionalText);
    const foreignBasisBp = parseFiniteNumber(ticket.foreignBasisBpText);
    if (fxSpot == null || foreignNotional == null || foreignBasisBp == null) {
      return null;
    }

    const quotes: { tenor: string; rate: number }[] = [];
    for (const pillar of ticket.pillars) {
      const rate = pillarRateDecimal(pillar.ratePctText);
      if (rate == null) return null;
      quotes.push({ tenor: pillar.tenor, rate });
    }

    return {
      evaluationDate: curve.evaluationDate,
      domesticCurve: curve,
      foreignCurve: {
        evaluationDate: curve.evaluationDate,
        currency: 'EUR',
        overnightIndex: 'ESTR',
        interpolation: 'LOG_LINEAR_DISCOUNT',
        settlementDays: 2,
        quotes,
      },
      fxSpot,
      fxQuoteConvention: 'DOMESTIC_PER_FOREIGN',
      side: ticket.side,
      mode: ticket.mode,
      domesticNotional: ticket.usdNotional,
      foreignNotional,
      tenor: ticket.tenor,
      foreignSpread: foreignBasisBp / 10_000,
      domesticSpread: 0,
      gearing: 1,
    };
  };

  const runAnalysis = async (payload: XccyRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeXccy(payload);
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
    api.getXccyPresets().then(setPresets).catch(() => {});
    // Auto-analyze once on mount only, and only when the ticket is already
    // valid. A session-curve change while this tab is open never auto-reprices;
    // the user must click Price & Analyze. App unmounts inactive tabs, so a
    // later visit is a fresh mount and may auto-analyze once.
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(defaultForm(), sharedCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const updatePillarRate = (index: number, value: string) => {
    setForm((prev) => ({
      ...prev,
      pillars: prev.pillars.map((pillar, i) =>
        i === index ? { ...pillar, ratePctText: value } : pillar
      ),
    }));
  };

  // USD notional and FX keep EUR in sync until the user edits EUR itself.
  const updateUsdNotional = (value: number) => {
    setForm((prev) => {
      const next = { ...prev, usdNotional: value };
      if (!prev.eurOverridden) {
        const fxSpot = parsePositive(prev.fxSpotText);
        next.eurNotionalText =
          fxSpot != null && Number.isFinite(value) && value > 0
            ? fmtNotionalInput(value / fxSpot)
            : '';
      }
      return next;
    });
  };

  const updateFxSpot = (value: string) => {
    setForm((prev) => {
      const next = { ...prev, fxSpotText: value };
      if (!prev.eurOverridden) {
        const fxSpot = parsePositive(value);
        next.eurNotionalText =
          fxSpot != null &&
          Number.isFinite(prev.usdNotional) &&
          prev.usdNotional > 0
            ? fmtNotionalInput(prev.usdNotional / fxSpot)
            : '';
      }
      return next;
    });
  };

  const updateEurNotional = (value: string) => {
    setForm((prev) => ({
      ...prev,
      eurNotionalText: value,
      eurOverridden: true,
    }));
  };

  // Side changes what the cash flows mean, so a switch clears the old result
  // instead of relabelling it. It never fires a request.
  const selectSide = (next: XccySide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  // Mode changes the instrument and the resetting leg, so a switch clears the
  // old result instead of relabelling it. It never fires a request.
  const selectMode = (next: XccyMode) => {
    if (next === form.mode) return;
    setForm((prev) => ({ ...prev, mode: next }));
    setResult(null);
    setError(null);
  };

  // Tenor changes the schedule, so the old result is cleared as well.
  const selectTenor = (next: string) => {
    if (next === form.tenor) return;
    setForm((prev) => ({ ...prev, tenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * The demo preset loads EUR pillars, FX, notionals, tenor and basis only.
   * It keeps the session curve and the user's side, resets EUR to USD/FX,
   * clears the override flag, restores constant notional and never fires a
   * request.
   */
  const applyPreset = (preset: XccyPreset) => {
    const request = preset.request;
    const fxSpot =
      request.fxSpot != null &&
      Number.isFinite(request.fxSpot) &&
      request.fxSpot > 0
        ? request.fxSpot
        : DEFAULT_FX_SPOT;
    const usdNotional =
      request.domesticNotional != null &&
      Number.isFinite(request.domesticNotional) &&
      request.domesticNotional > 0
        ? request.domesticNotional
        : DEFAULT_USD_NOTIONAL;
    const presetQuotes = request.foreignCurve?.quotes ?? [];

    setForm((prev) => ({
      ...prev,
      pillars: ESTR_TENORS.map((tenor) => {
        const quote = presetQuotes.find((q) => q.tenor === tenor);
        const existing = prev.pillars.find((p) => p.tenor === tenor);
        return {
          tenor,
          ratePctText:
            quote != null
              ? rateToPercentText(quote.rate)
              : existing?.ratePctText ?? '',
        };
      }),
      fxSpotText: fxSpot.toFixed(2),
      usdNotional,
      eurNotionalText: fmtNotionalInput(usdNotional / fxSpot),
      eurOverridden: false,
      tenor:
        request.tenor != null && TENORS.includes(request.tenor)
          ? request.tenor
          : prev.tenor,
      foreignBasisBpText:
        request.foreignSpread != null
          ? rateToBpText(request.foreignSpread)
          : prev.foreignBasisBpText,
      // Keep the user's side. Applying the demo must not force pay EUR.
      side: prev.side,
      // The preset is a constant-notional ticket; never auto-switch to MtM.
      mode: 'CONSTANT_NOTIONAL',
    }));
    setResult(null);
    setError(null);
  };

  const curveMissing = !sharedCurve;
  const curveMismatch = sharedCurve != null && !isUsdSofrCurve(sharedCurve);
  const pillarsOk = pillarsValid(form.pillars);
  const fxSpot = parsePositive(form.fxSpotText);
  const eurNotional = parsePositive(form.eurNotionalText);
  const foreignBasisBp = parseFiniteNumber(form.foreignBasisBpText);
  const usdNotionalOk =
    Number.isFinite(form.usdNotional) && form.usdNotional > 0;
  const tenorOk = TENORS.includes(form.tenor);

  const canPrice =
    !curveMissing &&
    !curveMismatch &&
    pillarsOk &&
    fxSpot != null &&
    eurNotional != null &&
    usdNotionalOk &&
    foreignBasisBp != null &&
    tenorOk;

  const missingInputs = [
    !pillarsOk ? '18 valid EUR ESTR pillars' : null,
    fxSpot == null ? 'a positive USD per EUR FX spot' : null,
    !usdNotionalOk || eurNotional == null
      ? 'positive USD and EUR notionals'
      : null,
    foreignBasisBp == null ? 'a finite EUR basis in bp' : null,
    !tenorOk ? 'a tenor' : null,
  ].filter((item): item is string => item != null);

  const domesticSummary = result?.domesticCurve ?? null;
  const foreignSummary = result?.foreignCurve ?? null;

  const domesticCurrency =
    domesticSummary?.currency ?? sharedCurve?.currency ?? 'USD';
  const domesticIndex =
    domesticSummary?.overnightIndex ?? sharedCurve?.overnightIndex ?? 'SOFR';
  const domesticInterpolation =
    domesticSummary?.interpolation ??
    sharedCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const domesticAsOf =
    domesticSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const domesticCurveEnd = domesticSummary?.curveEnd ?? '—';
  const domesticSource = domesticSummary
    ? domesticSummary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const foreignCurrency = foreignSummary?.currency ?? 'EUR';
  const foreignIndex = foreignSummary?.overnightIndex ?? 'ESTR';
  const foreignInterpolation =
    foreignSummary?.interpolation ?? 'LOG_LINEAR_DISCOUNT';
  const foreignAsOf =
    foreignSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const foreignCurveEnd = foreignSummary?.curveEnd ?? '—';
  const foreignSource = foreignSummary
    ? foreignSummary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const fxSpotDisplay = result?.fxSpot ?? fxSpot;
  const fxConvention = fxConventionLabel(
    result?.fxQuoteConvention ?? 'DOMESTIC_PER_FOREIGN'
  );

  return (
    <div className="workbench-grid xccy-grid">
      {/* Left: session USD SOFR, EUR ESTR demo pillars, FX, ticket terms */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>USD / EUR Cross-Currency Basis</h2>
          <span className="pill">{modeLabel(form.mode)} · overnight</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR domestic leg</span>
          </div>
          {sharedCurve ? (
            <p className="source-note">
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{sharedCurve.evaluationDate}</span> · used
              for USD discounting and the SOFR overnight forecast. Attached from the last
              successful bootstrap in <strong>Yield Curves</strong>.
            </p>
          ) : (
            <p className="source-note warn">
              No bootstrapped curve in this session. Open <strong>Yield Curves</strong> and
              bootstrap the <span className="mono">USD SOFR</span> preset. This tab never
              falls back to a flat discount curve.
            </p>
          )}
          {curveMismatch && sharedCurve && (
            <p className="source-note warn">
              The attached curve is{' '}
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>
              . XCCY is locked to a <span className="mono">USD SOFR</span> domestic curve
              versus <span className="mono">EUR ESTR</span>. Switch the Yield Curves preset
              to USD SOFR; pricing is disabled.
            </p>
          )}
        </div>

        <div className="xccy-mode-row">
          <div className="source-heading">
            <span className="source-label">Mode (required)</span>
            <span className="pill">Notional treatment</span>
          </div>
          <div className="segmented cols-2 xccy-mode">
            <button
              type="button"
              className={form.mode === 'CONSTANT_NOTIONAL' ? 'active' : ''}
              onClick={() => selectMode('CONSTANT_NOTIONAL')}
            >
              Constant notional
            </button>
            <button
              type="button"
              className={form.mode === 'MARK_TO_MARKET' ? 'active' : ''}
              onClick={() => selectMode('MARK_TO_MARKET')}
            >
              Mark-to-market
            </button>
          </div>
          <p className="source-note xccy-mode-note">
            {form.mode === 'MARK_TO_MARKET'
              ? 'USD domestic leg resets each period; the EUR notional stays constant and the EUR leg keeps the quoted basis. Changing mode clears the previous result.'
              : 'USD and EUR notionals stay fixed through the life of the swap. Changing mode clears the previous result.'}
          </p>
        </div>

        {presets.length > 0 && (
          <>
            <div className="preset-row">
              {presets.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  className="preset-chip"
                  title={`${preset.description} · loads demo EUR pillars, FX, notionals, tenor and basis; keeps your side and restores constant notional`}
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
              <span className="source-label">Foreign EUR ESTR OIS (required)</span>
              <span className="pill">Standalone demo</span>
            </div>
            <p className="source-note">
              Editable EUR ESTR OIS quote grid in percent. This is a standalone ESTR OIS
              demo curve, <strong>not</strong> a cross-currency implied discount curve.
              It is not live market data.
            </p>
            <div className="quote-table-wrap xccy-pillar-wrap">
              <table className="data-table quote-table">
                <thead>
                  <tr>
                    <th>Tenor</th>
                    <th>ESTR OIS %</th>
                  </tr>
                </thead>
                <tbody>
                  {form.pillars.map((pillar, index) => (
                    <tr key={pillar.tenor}>
                      <td className="mono">{pillar.tenor}</td>
                      <td>
                        <input
                          type="number"
                          step="0.0001"
                          value={pillar.ratePctText}
                          onChange={(e) =>
                            updatePillarRate(index, e.target.value)
                          }
                          aria-label={`${pillar.tenor} ESTR OIS rate percent`}
                        />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <p className="source-note source-footnote">
              Blank or out-of-range pillars disable pricing. The foreign curve always uses
              the session as-of date and the service's joint schedule.
            </p>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Evaluation Date (session as-of)</span>
              <input
                type="date"
                value={sharedCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Start Date (locked)</span>
              <input type="text" value="Spot (T+2)" disabled readOnly />
            </label>
          </div>

          <p className="form-note source-footnote">
            Evaluation is locked to the session curve as-of. The start is locked to spot
            T+2 on the joint US SOFR / TARGET calendar; there is no start-date picker. The
            effective start and end are shown from the results.
          </p>

          <div className="field-grid-2">
            <label>
              <span>Tenor</span>
              <select
                value={form.tenor}
                onChange={(e) => selectTenor(e.target.value)}
              >
                {TENORS.map((tenor) => (
                  <option key={tenor} value={tenor}>
                    {tenor}
                  </option>
                ))}
              </select>
            </label>
            <label>
              <span>FX Spot (USD per EUR, required)</span>
              <input
                type="number"
                step="0.0001"
                min={0}
                value={form.fxSpotText}
                onChange={(e) => updateFxSpot(e.target.value)}
              />
            </label>
          </div>

          <p className="source-note">
            <strong>USD per EUR</strong> demo FX spot, not a live feed. A blank or
            non-positive value disables pricing; there is no silent FX = 1 fallback.
          </p>

          <div className="field-grid-2">
            <label>
              <span>USD Notional (domestic)</span>
              <input
                type="number"
                step="any"
                min={1}
                value={form.usdNotional}
                onChange={(e) => updateUsdNotional(Number(e.target.value))}
              />
            </label>
            <label>
              <span>EUR Notional (foreign)</span>
              <input
                type="number"
                step="any"
                min={0}
                value={form.eurNotionalText}
                onChange={(e) => updateEurNotional(e.target.value)}
              />
            </label>
          </div>

          <p className="source-note">
            EUR defaults to USD / FX and stays in sync while you change USD or FX. Editing
            EUR overrides that link, so unmatched notionals are allowed. Applying the demo
            preset resets EUR to USD / FX.
          </p>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">Which leg you pay</span>
            </div>
            <div className="segmented cols-2 xccy-side">
              <button
                type="button"
                className={form.side === 'PAY_FOREIGN' ? 'active' : ''}
                onClick={() => selectSide('PAY_FOREIGN')}
              >
                Pay EUR / receive USD
              </button>
              <button
                type="button"
                className={form.side === 'PAY_DOMESTIC' ? 'active' : ''}
                onClick={() => selectSide('PAY_DOMESTIC')}
              >
                Pay USD / receive EUR
              </button>
            </div>
            <p className="source-note">
              Default: pay EUR / receive USD. Changing the side clears the previous result.
            </p>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Basis (required)</span>
              <span className="pill">EUR leg spread</span>
            </div>
            <label>
              <span>EUR Basis Spread (bp, pay foreign leg)</span>
              <input
                type="number"
                step="1"
                value={form.foreignBasisBpText}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    foreignBasisBpText: e.target.value,
                  }))
                }
              />
            </label>
            <p className="source-note">
              Quoted in basis points ({form.foreignBasisBpText || '—'} bp, sent as a
              decimal). Negative means the EUR payer receives the basis. USD spread stays at
              0 bp and gearing at 1.00× as hidden defaults.
            </p>
          </div>

          <div className="xccy-action-bar">
            <button
              type="submit"
              className={`primary-btn${loading ? ' is-loading' : ''}`}
              disabled={loading || !canPrice}
              aria-busy={loading}
            >
              {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze XCCY'}
            </button>
          </div>
        </form>

        {curveMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a USD SOFR curve is bootstrapped in the
            Yield Curves tab. There is no silent flat-discount fallback.
          </p>
        )}

        {!curveMissing && curveMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-USD SOFR session curve. The service
            would reject this pair with HTTP 400.
          </p>
        )}

        {!curveMissing && !curveMismatch && missingInputs.length > 0 && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the ticket is complete: {missingInputs.join(', ')}.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, NPV / fair basis, legs and cash flows */}
      <section className="results-column">
        {sharedCurve && (
          <>
            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">USD OIS</span>
                <span className="prov-value mono">
                  {domesticCurrency} · {domesticIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">
                  {interpLabel(domesticInterpolation)}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{domesticAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{domesticCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{domesticSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">EUR OIS</span>
                <span className="prov-value mono">
                  {foreignCurrency} · {foreignIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">
                  {interpLabel(foreignInterpolation)}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{foreignAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{foreignCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{foreignSource}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">FX spot</span>
                <span className="prov-value mono">
                  USD per EUR{' '}
                  {fxSpotDisplay != null ? fmtFx(fxSpotDisplay) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">FX convention</span>
                <span className="prov-value mono">{fxConvention}</span>
              </div>
            </div>
          </>
        )}

        {curveMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session curve required</div>
            <h3>No bootstrapped OIS curve in this session</h3>
            <p>
              Open the <strong>Yield Curves</strong> tab and bootstrap the{' '}
              <span className="mono">USD SOFR</span> preset. The last successful bootstrap
              is attached here automatically as the USD domestic leg.
            </p>
            <p className="muted">
              The EUR ESTR curve stays a separate standalone demo OIS curve. There is no
              flat-discount, flat-foreign-curve or FX = 1 fallback.
            </p>
          </div>
        )}

        {!curveMissing && curveMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD SOFR required</div>
            <h3>The attached session curve is not USD SOFR</h3>
            <p>
              This ticket is locked to a <span className="mono">USD SOFR</span> domestic
              leg. The attached curve is{' '}
              <span className="mono">
                {sharedCurve?.currency} {sharedCurve?.overnightIndex}
              </span>
              .
            </p>
            <p className="muted">
              Switch to the <span className="mono">USD SOFR</span> preset in Yield Curves,
              bootstrap it, then return here. Pricing is disabled until then.
            </p>
          </div>
        )}

        {!curveMissing && !curveMismatch && missingInputs.length > 0 && (
          <div className="panel empty-state">
            <div className="empty-kicker">Ticket incomplete</div>
            <h3>Complete the required inputs to price</h3>
            <p>Missing or invalid: {missingInputs.join(', ')}.</p>
            <p className="muted">
              The EUR curve is an editable standalone ESTR OIS demo. FX, basis and pillars
              are ticket inputs, never live market data.
            </p>
          </div>
        )}

        {!curveMissing &&
          !curveMismatch &&
          missingInputs.length === 0 &&
          !result && (
            <div className="panel empty-state">
              <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
              <h3>
                {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}
              </h3>
              <p className="muted">
                {loading
                  ? 'The session USD SOFR curve and the EUR ESTR demo ticket are valid; the request is in flight.'
                  : 'The ticket is valid. One POST sends the session USD SOFR curve, the editable EUR ESTR demo curve, FX and the terms above.'}
              </p>
            </div>
          )}

        {result && (
          <>
            <div className="bond-metrics-primary">
              <div className="metric-tile">
                <div className="metric-label">NPV (USD)</div>
                <div className="metric-value mono">{fmtMoney(result.npv)}</div>
                <div className="metric-note">
                  {sideLabel(result.side)} · USD{' '}
                  <span className="mono">{fmtMoney(result.domesticNotional)}</span> / EUR{' '}
                  <span className="mono">{fmtMoney(result.foreignNotional)}</span>
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair EUR Basis</div>
                <div className="metric-value mono emerald">
                  {fmtBps(result.fairForeignSpread * 10_000, 2)}
                </div>
                <div className="metric-note">
                  par EUR spread over ESTR · always quoted in bp
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair USD Spread</div>
                <div className="metric-value mono">
                  {fmtBps(result.fairDomesticSpread * 10_000, 2)}
                </div>
                <div className="metric-note">
                  par USD spread over SOFR · engine {result.engine}
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Legs &amp; Execution</h3>
                <span className="muted">
                  {modeLabel(result.mode)} · {result.engine}
                </span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">USD IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.usdIr01)}
                  </span>
                  <span className="metric-note">+1bp USD SOFR zero · USD</span>
                </div>
                <div className="risk-cell hero">
                  <span className="metric-k">EUR IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.eurIr01)}
                  </span>
                  <span className="metric-note">+1bp EUR ESTR zero · USD</span>
                </div>
                <div className="risk-cell hero">
                  <span className="metric-k">FX delta · per 1%</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.fxDeltaUsd)}
                  </span>
                  <span className="metric-note">spot × 1.01 · USD book NPV</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">
                    {payLegLabel(result.side)} Leg NPV
                  </span>
                  <span className="metric-v mono">
                    {fmtMoney(result.payLegNpvUsd)}
                  </span>
                  <span className="metric-note">
                    USD · signed API value ·{' '}
                    <span className="mono">
                      {fmtMoney(result.payLegNpvInCcy)}{' '}
                      {payLegCurrency(result.side)}
                    </span>{' '}
                    in currency
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">
                    {receiveLegLabel(result.side)} Leg NPV
                  </span>
                  <span className="metric-v mono">
                    {fmtMoney(result.receiveLegNpvUsd)}
                  </span>
                  <span className="metric-note">
                    USD · signed API value ·{' '}
                    <span className="mono">
                      {fmtMoney(result.receiveLegNpvInCcy)}{' '}
                      {receiveLegCurrency(result.side)}
                    </span>{' '}
                    in currency
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v">{result.engine}</span>
                  <span className="metric-note">
                    {result.mode === 'MARK_TO_MARKET'
                      ? 'mark-to-market · USD resets each period'
                      : 'constant notional · overnight compounding'}
                  </span>
                </div>
                <div className="risk-cell quiet">
                  <span className="metric-k">Elapsed</span>
                  <span className="metric-v mono">
                    {result.elapsedMs.toFixed(1)} ms
                  </span>
                  <span className="metric-note">
                    {result.tenor ?? 'explicit maturity'}
                  </span>
                </div>
              </div>

              <div className="analytics-strip xccy-analytics">
                <div className="analytics-cell">
                  <span className="metric-k">Effective Start</span>
                  <span className="metric-v mono">{result.startDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Effective End</span>
                  <span className="metric-v mono">{result.endDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Tenor</span>
                  <span className="metric-v mono">
                    {result.tenor ?? '—'}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">FX Spot</span>
                  <span className="metric-v mono">{fmtFx(result.fxSpot)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Ticket Side</span>
                  <span className="metric-v xccy-side-value">
                    {sideLabel(result.side)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Notionals</span>
                  <span className="metric-v mono xccy-notional-pair">
                    USD {fmtMoney(result.domesticNotional)} · EUR{' '}
                    {fmtMoney(result.foreignNotional)}
                  </span>
                </div>
              </div>

              <p className="form-note note-line">
                {sideLabel(result.side)} · EUR basis{' '}
                <span className="mono">
                  {fmtBps(result.foreignSpread * 10_000, 1)}
                </span>{' '}
                · USD spread{' '}
                <span className="mono">
                  {fmtBps(result.domesticSpread * 10_000, 1)}
                </span>{' '}
                · gearing <span className="mono">{result.gearing.toFixed(2)}×</span> ·{' '}
                {fxConvention}. The leg NPVs are the signed values returned by
                the API.
              </p>
            </div>

            {result.usdBucketedIr01.length > 0 && result.eurBucketedIr01.length > 0 && (
              <div className="panel">
                <div className="panel-title-row">
                  <h3>Bucketed IR01 · per 1bp</h3>
                  <span className="muted">USD SOFR · EUR ESTR key rates</span>
                </div>
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Tenor</th>
                        <th className="num">USD IR01</th>
                        <th className="num">EUR IR01</th>
                      </tr>
                    </thead>
                    <tbody>
                      {result.usdBucketedIr01.map((usdRow, i) => {
                        const eurRow = result.eurBucketedIr01[i];
                        return (
                          <tr key={usdRow.tenor}>
                            <td className="mono">{usdRow.tenor}</td>
                            <td className="num mono emerald">{fmtMoney(usdRow.ir01)}</td>
                            <td className="num mono accent">
                              {fmtMoney(eurRow?.ir01 ?? 0)}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </div>
            )}

            {result.mode === 'MARK_TO_MARKET' &&
              (result.fxResets?.length ?? 0) > 0 && (
                <XccyFxResetTable
                  rows={result.fxResets ?? []}
                  fixingDays={result.fxResetFixingDays}
                />
              )}

            <XccyCashFlowTable
              title={`${payLegLabel(result.side)} Cash Flows (${result.payLegCashFlows.length})`}
              subtitle={`${sideLabel(result.side)} · signed API amounts`}
              rows={result.payLegCashFlows}
            />

            <XccyCashFlowTable
              title={`${receiveLegLabel(result.side)} Cash Flows (${result.receiveLegCashFlows.length})`}
              subtitle={`${sideLabel(result.side)} · signed API amounts`}
              rows={result.receiveLegCashFlows}
            />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">
                <span className="mono">NOTIONAL_EXCHANGE</span> rows are the initial and
                final principal exchanges; <span className="mono">INTEREST</span> rows are
                the overnight coupon flows. Amounts and present values are the signed API
                values and are not re-signed in the UI.
              </p>
              {result.mode === 'MARK_TO_MARKET' && (
                <p className="form-note source-footnote">
                  USD resetting-leg cash flows use the engine-projected reset notionals;
                  the EUR coupons stay on the constant EUR notional. FX resets are ticket
                  projections, not historical fixings.
                </p>
              )}
              <p className="form-note source-footnote">
                No live FX feed: the {fmtFx(result.fxSpot)} USD per EUR spot is a demo
                ticket input. The EUR ESTR curve is an editable standalone OIS demo, not a
                cross-currency implied discount curve.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
