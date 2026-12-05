import React, { useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  EuropeanSwaptionRequest,
  EuropeanSwaptionResponse,
  OisBootstrapRequest,
  SwaptionPreset,
  SwaptionSide,
  SwaptionVolatilityType,
  SwaptionVolSurfaceSpec,
  VolMode,
} from '../types/api';

const OPTION_TENORS = ['1M', '3M', '6M', '1Y', '2Y', '3Y', '5Y', '7Y', '10Y'];
const SWAP_TENORS = ['1Y', '2Y', '3Y', '5Y', '7Y', '10Y', '15Y', '20Y', '30Y'];

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
  LINEAR: 'Linear',
};

const VOL_TYPE_LABEL: Record<string, string> = {
  NORMAL: 'Normal',
  SHIFTED_LOGNORMAL: 'Shifted lognormal',
};

const ENGINE_LABEL: Record<string, string> = {
  BachelierSwaptionEngine: 'Bachelier · normal',
  BlackSwaptionEngine: 'Black · shifted lognormal',
};

const engineLabel = (engine: string) => ENGINE_LABEL[engine] ?? engine;

/**
 * Illustrative grid identical to the service's `usd-sofr-atm-normal-demo`
 * preset: 9 option tenors x 9 swap tenors, 82-113 bp. It is demo data, not a
 * live market surface. Keeping it local means a fresh visit with a session
 * curve can auto-analyze once without waiting for the preset fetch.
 */
const buildDemoSurface = (): SwaptionVolSurfaceSpec => {
  const optionBaseBp = [105, 103, 101, 99, 97, 95, 92, 90, 88];
  const swapDeltaBp = [8, 6, 5, 2, 0, -2, -4, -5, -6];
  return {
    volatilityType: 'NORMAL',
    interpolation: 'BILINEAR',
    dayCounter: 'ACT_365F',
    businessDayConvention: 'MODIFIED_FOLLOWING',
    optionTenors: [...OPTION_TENORS],
    swapTenors: [...SWAP_TENORS],
    volatilities: optionBaseBp.map((base) =>
      swapDeltaBp.map((delta) => (base + delta) / 10_000)
    ),
    flatExtrapolation: false,
  };
};

interface SwaptionForm {
  optionTenor: string;
  swapTenor: string;
  side: SwaptionSide;
  notional: number;
  strikeText: string;
  marketPremiumText: string;
  volatilityType: SwaptionVolatilityType;
  volSurface: SwaptionVolSurfaceSpec | null;
  flatExtrapolation: boolean;
  /** Normal vol in bp; shifted-lognormal vol in percent. */
  constantVolText: string;
}

const DEFAULT_FORM: SwaptionForm = {
  optionTenor: '5Y',
  swapTenor: '10Y',
  side: 'PAYER',
  notional: 10_000_000,
  strikeText: '',
  marketPremiumText: '',
  volatilityType: 'NORMAL',
  volSurface: buildDemoSurface(),
  flatExtrapolation: false,
  constantVolText: '90',
};

const defaultConstantText = (type: SwaptionVolatilityType) =>
  type === 'NORMAL' ? '90' : '0.900';

const formatConstantVol = (decimal: number, type: SwaptionVolatilityType) =>
  type === 'NORMAL' ? (decimal * 10_000).toFixed(2) : (decimal * 100).toFixed(3);

const fmtNum = (n: number, digits = 4) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  });

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtPct = (n: number, digits = 4) => `${(n * 100).toFixed(digits)}%`;

const fmtBps = (n: number, digits = 2) => `${n.toFixed(digits)} bp`;

/** Blank -> undefined, non-numeric -> null (invalid). */
const parseOptionalNumber = (text: string): number | undefined | null => {
  if (text.trim() === '') return undefined;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : null;
};

const constantVolDecimal = (
  text: string,
  type: SwaptionVolatilityType
): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  if (!Number.isFinite(parsed) || parsed <= 0) return null;
  return type === 'NORMAL' ? parsed / 10_000 : parsed / 100;
};

