import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  FxOptionPreset,
  FxOptionRequest,
  FxOptionResponse,
  FxOptionSide,
  FxOptionType,
  OisBootstrapRequest,
} from '../types/api';

const TENORS = ['1M', '2M', '3M', '6M', '9M', '1Y', '2Y'] as const;

const DEFAULT_FX_SPOT = 1.1;
const DEFAULT_FX_SPOT_TEXT = '1.10';
const DEFAULT_STRIKE = 1.1;
const DEFAULT_STRIKE_TEXT = '1.10';
const DEFAULT_VOL_PCT = 10;
const DEFAULT_VOL_PCT_TEXT = '10.00';
const DEFAULT_EUR_NOTIONAL = 1_000_000;

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

const interpLabel = (interpolation: string) =>
  INTERP_LABEL[interpolation] ?? interpolation;

const parsePositive = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
};

/** Vol entered in percent; API stores absolute (e.g. 10 → 0.10). */
const parseVolPercent = (text: string): number | null => {
  const pct = parsePositive(text);
  return pct == null ? null : pct / 100.0;
};

const isUsdSofrCurve = (curve: OisBootstrapRequest): boolean =>
  curve.currency.trim().toUpperCase() === 'USD' &&
  curve.overnightIndex.trim().toUpperCase() === 'SOFR';

const isEurEstrCurve = (curve: OisBootstrapRequest): boolean =>
  curve.currency.trim().toUpperCase() === 'EUR' &&
  curve.overnightIndex.trim().toUpperCase() === 'ESTR';

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtFx = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 4,
    maximumFractionDigits: 4,
  });

const fmtGreek = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

interface FxOptionForm {
  optionType: FxOptionType;
  side: FxOptionSide;
  tenor: string;
  eurNotional: number;
  fxSpotText: string;
  strikeText: string;
  /** Implied vol in percent (UI); converted to absolute for the API. */
  volPercentText: string;
}

const defaultForm = (): FxOptionForm => ({
  optionType: 'CALL',
  side: 'BUY',
  tenor: '3M',
  eurNotional: DEFAULT_EUR_NOTIONAL,
  fxSpotText: DEFAULT_FX_SPOT_TEXT,
  strikeText: DEFAULT_STRIKE_TEXT,
  volPercentText: DEFAULT_VOL_PCT_TEXT,
});

interface FxOptionWorkbenchProps {
  /**
   * USD SOFR and EUR ESTR session curves from Yield Curves. This tab never
   * bootstraps, never pastes preset pillars, and never falls back to a flat
   * discount curve.
   */
  sharedUsdCurve: OisBootstrapRequest | null;
  sharedEurCurve: OisBootstrapRequest | null;
}