const hasMatrix = (
  surface: SwaptionVolSurfaceSpec | null | undefined
): surface is SwaptionVolSurfaceSpec => {
  if (!surface) return false;
  const hasTenors =
    (surface.optionTenors?.length ?? 0) > 0 && (surface.swapTenors?.length ?? 0) > 0;
  if (!hasTenors) return false;
  return (surface.volatilities?.length ?? 0) > 0 || (surface.quotes?.length ?? 0) > 0;
};

const matrixSize = (surface: SwaptionVolSurfaceSpec | null) =>
  surface?.optionTenors?.length && surface?.swapTenors?.length
    ? `${surface.optionTenors.length} × ${surface.swapTenors.length}`
    : '—';

const matrixRange = (surface: SwaptionVolSurfaceSpec | null) => {
  const options = surface?.optionTenors ?? [];
  const swaps = surface?.swapTenors ?? [];
  if (options.length === 0 || swaps.length === 0) return 'no grid';
  return `${options[0]}–${options[options.length - 1]} options × ${swaps[0]}–${
    swaps[swaps.length - 1]
  } swaps`;
};

interface SwaptionWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. This tab never bootstraps, edits quotes, or falls back
   * to a flat curve or a constant vol when the session curve is absent.
   */
  sharedCurve: OisBootstrapRequest | null;
}

export const SwaptionWorkbench: React.FC<SwaptionWorkbenchProps> = ({ sharedCurve }) => {
  const [presets, setPresets] = useState<SwaptionPreset[]>([]);
  const [volMode, setVolMode] = useState<VolMode>('ATM_MATRIX');
  const [form, setForm] = useState<SwaptionForm>(DEFAULT_FORM);
  const [result, setResult] = useState<EuropeanSwaptionResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null when the ticket is incomplete,
   * so an invalid request is never sent. The evaluation date is always the
   * session curve as-of; the vol surface is echoed with the same date and the
   * curve currency.
   */
  const buildPayload = (
    ticket: SwaptionForm,
    mode: VolMode,
    curve: OisBootstrapRequest | null
  ): EuropeanSwaptionRequest | null => {
    if (!curve) return null;
    if (!ticket.optionTenor || !ticket.swapTenor) return null;
    if (!Number.isFinite(ticket.notional) || ticket.notional <= 0) return null;

    const strike = parseOptionalNumber(ticket.strikeText);
    if (strike === null) return null;
    const marketPremium = parseOptionalNumber(ticket.marketPremiumText);
    if (marketPremium === null) return null;

    const evaluationDate = curve.evaluationDate;
    const common = {
      evaluationDate,
      discountCurve: curve,
      optionTenor: ticket.optionTenor,
      swapTenor: ticket.swapTenor,
      side: ticket.side,
      notional: ticket.notional,
      strike,
      marketPremium,
    };

    if (mode === 'CONSTANT') {
      const constantVolatility = constantVolDecimal(
        ticket.constantVolText,
        ticket.volatilityType
      );
      if (constantVolatility == null) return null;
      return {
        ...common,
        volMode: 'CONSTANT',
        constantVolatility,
        // Convention-only surface: grid fields must be omitted in CONSTANT mode.
        volSurface: {
          evaluationDate,
          currency: curve.currency,
          volatilityType: ticket.volatilityType,
          interpolation: 'CONSTANT',
          dayCounter: 'ACT_365F',
          businessDayConvention: 'MODIFIED_FOLLOWING',
        },
      };
    }

    if (!hasMatrix(ticket.volSurface)) return null;
    const wireSurface: SwaptionVolSurfaceSpec = {
      ...ticket.volSurface,
      evaluationDate,
      currency: curve.currency,
      volatilityType: ticket.volatilityType,
      interpolation: ticket.volSurface.interpolation ?? 'BILINEAR',
      flatExtrapolation: ticket.flatExtrapolation,
    };
    if (ticket.volatilityType === 'NORMAL') {
      // Shifts are only meaningful for shifted-lognormal; never send them with
      // a Normal convention.
      wireSurface.shift = undefined;
      wireSurface.shifts = undefined;
    }
    return { ...common, volMode: 'ATM_MATRIX', volSurface: wireSurface };
  };

  const runAnalysis = async (payload: EuropeanSwaptionRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeEuropeanSwaption(payload);
      setResult(res);
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : 'Calculation failed');
    } finally {
      setLoading(false);
    }
  };

  const analyzeCurrent = () => {
    const payload = buildPayload(form, volMode, sharedCurve);
    if (!payload) return;
    void runAnalysis(payload);
  };

  useEffect(() => {
    api.getSwaptionPresets().then(setPresets).catch(() => {});
    // Auto-analyze once on mount only, and only when the request is valid.
    // A session-curve change while this tab is open never auto-reprices; the
    // user must click Price & Analyze. App unmounts inactive tabs, so a later
    // visit is a fresh mount and may auto-analyze once.
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(DEFAULT_FORM, 'ATM_MATRIX', sharedCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const updateField = <K extends keyof SwaptionForm>(
    key: K,
    value: SwaptionForm[K]
  ) => {
    setForm((prev) => ({ ...prev, [key]: value }));
  };

  // The vol source changes what the price means, so a mode switch clears the
  // old result instead of relabelling it.
  const selectVolMode = (next: VolMode) => {
    if (next === volMode) return;
    setVolMode(next);
    setResult(null);
    setError(null);
  };

  // The constant-vol input carries different units for the two conventions,
  // so switching convention resets it instead of silently reinterpreting it.
  const selectVolatilityType = (next: SwaptionVolatilityType) => {
    if (next === form.volatilityType) return;
    setForm((prev) => ({
      ...prev,
      volatilityType: next,
      constantVolText: defaultConstantText(next),
    }));
    setResult(null);
    setError(null);
  };

  // Presets load the demo grid and sample terms only. They keep the session
  // curve, never fire a request, and keep the current vol mode unless the
  // preset is explicitly constant.
  const applyPreset = (preset: SwaptionPreset) => {
    const req = preset.request;
    const surface = req.volSurface ?? null;
    const presetType: SwaptionVolatilityType =
      (surface?.volatilityType ?? preset.volatilityType) === 'SHIFTED_LOGNORMAL'
        ? 'SHIFTED_LOGNORMAL'
        : 'NORMAL';
    setVolMode(preset.volMode === 'CONSTANT' ? 'CONSTANT' : volMode);
    setForm((prev) => {
      const conventionChanged = prev.volatilityType !== presetType;
      return {
        ...prev,
        optionTenor: req.optionTenor ?? prev.optionTenor,
        swapTenor: req.swapTenor ?? prev.swapTenor,
        side: req.side === 'RECEIVER' ? 'RECEIVER' : 'PAYER',
        notional: req.notional > 0 ? req.notional : prev.notional,
        strikeText: req.strike != null ? String(req.strike) : '',
        marketPremiumText: '',
        volatilityType: presetType,
        volSurface:
          surface ?? (preset.volMode === 'ATM_MATRIX' ? null : prev.volSurface),
        flatExtrapolation: surface?.flatExtrapolation ?? false,
        // The two conventions use different constant-vol units; only reset the
        // field when the preset changes the convention (or supplies a vol).
        constantVolText:
          req.constantVolatility != null
            ? formatConstantVol(req.constantVolatility, presetType)
            : conventionChanged
              ? defaultConstantText(presetType)
              : prev.constantVolText,
      };
    });
    setResult(null);
    setError(null);
  };

  const curveMissing = !sharedCurve;
  const surfaceMissing = volMode === 'ATM_MATRIX' && !hasMatrix(form.volSurface);
  const constantMissing =
    volMode === 'CONSTANT' &&
    constantVolDecimal(form.constantVolText, form.volatilityType) == null;
  const strikeInvalid = parseOptionalNumber(form.strikeText) === null;
  const premiumInvalid = parseOptionalNumber(form.marketPremiumText) === null;
  const canPrice =
    !curveMissing &&
    !surfaceMissing &&
    !constantMissing &&
    !strikeInvalid &&
    !premiumInvalid &&
    Number.isFinite(form.notional) &&
    form.notional > 0;

  const optionTenorOptions = useMemo(() => {
    const values = new Set(OPTION_TENORS);
    if (form.optionTenor) values.add(form.optionTenor);
    (form.volSurface?.optionTenors ?? []).forEach((tenor) => values.add(tenor));
    return Array.from(values);
  }, [form.optionTenor, form.volSurface]);

  const swapTenorOptions = useMemo(() => {
    const values = new Set(SWAP_TENORS);
    if (form.swapTenor) values.add(form.swapTenor);
    (form.volSurface?.swapTenors ?? []).forEach((tenor) => values.add(tenor));
    return Array.from(values);
  }, [form.swapTenor, form.volSurface]);

  const summary = result?.discountCurve ?? null;
  const volSummary = result?.volSurface ?? null;

  const curveCurrency = sharedCurve?.currency ?? summary?.currency ?? '—';
  const curveIndex = sharedCurve?.overnightIndex ?? summary?.overnightIndex ?? '—';
  const curveInterpolation =
    sharedCurve?.interpolation ?? summary?.interpolation ?? '—';
  const curveAsOf = sharedCurve?.evaluationDate ?? summary?.evaluationDate ?? '—';
  const curveEnd = summary?.curveEnd ?? '—';
  const curveSource = summary
    ? summary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const volAsOf = sharedCurve?.evaluationDate ?? form.volSurface?.evaluationDate ?? '—';
  const volConvention = result?.volatilityType ?? form.volatilityType;
  const volInterpolation =
    volMode === 'CONSTANT'
      ? 'CONSTANT'
      : (result?.volSurface?.interpolation ?? form.volSurface?.interpolation ?? 'BILINEAR');
  const volGrid =
    volMode === 'CONSTANT'
      ? `constant · ${form.constantVolText || '—'} ${
          form.volatilityType === 'NORMAL' ? 'bp' : '%'
        }`
      : surfaceMissing
        ? 'no matrix'
        : matrixSize(form.volSurface);
  const volSource = volSummary
    ? volSummary.volReused
      ? 'Cached snapshot'
      : 'Fresh surface'
    : 'Not yet priced';

  const surfaceView = useMemo(() => {
    if (!result || result.volMode === 'CONSTANT') return null;
    const provenance = result.volSurface;
    if (
      provenance.interpolation === 'CONSTANT' ||
      provenance.optionTenors.length === 0 ||
      provenance.swapTenors.length === 0
    ) {
      return null;
    }
    const quotes = new Map<string, (typeof provenance.quotes)[number]>();
    provenance.quotes.forEach((quote) => {
      quotes.set(`${quote.optionTenor}|${quote.swapTenor}`, quote);
    });
    return {
      provenance,
      quotes,
      normal: result.volatilityType === 'NORMAL',
    };
  }, [result]);

  const primaryVolText = result
    ? result.volatilityType === 'NORMAL'
      ? result.interpolatedVolatilityBps != null
        ? fmtBps(result.interpolatedVolatilityBps)
        : '—'
      : fmtPct(result.interpolatedVolatility, 3)
    : '—';
  const solverVolText =
    result?.marketPremium != null
      ? result.volatilityType === 'NORMAL'
        ? result.impliedVolatilityBps != null
          ? fmtBps(result.impliedVolatilityBps)
          : '—'
        : result.impliedVolatility != null
          ? fmtPct(result.impliedVolatility, 3)
          : '—'
      : null;

  const lookup = result?.volSurface.lookup ?? null;
  const lookupNote = !lookup
    ? ''
    : lookup.exactNode
      ? `Priced cell ${result?.optionTenor ?? '—'} × ${result?.swapTenor ?? '—'} · exact grid node`
      : `Interpolated at option time ${fmtNum(lookup.optionTime, 4)}y / swap length ${fmtNum(
          lookup.swapLength,
          4
        )}y · ${lookup.interpolation}`;

  return (
    <div className="workbench-grid swaption-grid">
      {/* Left: session curve, vol source, European swaption ticket */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>European Swaption</h2>
          <span className="pill">
            {form.volatilityType === 'NORMAL'
              ? 'Bachelier · normal'
              : 'Black · shifted lognormal'}
          </span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Curve source (required)</span>
            <span className="pill">Session OIS</span>
          </div>
          {sharedCurve ? (
            <p className="source-note">
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{sharedCurve.evaluationDate}</span> · attached from
              Yield Curves · used for discounting and overnight forecasting
            </p>
          ) : (
            <p className="source-note warn">
              No bootstrapped curve in this session. Open <strong>Yield Curves</strong> and
              bootstrap one (the <span className="mono">USD SOFR</span> preset works as-is).
              This tab never falls back to a flat curve or a constant vol.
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
                  title={`${preset.description} · loads sample terms and the vol grid only`}
                  aria-label={`${preset.name}: ${preset.description}`}
                  onClick={() => applyPreset(preset)}
                >
                  {preset.name}
                </button>
              ))}
            </div>
            <p className="form-note preset-disclaimer">
              Preset vol levels are illustrative demo data, not live market data.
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
              <span>Vol Convention</span>
              <select
                value={form.volatilityType}
                onChange={(e) =>
                  selectVolatilityType(e.target.value as SwaptionVolatilityType)
                }
              >
                <option value="NORMAL">Normal (Bachelier)</option>
                <option value="SHIFTED_LOGNORMAL">Shifted lognormal (Black)</option>
              </select>
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Option Tenor</span>
              <select
                value={form.optionTenor}
                onChange={(e) => updateField('optionTenor', e.target.value)}
              >
                {optionTenorOptions.map((tenor) => (
                  <option key={tenor} value={tenor}>
                    {tenor}
                  </option>
                ))}
              </select>
            </label>
            <label>
              <span>Swap Tenor</span>
              <select
                value={form.swapTenor}
                onChange={(e) => updateField('swapTenor', e.target.value)}
              >
                {swapTenorOptions.map((tenor) => (
                  <option key={tenor} value={tenor}>
                    {tenor}
                  </option>
                ))}
              </select>
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Payer / Receiver</span>
              <select
                value={form.side}
                onChange={(e) => updateField('side', e.target.value as SwaptionSide)}
              >
                <option value="PAYER">Payer — pay fixed</option>
                <option value="RECEIVER">Receiver — receive fixed</option>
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
              <span>Strike (decimal; blank = ATM)</span>
              <input
                type="number"
                step="0.0001"
                placeholder="0.0350 — blank = ATM"
                value={form.strikeText}
                onChange={(e) => updateField('strikeText', e.target.value)}
              />
            </label>
            <label>
              <span>Market Premium (optional)</span>
              <input
                type="number"
                step="1000"
                placeholder="NPV units — solves implied vol"
                value={form.marketPremiumText}
                onChange={(e) => updateField('marketPremiumText', e.target.value)}
              />
            </label>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Vol source</span>
              <span className={`pill ${volMode === 'ATM_MATRIX' ? '' : 'subtle'}`}>
                {volMode === 'ATM_MATRIX' ? 'Primary · ATM matrix' : 'Secondary · constant'}
              </span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={volMode === 'ATM_MATRIX' ? 'active' : ''}
                onClick={() => selectVolMode('ATM_MATRIX')}
              >
                ATM matrix
              </button>
              <button
                type="button"
                className={volMode === 'CONSTANT' ? 'active' : ''}
                onClick={() => selectVolMode('CONSTANT')}
              >
                Constant vol
              </button>
            </div>

            {volMode === 'ATM_MATRIX' ? (
              surfaceMissing ? (
                <p className="source-note warn">
                  No ATM matrix loaded. Apply the demo preset above (or load a grid) before
                  pricing. Price &amp; Analyze is disabled.
                </p>
              ) : (
                <p className="source-note">
                  Demo ATM grid loaded: <span className="mono">{matrixSize(form.volSurface)}</span>{' '}
                  · {matrixRange(form.volSurface)} ·{' '}
                  {form.volatilityType === 'NORMAL'
                    ? 'normal bp levels'
                    : 'shifted-lognormal decimal levels'}
                  . The exact grid is sent with the ticket.
                </p>
              )
            ) : (
              <p className="source-note">
                Explicit constant vol. No grid is sent in this mode — use it for a quick
                what-if only.
              </p>
            )}

            {volMode === 'ATM_MATRIX' ? (
              <div className="checkbox-row">
                <input
                  type="checkbox"
                  checked={form.flatExtrapolation}
                  onChange={(e) => updateField('flatExtrapolation', e.target.checked)}
                />
                <span>Flat-extrapolate outside the option/swap grid</span>
              </div>
            ) : (
              <label>
                <span>{`Constant Vol (${form.volatilityType === 'NORMAL' ? 'bp' : '%'})`}</span>
                <input
                  type="number"
                  step={form.volatilityType === 'NORMAL' ? '0.5' : '0.01'}
                  min={0}
                  placeholder={form.volatilityType === 'NORMAL' ? 'e.g. 90' : 'e.g. 0.900'}
                  value={form.constantVolText}
                  onChange={(e) => updateField('constantVolText', e.target.value)}
                />
              </label>
            )}
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze Swaption'}
          </button>
        </form>

        {curveMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a curve is bootstrapped in the Yield Curves
            tab. There is no silent flat-curve or constant-vol fallback.
          </p>
        )}

        {!curveMissing && surfaceMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until an ATM matrix or the demo preset is loaded.
          </p>
        )}

        {!curveMissing && constantMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a positive constant volatility is entered.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, price / risk, ATM grid, underlying cash flows */}
      <section className="results-column">
        {sharedCurve && (
          <>
            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">Curve</span>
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
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{curveSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">Vol convention</span>
                <span className="prov-value">
                  {VOL_TYPE_LABEL[volConvention] ?? volConvention}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Vol interpolation</span>
                <span className="prov-value mono">{volInterpolation}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Vol as of</span>
                <span className="prov-value mono">{volAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Grid</span>
                <span className="prov-value mono">{volGrid}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Surface source</span>
                <span className="prov-value">{volSource}</span>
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
              The last successful bootstrap is attached here automatically for discounting
              and overnight forecasting.
            </p>
            <p className="muted">
              Quotes are never re-entered or re-bootstrapped on this tab. The vol matrix is
              ATM-only; if the session curve is missing, the ticket stays disabled rather than
              silently using a flat curve or default vol.
            </p>
          </div>
        )}

        {!curveMissing && surfaceMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">ATM matrix required</div>
            <h3>No ATM volatility grid loaded</h3>
            <p>
              Apply the <strong>USD SOFR 5Y x 10Y ATM-normal demo</strong> preset above, or
              switch to <strong>Constant vol</strong> and enter an explicit volatility. The
              ticket is not analyzed from a silent constant-vol fallback.
            </p>
          </div>
        )}

        {!curveMissing && !surfaceMissing && !result && (
          <div className="panel empty-state">
            <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
            <h3>{loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}</h3>
            <p className="muted">
              {loading
                ? 'The session curve and vol source are valid; the request is in flight.'
                : 'The ticket is valid. One POST sends the session curve, the chosen vol source, and the terms above.'}
            </p>
          </div>
        )}

        {result && (
          <>
            <div className="bond-metrics-primary swaption-metrics">
              <div className="metric-tile">
                <div className="metric-label">NPV</div>
                <div className="metric-value mono">{fmtMoney(result.npv)}</div>
                <div className="metric-note">
                  {result.side} · notional <span className="mono">{fmtMoney(result.notional)}</span>
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Annuity</div>
                <div className="metric-value mono">{fmtMoney(result.annuity)}</div>
                <div className="metric-note">per 1.00 of rate · fixed leg</div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">ATM Forward</div>
                <div className="metric-value mono">{fmtPct(result.atmForward)}</div>
                <div className="metric-note">
                  {result.strikeWasAtm ? 'strike omitted → fair rate' : 'ticket strike'} ·{' '}
                  {result.swapTenor} swap
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Interpolated Vol</div>
                <div className="metric-value mono emerald">{primaryVolText}</div>
                <div className="metric-note">
                  input at the ticket · not solver
                  {solverVolText != null && (
                    <>
                      {' '}
                      · solver <span className="mono emerald">{solverVolText}</span>
                    </>
                  )}
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Volatility Risk</h3>
                <span className="muted">analytic · {engineLabel(result.engine)}</span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">{fmtMoney(result.ir01)}</span>
                  <span className="metric-note">+1bp continuous zero spread · USD</span>
                </div>
                <div className="risk-cell hero">
                  <span className="metric-k">Vega · analytic</span>
                  <span className="metric-v mono emerald">{fmtMoney(result.vega)}</span>
                  <span className="metric-note">per 1.00 of volatility</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Delta · forward</span>
                  <span className="metric-v mono">{fmtMoney(result.delta)}</span>
                  <span className="metric-note">currency per 1.00 of swap rate</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Time to expiry</span>
                  <span className="metric-v mono">{fmtNum(result.timeToExpiry, 4)} y</span>
                  <span className="metric-note mono">{result.exerciseDate}</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Strike / ATM forward</span>
                  <span className="metric-v mono">{fmtPct(result.strike)}</span>
                  <span className="metric-note">
                    {result.strikeWasAtm ? 'ATM strike' : 'fixed strike'} · fwd{' '}
                    <span className="mono">{fmtPct(result.atmForward)}</span>
                  </span>
                </div>
              </div>
              <p className="form-note note-line">
                Vega is shown per 1.00 of volatility; scale by 0.0001 for a 1 bp move. The
                forward delta is reported on the underlying swap, so payer and receiver
                sensitivities carry opposite underlying-swap signs.
              </p>
            </div>

            {result.bucketedIr01 != null && result.bucketedIr01.length > 0 && (
              <div className="panel">
                <div className="panel-title-row">
                  <h3>Bucketed IR01 · per 1bp</h3>
                  <span className="muted">key-rate continuous zero · USD</span>
                </div>
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Tenor</th>
                        <th className="num">IR01</th>
                      </tr>
                    </thead>
                    <tbody>
                      {result.bucketedIr01.map((row) => (
                        <tr key={row.tenor}>
                          <td className="mono">{row.tenor}</td>
                          <td className="num mono emerald">{fmtMoney(row.ir01)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            )}

            <div className="panel">
              <div className="panel-title-row">
                <h3>Analytics</h3>
                <span className="muted">
                  {result.settlementType} / {result.settlementMethod} ·{' '}
                  {result.elapsedMs.toFixed(1)} ms
                </span>
              </div>
              <div className="analytics-strip">
                <div className="analytics-cell">
                  <span className="metric-k">Underlying Swap NPV</span>
                  <span className="metric-v mono">{fmtMoney(result.underlyingSwapNpv)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Swap Length</span>
                  <span className="metric-v mono">{fmtNum(result.swapLength, 4)} y</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Exercise</span>
                  <span className="metric-v mono">{result.exerciseDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Swap Start</span>
                  <span className="metric-v mono">{result.swapStartDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Swap Maturity</span>
                  <span className="metric-v mono">{result.swapMaturityDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Pricing Engine</span>
                  <span className="metric-v">{engineLabel(result.engine)}</span>
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>ATM Volatility Surface</h3>
                <span className="muted">
                  {surfaceView
                    ? `${surfaceView.provenance.optionTenors.length} × ${
                        surfaceView.provenance.swapTenors.length
                      } · ref ${surfaceView.provenance.referenceDate} · ${
                        surfaceView.normal ? 'normal bp' : 'shifted lognormal %'
                      }`
                    : `constant · ${
                        VOL_TYPE_LABEL[result.volatilityType] ?? result.volatilityType
                      }`}
                </span>
              </div>

              {surfaceView ? (
                <>
                  <div className="table-wrap">
                    <table className="data-table vol-grid">
                      <thead>
                        <tr>
                          <th>Option \\ Swap</th>
                          {surfaceView.provenance.swapTenors.map((tenor) => (
                            <th key={tenor} className="num">
                              {tenor}
                            </th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {surfaceView.provenance.optionTenors.map((optionTenor) => (
                          <tr key={optionTenor}>
                            <td className="mono muted">{optionTenor}</td>
                            {surfaceView.provenance.swapTenors.map((swapTenor) => {
                              const key = `${optionTenor}|${swapTenor}`;
                              const quote = surfaceView.quotes.get(key);
                              return (
                                <td
                                  key={swapTenor}
                                  className={`num mono${quote?.pricedCell ? ' priced-cell' : ''}`}
                                  title={
                                    quote?.pricedCell
                                      ? 'Ticket node used by this price'
                                      : quote
                                        ? `${optionTenor} × ${swapTenor}`
                                        : 'Not in the echoed grid'
                                  }
                                >
                                  {quote == null
                                    ? '—'
                                    : surfaceView.normal
                                      ? quote.volatilityBps != null
                                        ? quote.volatilityBps.toFixed(1)
                                        : '—'
                                      : (quote.volatility * 100).toFixed(3)}
                                </td>
                              );
                            })}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  <p className="form-note vol-grid-note">
                    {lookupNote}
                    {surfaceView.provenance.flatExtrapolation
                      ? ' · flat extrapolation enabled'
                      : ''}
                    .{' '}
                    {lookup?.exactNode
                      ? 'The highlighted cell is the exact ticket node.'
                      : 'No exact grid node: the ticket interpolates between these cells.'}{' '}
                    Values are echoed from the request grid.
                  </p>
                </>
              ) : (
                <p className="form-note">
                  Constant {VOL_TYPE_LABEL[result.volatilityType] ?? result.volatilityType}{' '}
                  volatility was used for this price. No ATM grid was sent or used, so there is
                  no surface to display.
                </p>
              )}
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Underlying OIS Cash Flows ({result.cashFlows.length})</h3>
                <span className="muted">Fixed vs overnight · same session curve</span>
              </div>
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>Payment Date</th>
                      <th>Accrual Start</th>
                      <th>Accrual End</th>
                      <th>Type</th>
                      <th className="num">Rate</th>
                      <th className="num">Amount</th>
                      <th className="num">Discount Factor</th>
                      <th className="num">Present Value</th>
                    </tr>
                  </thead>
                  <tbody>
                    {result.cashFlows.map((cf) => (
                      <tr key={`${cf.index}-${cf.type}`}>
                        <td className="mono muted">{cf.index}</td>
                        <td className="mono">{cf.paymentDate}</td>
                        <td className="mono">{cf.accrualStart ?? '—'}</td>
                        <td className="mono">{cf.accrualEnd ?? '—'}</td>
                        <td>
                          <span
                            className={`badge ${
                              cf.type === 'FIXED' ? 'badge-cyan' : 'badge-emerald'
                            }`}
                          >
                            {cf.type}
                          </span>
                        </td>
                        <td className="num mono">
                          {cf.rate != null ? fmtPct(cf.rate, 4) : '—'}
                        </td>
                        <td className="num mono">{fmtMoney(cf.amount)}</td>
                        <td className="num mono">{cf.discountFactor.toFixed(6)}</td>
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