export const FxOptionWorkbench: React.FC<FxOptionWorkbenchProps> = ({
  sharedUsdCurve,
  sharedEurCurve,
}) => {
  const [presets, setPresets] = useState<FxOptionPreset[]>([]);
  const [form, setForm] = useState<FxOptionForm>(defaultForm);
  const [result, setResult] = useState<FxOptionResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  const buildPayload = (
    ticket: FxOptionForm,
    usdCurve: OisBootstrapRequest | null,
    eurCurve: OisBootstrapRequest | null
  ): FxOptionRequest | null => {
    if (!usdCurve || !isUsdSofrCurve(usdCurve)) return null;
    if (!eurCurve || !isEurEstrCurve(eurCurve)) return null;
    if (usdCurve.evaluationDate !== eurCurve.evaluationDate) return null;
    if (!Number.isFinite(ticket.eurNotional) || ticket.eurNotional <= 0) {
      return null;
    }
    if (!(TENORS as readonly string[]).includes(ticket.tenor)) return null;

    const fxSpot = parsePositive(ticket.fxSpotText);
    const strike = parsePositive(ticket.strikeText);
    const volatility = parseVolPercent(ticket.volPercentText);
    if (fxSpot == null || strike == null || volatility == null) return null;

    return {
      evaluationDate: usdCurve.evaluationDate,
      usdCurve,
      eurCurve,
      optionType: ticket.optionType,
      side: ticket.side,
      tenor: ticket.tenor,
      eurNotional: ticket.eurNotional,
      fxSpot,
      strike,
      volatility,
      fxQuoteConvention: 'USD per EUR',
    };
  };

  const runAnalysis = async (payload: FxOptionRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeFxOption(payload);
      setResult(res);
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : 'Calculation failed');
    } finally {
      setLoading(false);
    }
  };

  const analyzeCurrent = () => {
    const payload = buildPayload(form, sharedUsdCurve, sharedEurCurve);
    if (!payload) return;
    void runAnalysis(payload);
  };

  useEffect(() => {
    api.getFxOptionPresets().then(setPresets).catch(() => {});
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(defaultForm(), sharedUsdCurve, sharedEurCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const selectOptionType = (next: FxOptionType) => {
    if (next === form.optionType) return;
    setForm((prev) => ({ ...prev, optionType: next }));
    setResult(null);
    setError(null);
  };

  const selectSide = (next: FxOptionSide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  const selectTenor = (next: string) => {
    if (next === form.tenor) return;
    setForm((prev) => ({ ...prev, tenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * Demo preset loads option type, side, tenor, notional, spot, ATM-spot
   * strike and vol only. Never copies curve pillars — both sessions come
   * from Yield Curves.
   */
  const applyPreset = (preset: FxOptionPreset) => {
    const request = preset.request;
    const fxSpot =
      request.fxSpot != null &&
      Number.isFinite(request.fxSpot) &&
      request.fxSpot > 0
        ? request.fxSpot
        : DEFAULT_FX_SPOT;
    const strike =
      request.strike != null &&
      Number.isFinite(request.strike) &&
      request.strike > 0
        ? request.strike
        : DEFAULT_STRIKE;
    const volatility =
      request.volatility != null &&
      Number.isFinite(request.volatility) &&
      request.volatility > 0
        ? request.volatility
        : DEFAULT_VOL_PCT / 100.0;
    const eurNotional =
      request.eurNotional != null &&
      Number.isFinite(request.eurNotional) &&
      request.eurNotional > 0
        ? request.eurNotional
        : DEFAULT_EUR_NOTIONAL;

    setForm({
      optionType:
        request.optionType === 'PUT' || request.optionType === 'CALL'
          ? request.optionType
          : 'CALL',
      side:
        request.side === 'SELL' || request.side === 'BUY'
          ? request.side
          : 'BUY',
      tenor:
        request.tenor != null &&
        (TENORS as readonly string[]).includes(request.tenor)
          ? request.tenor
          : '3M',
      eurNotional,
      fxSpotText: fxSpot.toFixed(2),
      strikeText: strike.toFixed(2),
      volPercentText: (volatility * 100).toFixed(2),
    });
    setResult(null);
    setError(null);
  };

  const usdMissing = !sharedUsdCurve;
  const usdMismatch =
    sharedUsdCurve != null && !isUsdSofrCurve(sharedUsdCurve);
  const eurMissing = !sharedEurCurve;
  const eurMismatch =
    sharedEurCurve != null && !isEurEstrCurve(sharedEurCurve);
  const eurDateMismatch =
    sharedUsdCurve != null &&
    sharedEurCurve != null &&
    isUsdSofrCurve(sharedUsdCurve) &&
    isEurEstrCurve(sharedEurCurve) &&
    sharedUsdCurve.evaluationDate !== sharedEurCurve.evaluationDate;

  const fxSpot = parsePositive(form.fxSpotText);
  const strike = parsePositive(form.strikeText);
  const volatility = parseVolPercent(form.volPercentText);
  const eurNotionalOk =
    Number.isFinite(form.eurNotional) && form.eurNotional > 0;
  const tenorOk = (TENORS as readonly string[]).includes(form.tenor);

  const canPrice =
    !usdMissing &&
    !usdMismatch &&
    !eurMissing &&
    !eurMismatch &&
    !eurDateMismatch &&
    fxSpot != null &&
    strike != null &&
    volatility != null &&
    eurNotionalOk &&
    tenorOk;

  const missingInputs = [
    fxSpot == null ? 'a positive USD per EUR FX spot' : null,
    strike == null ? 'a positive strike' : null,
    volatility == null ? 'a positive implied vol (%)' : null,
    !eurNotionalOk ? 'a positive EUR notional' : null,
    !tenorOk ? 'a tenor' : null,
  ].filter((item): item is string => item != null);

  const usdSummary = result?.usdCurve ?? null;
  const eurSummary = result?.eurCurve ?? null;
  const fxSummary = result?.fx ?? null;

  const usdCurrency =
    usdSummary?.currency ?? sharedUsdCurve?.currency ?? 'USD';
  const usdIndex =
    usdSummary?.overnightIndex ?? sharedUsdCurve?.overnightIndex ?? 'SOFR';
  const usdInterpolation =
    usdSummary?.interpolation ??
    sharedUsdCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const usdAsOf =
    usdSummary?.evaluationDate ?? sharedUsdCurve?.evaluationDate ?? '—';
  const usdCurveEnd = usdSummary?.curveEnd ?? '—';
  const usdSource = usdSummary
    ? curveSourceLabel(usdSummary.curveReused)
    : 'Not yet priced';

  const eurCurrency = eurSummary?.currency ?? 'EUR';
  const eurIndex = eurSummary?.overnightIndex ?? 'ESTR';
  const eurInterpolation =
    eurSummary?.interpolation ?? 'LOG_LINEAR_DISCOUNT';
  const eurAsOf =
    eurSummary?.evaluationDate ?? sharedEurCurve?.evaluationDate ?? '—';
  const eurCurveEnd = eurSummary?.curveEnd ?? '—';
  const eurSource = eurSummary
    ? curveSourceLabel(eurSummary.curveReused)
    : 'Not yet priced';

  const volAbsolute =
    volatility != null ? volatility : parseVolPercent(form.volPercentText);

  return (
    <div className="workbench-grid fx-option-grid">
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>USD / EUR FX Option</h2>
          <span className="pill">European · Garman–Kohlhagen</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR domestic</span>
          </div>
          {sharedUsdCurve && isUsdSofrCurve(sharedUsdCurve) ? (
            <p className="source-note">
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>{' '}
              · session · as of{' '}
              <span className="mono">{sharedUsdCurve.evaluationDate}</span> ·
              domestic risk-free for Garman–Kohlhagen. Attached from the last
              successful USD bootstrap in <strong>Yield Curves</strong>.
            </p>
          ) : (
            <p className="source-note warn">
              No USD SOFR session curve. Open <strong>Yield Curves</strong> and
              bootstrap the <span className="mono">USD SOFR</span> preset. This
              tab never falls back to a flat discount curve.
            </p>
          )}
          {usdMismatch && sharedUsdCurve && (
            <p className="source-note warn">
              The USD slot holds{' '}
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>
              . FX Option is locked to <span className="mono">USD SOFR</span>;
              pricing is disabled.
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
                  title={`${preset.description} · loads type, side, tenor, notional, spot, ATM-spot strike and vol; does not copy curve pillars`}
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
              <span className="pill">Session</span>
            </div>
            {sharedEurCurve && isEurEstrCurve(sharedEurCurve) ? (
              <p className="source-note">
                <span className="mono">EUR ESTR</span> · session · as of{' '}
                <span className="mono">{sharedEurCurve.evaluationDate}</span> ·
                foreign risk-free for Garman–Kohlhagen. Attached from Yield
                Curves. Not a cross-currency implied discount curve.
              </p>
            ) : (
              <p className="source-note warn">
                No EUR ESTR session curve. Open <strong>Yield Curves</strong>,
                load the <span className="mono">EUR ESTR OIS</span> chip and
                Bootstrap. This ticket does not keep local EUR pillars.
              </p>
            )}
            {eurMismatch && sharedEurCurve && (
              <p className="source-note warn">
                The EUR slot holds{' '}
                <span className="mono">
                  {sharedEurCurve.currency} {sharedEurCurve.overnightIndex}
                </span>
                . FX Option requires <span className="mono">EUR ESTR</span>;
                pricing is disabled.
              </p>
            )}
            {eurDateMismatch && sharedUsdCurve && sharedEurCurve && (
              <p className="source-note warn">
                Re-bootstrap EUR ESTR on Yield Curves at as-of{' '}
                <span className="mono">{sharedUsdCurve.evaluationDate}</span>.
                The EUR session as-of is{' '}
                <span className="mono">{sharedEurCurve.evaluationDate}</span>.
              </p>
            )}
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Option type</span>
              <span className="pill">European only</span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.optionType === 'CALL' ? 'active' : ''}
                onClick={() => selectOptionType('CALL')}
              >
                Call
              </button>
              <button
                type="button"
                className={form.optionType === 'PUT' ? 'active' : ''}
                onClick={() => selectOptionType('PUT')}
              >
                Put
              </button>
            </div>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side</span>
              <span className="pill">Of the option</span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.side === 'BUY' ? 'active' : ''}
                onClick={() => selectSide('BUY')}
              >
                Buy
              </button>
              <button
                type="button"
                className={form.side === 'SELL' ? 'active' : ''}
                onClick={() => selectSide('SELL')}
              >
                Sell
              </button>
            </div>
            <p className="source-note">
              BUY / SELL refers to the option, not to EUR cash. Changing the
              side clears the previous result.
            </p>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Tenor</span>
              <span className="pill">From spot T+2</span>
            </div>
            <div className="segmented cols-4">
              {TENORS.map((tenor) => (
                <button
                  key={tenor}
                  type="button"
                  className={form.tenor === tenor ? 'active' : ''}
                  onClick={() => selectTenor(tenor)}
                >
                  {tenor}
                </button>
              ))}
            </div>
            <p className="source-note">
              Delivery = FX Forward value date (spot + tenor, Modified
              Following). Expiry = two joint-calendar business days before
              delivery.
            </p>
          </div>

          <div className="field-grid-2">
            <label>
              <span>EUR notional</span>
              <input
                type="number"
                step="any"
                value={form.eurNotional}
                onChange={(e) => {
                  const parsed = Number(e.target.value);
                  setForm((prev) => ({
                    ...prev,
                    eurNotional: Number.isFinite(parsed) ? parsed : 0,
                  }));
                  setResult(null);
                }}
              />
            </label>
            <label>
              <span>Implied USD notional</span>
              <input
                type="text"
                disabled
                readOnly
                value={
                  fxSpot != null && eurNotionalOk
                    ? fmtMoney(form.eurNotional * fxSpot)
                    : '—'
                }
              />
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>FX spot (USD per EUR)</span>
              <input
                type="number"
                step="any"
                value={form.fxSpotText}
                onChange={(e) => {
                  setForm((prev) => ({
                    ...prev,
                    fxSpotText: e.target.value,
                  }));
                  setResult(null);
                }}
              />
            </label>
            <label>
              <span>Strike (USD per EUR)</span>
              <input
                type="number"
                step="any"
                value={form.strikeText}
                onChange={(e) => {
                  setForm((prev) => ({
                    ...prev,
                    strikeText: e.target.value,
                  }));
                  setResult(null);
                }}
              />
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Implied vol (%)</span>
              <input
                type="number"
                step="any"
                value={form.volPercentText}
                onChange={(e) => {
                  setForm((prev) => ({
                    ...prev,
                    volPercentText: e.target.value,
                  }));
                  setResult(null);
                }}
              />
            </label>
            <label>
              <span>As decimal</span>
              <input
                type="text"
                disabled
                readOnly
                value={
                  volAbsolute != null ? volAbsolute.toFixed(6) : '—'
                }
              />
            </label>
          </div>

          <p className="form-note">
            Locked conventions: USD/EUR · USD per EUR · joint US SOFR / TARGET
            · GarmanKohlagenProcess + AnalyticEuropeanEngine · constant
            BlackConstantVol (Actual/365 Fixed) · ATM-spot demo sets strike =
            spot.
          </p>

          <button
            type="submit"
            className="primary-btn"
            disabled={loading || !canPrice}
            style={
              !canPrice
                ? {
                    background: '#1e293b',
                    color: '#64748b',
                    borderColor: '#1e293b',
                  }
                : undefined
            }
          >
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze FX Option'}
          </button>
        </form>

        {usdMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a USD SOFR curve is
            bootstrapped in the Yield Curves tab.
          </p>
        )}
        {!usdMissing && usdMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-USD SOFR session curve.
          </p>
        )}
        {!usdMissing && !usdMismatch && eurMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until an EUR ESTR curve is
            bootstrapped in Yield Curves.
          </p>
        )}
        {!usdMissing && !usdMismatch && !eurMissing && eurMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-EUR ESTR foreign session
            curve.
          </p>
        )}
        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          eurDateMismatch && (
            <p className="form-note source-footnote">
              Price &amp; Analyze is disabled until EUR ESTR is re-bootstrapped
              at as-of{' '}
              <span className="mono">{sharedUsdCurve?.evaluationDate}</span>.
            </p>
          )}
        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          !eurDateMismatch &&
          missingInputs.length > 0 && (
            <p className="form-note source-footnote">
              Price &amp; Analyze is disabled until the ticket is complete:{' '}
              {missingInputs.join(', ')}.
            </p>
          )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      <section className="results-column">
        {sharedUsdCurve && (
          <>
            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">USD OIS</span>
                <span className="prov-value mono">
                  {usdCurrency} · {usdIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">{interpLabel(usdInterpolation)}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{usdAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{usdCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{usdSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">EUR OIS</span>
                <span className="prov-value mono">
                  {eurCurrency} · {eurIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">{interpLabel(eurInterpolation)}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{eurAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{eurCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{eurSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">FX quote</span>
                <span className="prov-value mono">
                  USD per EUR{' '}
                  {result != null
                    ? fmtFx(result.fxSpot)
                    : fxSpot != null
                      ? fmtFx(fxSpot)
                      : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Spot date</span>
                <span className="prov-value mono">
                  {result?.spotDate ?? fxSummary?.spotDate ?? '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Expiry</span>
                <span className="prov-value mono">
                  {result?.expiryDate ?? '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Delivery</span>
                <span className="prov-value mono">
                  {result?.deliveryDate ?? '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Pair</span>
                <span className="prov-value mono">
                  {fxSummary?.pair ?? 'USD/EUR'}
                </span>
              </div>
            </div>
          </>
        )}

        {usdMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD session required</div>
            <h3>No USD SOFR session curve</h3>
            <p>
              Open the <strong>Yield Curves</strong> tab and bootstrap the{' '}
              <span className="mono">USD SOFR</span> preset.
            </p>
            <p className="muted">
              FX Option also needs an EUR ESTR session. There is no
              flat-discount fallback.
            </p>
          </div>
        )}

        {!usdMissing && usdMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD SOFR required</div>
            <h3>The USD session curve is not USD SOFR</h3>
            <p className="muted">
              Switch to the <span className="mono">USD SOFR</span> preset in
              Yield Curves, bootstrap it, then return here.
            </p>
          </div>
        )}

        {!usdMissing && !usdMismatch && eurMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">EUR session required</div>
            <h3>No EUR ESTR session curve</h3>
            <p>
              Open <strong>Yield Curves</strong>, load the{' '}
              <span className="mono">EUR ESTR OIS</span> chip and Bootstrap.
            </p>
          </div>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && eurMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">EUR ESTR required</div>
            <h3>The EUR session curve is not EUR ESTR</h3>
            <p className="muted">
              Bootstrap <span className="mono">EUR ESTR</span> on Yield Curves.
            </p>
          </div>
        )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          eurDateMismatch && (
            <div className="panel empty-state">
              <div className="empty-kicker">As-of mismatch</div>
              <h3>USD and EUR session as-of dates differ</h3>
              <p>
                Re-bootstrap EUR ESTR on Yield Curves at as-of{' '}
                <span className="mono">{sharedUsdCurve?.evaluationDate}</span>.
              </p>
            </div>
          )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          !eurDateMismatch &&
          missingInputs.length > 0 && (
            <div className="panel empty-state">
              <div className="empty-kicker">Ticket incomplete</div>
              <h3>Complete the required inputs to price</h3>
              <p>Missing or invalid: {missingInputs.join(', ')}.</p>
            </div>
          )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          !eurDateMismatch &&
          missingInputs.length === 0 &&
          !result && (
            <div className="panel empty-state">
              <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
              <h3>
                {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}
              </h3>
              <p className="muted">
                {loading
                  ? 'The USD SOFR and EUR ESTR session curves and the ticket are valid; the request is in flight.'
                  : 'One POST sends both session curves, spot, strike, vol and the option terms.'}
              </p>
            </div>
          )}

        {result && (
          <>
            <div className="panel">
              <div className="panel-title-row">
                <h3>Pricing</h3>
                <span className="pill mono">{result.engine}</span>
              </div>

              <div className="metric-tile-grid">
                <div className="metric-tile">
                  <span className="metric-k">NPV (USD)</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.npvUsd)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Unit premium</span>
                  <span className="metric-v mono cyan">
                    {fmtFx(result.unitPremiumUsd)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Delta</span>
                  <span className="metric-v mono">
                    {fmtGreek(result.delta)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Vega</span>
                  <span className="metric-v mono">
                    {fmtGreek(result.vega)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Fair forward</span>
                  <span className="metric-v mono emerald">
                    {fmtFx(result.fairForward)}
                  </span>
                </div>
              </div>

              <div className="risk-strip">
                <div className="analytics-cell">
                  <span className="metric-k">FX delta · per 1%</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.fxDeltaUsd)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Vega · per 1.00 vol</span>
                  <span className="metric-v mono">
                    {fmtGreek(result.vega)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">IR01 USD · per 1bp</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.ir01Usd)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">IR01 EUR · per 1bp</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.ir01Eur)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v mono">{result.engine}</span>
                </div>
              </div>

              <div className="field-grid-2" style={{ marginTop: '1rem' }}>
                <div className="analytics-cell">
                  <span className="metric-k">Spot / Strike</span>
                  <span className="metric-v mono">
                    {fmtFx(result.fxSpot)} / {fmtFx(result.strike)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Moneyness (F/K)</span>
                  <span className="metric-v mono">
                    {result.moneyness.toFixed(6)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Expiry</span>
                  <span className="metric-v mono">{result.expiryDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Delivery</span>
                  <span className="metric-v mono">{result.deliveryDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Unit delta</span>
                  <span className="metric-v mono">
                    {result.unitDelta.toFixed(6)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Gamma</span>
                  <span className="metric-v mono">
                    {fmtGreek(result.gamma)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Theta</span>
                  <span className="metric-v mono">
                    {fmtGreek(result.theta)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Rho USD / EUR</span>
                  <span className="metric-v mono">
                    {fmtGreek(result.rhoUsd)} / {fmtGreek(result.rhoEur)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Vol (abs)</span>
                  <span className="metric-v mono">
                    {result.volatility.toFixed(6)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Side</span>
                  <span className="metric-v">{result.sideLabel}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">EUR notional</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.eurNotional)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Elapsed</span>
                  <span className="metric-v mono">
                    {result.elapsedMs.toFixed(1)} ms
                  </span>
                </div>
              </div>

              <p className="form-note note-line">
                {result.sideLabel} · spot{' '}
                <span className="mono">{fmtFx(result.fxSpot)}</span> · strike{' '}
                <span className="mono">{fmtFx(result.strike)}</span> · fair{' '}
                <span className="mono">{fmtFx(result.fairForward)}</span> · vol{' '}
                <span className="mono">
                  {(result.volatility * 100).toFixed(2)}%
                </span>
                . Hero Delta is scaled analytic spot delta (USD per 1.00 spot);
                Vega is per 1.00 absolute vol; FX delta is a +1% spot bump.
              </p>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">{result.disclaimer}</p>
              <p className="form-note source-footnote">
                Dual-session Garman–Kohlhagen European FX option — not the
                Option Engine Lab flat-rate multi-engine path. Delivery matches
                the FX Forward value date; expiry is two business days before
                delivery on the joint US SOFR / TARGET calendar.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
