import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  FxForwardDeliveryRow,
  FxForwardPreset,
  FxForwardRequest,
  FxForwardResponse,
  FxForwardSide,
  OisBootstrapRequest,
} from '../types/api';

const TENORS = ['1W', '1M', '2M', '3M', '6M', '9M', '1Y', '2Y'];

const DEFAULT_FX_SPOT = 1.1;
const DEFAULT_FX_SPOT_TEXT = '1.10';
const DEFAULT_CONTRACTED_FORWARD = 1.1;
const DEFAULT_CONTRACTED_FORWARD_TEXT = '1.10';
const DEFAULT_USD_NOTIONAL = 10_000_000;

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

const fmtSignedPips = (n: number) => `${n >= 0 ? '+' : ''}${n.toFixed(1)}`;

const fmtNotionalInput = (n: number) =>
  Number.isFinite(n) && n > 0 ? String(Number(n.toFixed(2))) : '';

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

/** Human FX convention label; the raw API enum never reaches UI copy. */
const fxConventionLabel = (convention: string) =>
  convention === 'DOMESTIC_PER_FOREIGN' ? 'USD per EUR' : convention;

interface FxForwardForm {
  /** Required positive USD per EUR. Demo value only; never silently 1. */
  fxSpotText: string;
  /** Required positive contracted outright in USD per EUR. */
  contractedForwardText: string;
  usdNotional: number;
  eurNotionalText: string;
  /** Once the user edits EUR, the USD / contracted sync stops. */
  eurOverridden: boolean;
  side: FxForwardSide;
  tenor: string;
}

const defaultForm = (): FxForwardForm => ({
  fxSpotText: DEFAULT_FX_SPOT_TEXT,
  contractedForwardText: DEFAULT_CONTRACTED_FORWARD_TEXT,
  usdNotional: DEFAULT_USD_NOTIONAL,
  eurNotionalText: fmtNotionalInput(
    DEFAULT_USD_NOTIONAL / DEFAULT_CONTRACTED_FORWARD
  ),
  eurOverridden: false,
  side: 'BUY_EUR',
  tenor: '3M',
});

interface FxForwardWorkbenchProps {
  /**
   * USD SOFR and EUR ESTR session curves from Yield Curves. This tab never
   * bootstraps, never edits EUR pillars, and never falls back to a flat
   * discount curve or an FX of 1.
   */
  sharedUsdCurve: OisBootstrapRequest | null;
  sharedEurCurve: OisBootstrapRequest | null;
}

const DeliveryTable: React.FC<{
  rows: FxForwardDeliveryRow[];
  valueDate: string;
}> = ({ rows, valueDate }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Delivery at Value Date</h3>
      <span className="muted mono">{valueDate}</span>
    </div>
    <div className="table-wrap">
      <table className="data-table fx-forward-delivery-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Currency</th>
            <th>Direction</th>
            <th className="num">Notional</th>
            <th>Value Date</th>
            <th className="num">Discount Factor</th>
            <th className="num">PV (Ccy)</th>
            <th className="num">PV (USD)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={`fx-delivery-${row.index}-${row.currency}`}>
              <td className="mono muted">{row.index}</td>
              <td className="mono">{row.currency}</td>
              <td>
                <span
                  className={`badge ${
                    row.direction === 'PAY' ? 'badge-amber' : 'badge-cyan'
                  }`}
                >
                  {row.direction}
                </span>
              </td>
              <td className="num mono">{fmtMoney(row.notional)}</td>
              <td className="mono">{row.valueDate}</td>
              <td className="num mono">{row.discountFactor.toFixed(6)}</td>
              <td className="num mono">{fmtMoney(row.presentValue)}</td>
              <td className="num mono">{fmtMoney(row.presentValueUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      Two physical-style deliveries at the value date. Notionals and present
      values are positive magnitudes; direction is PAY or RECEIVE for the
      selected ticket side.
    </p>
  </div>
);

export const FxForwardWorkbench: React.FC<FxForwardWorkbenchProps> = ({
  sharedUsdCurve,
  sharedEurCurve,
}) => {
  const [presets, setPresets] = useState<FxForwardPreset[]>([]);
  const [form, setForm] = useState<FxForwardForm>(defaultForm);
  const [result, setResult] = useState<FxForwardResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null while the USD SOFR session,
   * the EUR ESTR session (matching as-of), FX spot, contracted outright,
   * notionals or tenor are incomplete. The value date is omitted on purpose:
   * the service locks spot to T+2 and applies spot + tenor. The EUR session
   * object is sent as-is — never rewrite its evaluation date.
   */
  const buildPayload = (
    ticket: FxForwardForm,
    usdCurve: OisBootstrapRequest | null,
    eurCurve: OisBootstrapRequest | null
  ): FxForwardRequest | null => {
    if (!usdCurve || !isUsdSofrCurve(usdCurve)) return null;
    if (!eurCurve || !isEurEstrCurve(eurCurve)) return null;
    if (usdCurve.evaluationDate !== eurCurve.evaluationDate) return null;
    if (!Number.isFinite(ticket.usdNotional) || ticket.usdNotional <= 0) {
      return null;
    }
    if (!TENORS.includes(ticket.tenor)) return null;

    const fxSpot = parsePositive(ticket.fxSpotText);
    const contractedForward = parsePositive(ticket.contractedForwardText);
    const eurNotional = parsePositive(ticket.eurNotionalText);
    if (fxSpot == null || contractedForward == null || eurNotional == null) {
      return null;
    }

    return {
      evaluationDate: usdCurve.evaluationDate,
      usdCurve,
      eurCurve,
      fxSpot,
      fxQuoteConvention: 'DOMESTIC_PER_FOREIGN',
      side: ticket.side,
      usdNotional: ticket.usdNotional,
      eurNotional,
      tenor: ticket.tenor,
      contractedForward,
    };
  };

  const runAnalysis = async (payload: FxForwardRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeFxForward(payload);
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
    api.getFxForwardPresets().then(setPresets).catch(() => {});
    // Auto-analyze once on mount only, and only when the ticket is already
    // valid. A session-curve change while this tab is open never auto-reprices;
    // the user must click Price & Analyze. App unmounts inactive tabs, so a
    // later visit is a fresh mount and may auto-analyze once.
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(defaultForm(), sharedUsdCurve, sharedEurCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // USD notional and contracted outright keep EUR in sync until the user
  // edits EUR itself. FX spot is deliberately not part of this link.
  const updateUsdNotional = (value: number) => {
    setForm((prev) => {
      const next = { ...prev, usdNotional: value };
      if (!prev.eurOverridden) {
        const contracted = parsePositive(prev.contractedForwardText);
        next.eurNotionalText =
          contracted != null && Number.isFinite(value) && value > 0
            ? fmtNotionalInput(value / contracted)
            : '';
      }
      return next;
    });
  };

  const updateContractedForward = (value: string) => {
    setForm((prev) => {
      const next = { ...prev, contractedForwardText: value };
      if (!prev.eurOverridden) {
        const contracted = parsePositive(value);
        next.eurNotionalText =
          contracted != null &&
          Number.isFinite(prev.usdNotional) &&
          prev.usdNotional > 0
            ? fmtNotionalInput(prev.usdNotional / contracted)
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

  // Side changes what the delivery rows mean, so a switch clears the old
  // result instead of relabelling it. It never fires a request.
  const selectSide = (next: FxForwardSide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  // Tenor changes the value date, so the old result is cleared as well.
  const selectTenor = (next: string) => {
    if (next === form.tenor) return;
    setForm((prev) => ({ ...prev, tenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * The demo preset loads FX, contracted outright, USD notional and tenor
   * only. It never copies EUR quotes into ticket state — the EUR ESTR
   * session from Yield Curves is the single source of truth. Keeps the
   * user's side, resets EUR notional to USD / contracted and never fires a
   * request.
   */
  const applyPreset = (preset: FxForwardPreset) => {
    const request = preset.request;
    const fxSpot =
      request.fxSpot != null &&
      Number.isFinite(request.fxSpot) &&
      request.fxSpot > 0
        ? request.fxSpot
        : DEFAULT_FX_SPOT;
    const contractedForward =
      request.contractedForward != null &&
      Number.isFinite(request.contractedForward) &&
      request.contractedForward > 0
        ? request.contractedForward
        : DEFAULT_CONTRACTED_FORWARD;
    const usdNotional =
      request.usdNotional != null &&
      Number.isFinite(request.usdNotional) &&
      request.usdNotional > 0
        ? request.usdNotional
        : DEFAULT_USD_NOTIONAL;

    setForm((prev) => ({
      ...prev,
      fxSpotText: fxSpot.toFixed(2),
      contractedForwardText: contractedForward.toFixed(2),
      usdNotional,
      eurNotionalText: fmtNotionalInput(usdNotional / contractedForward),
      eurOverridden: false,
      tenor:
        request.tenor != null && TENORS.includes(request.tenor)
          ? request.tenor
          : prev.tenor,
      // Keep the user's side. Applying the demo must not force BUY_EUR.
      side: prev.side,
    }));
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
  const contractedForward = parsePositive(form.contractedForwardText);
  const eurNotional = parsePositive(form.eurNotionalText);
  const usdNotionalOk =
    Number.isFinite(form.usdNotional) && form.usdNotional > 0;
  const tenorOk = TENORS.includes(form.tenor);

  const canPrice =
    !usdMissing &&
    !usdMismatch &&
    !eurMissing &&
    !eurMismatch &&
    !eurDateMismatch &&
    fxSpot != null &&
    contractedForward != null &&
    eurNotional != null &&
    usdNotionalOk &&
    tenorOk;

  const missingInputs = [
    fxSpot == null ? 'a positive USD per EUR FX spot' : null,
    contractedForward == null ? 'a positive contracted outright' : null,
    !usdNotionalOk || eurNotional == null
      ? 'positive USD and EUR notionals'
      : null,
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

  const fxSpotDisplay = result?.fxSpot ?? fxSpot;
  const fxConvention = fxConventionLabel(
    result?.fxQuoteConvention ?? 'DOMESTIC_PER_FOREIGN'
  );
  const fxSource = fxSummary?.sourceCurrency ?? 'EUR';
  const fxTarget = fxSummary?.targetCurrency ?? 'USD';
  const fxSpotDate = result?.spotDate ?? '—';
  const fxValueDate = result?.valueDate ?? '—';

  return (
    <div className="workbench-grid fx-forward-grid">
      {/* Left: session USD SOFR + EUR ESTR, FX and ticket terms */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>USD / EUR FX Forward</h2>
          <span className="pill">Outright · T+2 spot</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR book curve</span>
          </div>
          {sharedUsdCurve && isUsdSofrCurve(sharedUsdCurve) ? (
            <p className="source-note">
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>{' '}
              · session · as of{' '}
              <span className="mono">{sharedUsdCurve.evaluationDate}</span> · used to
              discount the USD delivery leg. Attached from the last successful USD
              bootstrap in <strong>Yield Curves</strong>.
            </p>
          ) : (
            <p className="source-note warn">
              No USD SOFR session curve. Open <strong>Yield Curves</strong> and bootstrap
              the <span className="mono">USD SOFR</span> preset. This tab never falls back
              to a flat discount curve or an FX of 1.
            </p>
          )}
          {usdMismatch && sharedUsdCurve && (
            <p className="source-note warn">
              The USD slot holds{' '}
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>
              . FX Forward is locked to <span className="mono">USD SOFR</span>; pricing is
              disabled.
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
                  title={`${preset.description} · loads FX, contracted outright, notionals and tenor; keeps your side; does not copy EUR quotes — attach EUR ESTR on Yield Curves`}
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
                <span className="mono">{sharedEurCurve.evaluationDate}</span> · attached
                from the last successful EUR bootstrap in <strong>Yield Curves</strong>.
                Not a cross-currency implied discount curve.
              </p>
            ) : (
              <p className="source-note warn">
                No EUR ESTR session curve. Open <strong>Yield Curves</strong>, load the{' '}
                <span className="mono">EUR ESTR OIS</span> chip and Bootstrap. This ticket
                does not keep local EUR pillars.
              </p>
            )}
            {eurMismatch && sharedEurCurve && (
              <p className="source-note warn">
                The EUR slot holds{' '}
                <span className="mono">
                  {sharedEurCurve.currency} {sharedEurCurve.overnightIndex}
                </span>
                . FX Forward requires <span className="mono">EUR ESTR</span>; pricing is
                disabled.
              </p>
            )}
            {eurDateMismatch && sharedUsdCurve && sharedEurCurve && (
              <p className="source-note warn">
                Re-bootstrap EUR ESTR on Yield Curves at as-of{' '}
                <span className="mono">{sharedUsdCurve.evaluationDate}</span>. The EUR
                session as-of is{' '}
                <span className="mono">{sharedEurCurve.evaluationDate}</span>; this
                client will not rewrite it.
              </p>
            )}
          </div>

          <div className="field-grid-3">
            <label>
              <span>Evaluation (session as-of)</span>
              <input
                type="date"
                value={sharedUsdCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Spot Date (locked)</span>
              <input
                type="text"
                className="fx-forward-locked-input"
                value="Spot (T+2)"
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Value Date (locked)</span>
              <input
                type="text"
                className="fx-forward-locked-input"
                value="Spot + tenor"
                disabled
                readOnly
              />
            </label>
          </div>

          <p className="form-note source-footnote">
            Evaluation is locked to the session curve as-of. Spot is T+2 on the joint US
            SOFR / TARGET calendar and the value date is spot + tenor, holiday-rolled by
            the service. There is no free date picker; the POST omits a value date.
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
                onChange={(e) =>
                  setForm((prev) => ({ ...prev, fxSpotText: e.target.value }))
                }
              />
            </label>
          </div>

          <label>
            <span>Contracted Outright (USD per EUR, required)</span>
            <input
              type="number"
              step="0.0001"
              min={0}
              value={form.contractedForwardText}
              onChange={(e) => updateContractedForward(e.target.value)}
            />
          </label>

          <p className="source-note">
            <strong>USD per EUR</strong> demo FX spot and contracted outright, not live
            market data. The contracted outright is the ticket rate, not automatically
            the fair forward. Blank or non-positive values disable pricing; there is no
            silent FX = 1 fallback.
          </p>

          <div className="field-grid-2">
            <label>
              <span>USD Notional (primary)</span>
              <input
                type="number"
                step="any"
                min={1}
                value={form.usdNotional}
                onChange={(e) => updateUsdNotional(Number(e.target.value))}
              />
            </label>
            <label>
              <span>EUR Notional (editable)</span>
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
            EUR defaults to USD / contracted outright and stays in sync while you change
            USD notional or the contracted rate. Editing EUR overrides that link, so
            unmatched notionals are allowed. Applying the demo preset resets EUR to
            USD / contracted.
          </p>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">EUR versus USD</span>
            </div>
            <div className="segmented cols-2 fx-forward-side">
              <button
                type="button"
                className={form.side === 'BUY_EUR' ? 'active' : ''}
                onClick={() => selectSide('BUY_EUR')}
              >
                Buy EUR / sell USD
              </button>
              <button
                type="button"
                className={form.side === 'SELL_EUR' ? 'active' : ''}
                onClick={() => selectSide('SELL_EUR')}
              >
                Sell EUR / buy USD
              </button>
            </div>
            <p className="source-note">
              Default: buy EUR / sell USD (receive EUR, pay USD). Changing the side
              clears the previous result.
            </p>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze FX Forward'}
          </button>
        </form>

        {usdMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a USD SOFR curve is bootstrapped in the
            Yield Curves tab. There is no silent flat-discount fallback.
          </p>
        )}

        {!usdMissing && usdMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-USD SOFR session curve. The service
            would reject this pair with HTTP 400.
          </p>
        )}

        {!usdMissing && !usdMismatch && eurMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until an EUR ESTR curve is bootstrapped in Yield
            Curves.
          </p>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && eurMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-EUR ESTR foreign session curve.
          </p>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && !eurMismatch && eurDateMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until EUR ESTR is re-bootstrapped at as-of{' '}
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

      {/* Right: provenance, hero forwards, book NPV, deliveries */}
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
                  {fxSpotDisplay != null ? fmtFx(fxSpotDisplay) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Source → target</span>
                <span className="prov-value mono">
                  {fxSource} → {fxTarget}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Spot date</span>
                <span className="prov-value mono">{fxSpotDate}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Value date</span>
                <span className="prov-value mono">{fxValueDate}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">FX convention</span>
                <span className="prov-value mono">{fxConvention}</span>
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
              <span className="mono">USD SOFR</span> preset. The last successful USD
              bootstrap is attached here as the book curve.
            </p>
            <p className="muted">
              FX desks also need an EUR ESTR session from Yield Curves. There is no
              flat-discount, ticket-local EUR pillar or FX = 1 fallback.
            </p>
          </div>
        )}

        {!usdMissing && usdMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD SOFR required</div>
            <h3>The USD session curve is not USD SOFR</h3>
            <p>
              This ticket is locked to a <span className="mono">USD SOFR</span> book
              curve. The attached curve is{' '}
              <span className="mono">
                {sharedUsdCurve?.currency} {sharedUsdCurve?.overnightIndex}
              </span>
              .
            </p>
            <p className="muted">
              Switch to the <span className="mono">USD SOFR</span> preset in Yield Curves,
              bootstrap it, then return here. Pricing is disabled until then.
            </p>
          </div>
        )}

        {!usdMissing && !usdMismatch && eurMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">EUR session required</div>
            <h3>No EUR ESTR session curve</h3>
            <p>
              Open <strong>Yield Curves</strong>, load the{' '}
              <span className="mono">EUR ESTR OIS</span> chip and Bootstrap. The USD
              session stays attached — EUR bootstrap no longer overwrites it.
            </p>
            <p className="muted">
              This ticket does not keep local EUR pillars and does not auto-bootstrap a
              demo curve.
            </p>
          </div>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && eurMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">EUR ESTR required</div>
            <h3>The EUR session curve is not EUR ESTR</h3>
            <p>
              The EUR slot holds{' '}
              <span className="mono">
                {sharedEurCurve?.currency} {sharedEurCurve?.overnightIndex}
              </span>
              . Bootstrap <span className="mono">EUR ESTR</span> on Yield Curves.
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
              <span className="mono">{sharedUsdCurve?.evaluationDate}</span>. The EUR
              session as-of is{' '}
              <span className="mono">{sharedEurCurve?.evaluationDate}</span>.
            </p>
            <p className="muted">
              This client will not rewrite the EUR evaluation date without a bootstrap.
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
            <p className="muted">
              FX spot, contracted outright and notionals are ticket inputs. Both discount
              curves come from Yield Curves sessions — never live market data.
            </p>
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
                  : 'The ticket is valid. One POST sends the session USD SOFR and EUR ESTR curves, FX spot, contracted outright and the terms above.'}
              </p>
            </div>
          )}

        {result && (
          <>
            <div className="bond-metrics-primary fx-forward-metrics">
              <div className="metric-tile">
                <div className="metric-label">Fair Forward</div>
                <div className="metric-value mono emerald">
                  {fmtFx(result.fairForward)}
                </div>
                <div className="metric-note">
                  USD per EUR · spot {fmtFx(result.fxSpot)} · contracted{' '}
                  {fmtFx(result.contractedForward)}
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Forward Points</div>
                <div
                  className={`metric-value mono ${
                    result.forwardPoints >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtSignedPips(result.forwardPoints)}
                </div>
                <div className="metric-note">
                  signed EURUSD pips · (fair − spot) × 10,000
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">NPV (USD)</div>
                <div className="metric-value mono">{fmtMoney(result.npvUsd)}</div>
                <div className="metric-note">
                  {result.sideLabel} · book NPV in the target currency
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Execution &amp; Book NPV</h3>
                <span className="muted">{result.engine}</span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">FX delta · per 1%</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.fxDeltaUsd)}
                  </span>
                  <span className="metric-note">spot × 1.01 · USD book NPV</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">NPV (EUR)</span>
                  <span className="metric-v mono">{fmtMoney(result.npvEur)}</span>
                  <span className="metric-note">
                    source-currency value · not the hero book NPV
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Contracted / Fair</span>
                  <span className="metric-v mono fx-forward-contract-pair">
                    {fmtFx(result.contractedForward)} / {fmtFx(result.fairForward)}
                  </span>
                  <span className="metric-note">
                    ticket / fair · USD per EUR
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v">{result.engine}</span>
                  <span className="metric-note">
                    official DiscountingFxForwardEngine
                  </span>
                </div>
                <div className="risk-cell quiet">
                  <span className="metric-k">Elapsed</span>
                  <span className="metric-v mono">
                    {result.elapsedMs.toFixed(1)} ms
                  </span>
                  <span className="metric-note">{result.tenor} tenor</span>
                </div>
              </div>

              <div className="analytics-strip fx-forward-analytics">
                <div className="analytics-cell">
                  <span className="metric-k">Spot Date</span>
                  <span className="metric-v mono">{result.spotDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Value Date</span>
                  <span className="metric-v mono">{result.valueDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Tenor</span>
                  <span className="metric-v mono">{result.tenor}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Ticket Side</span>
                  <span className="metric-v fx-forward-side-value">
                    {result.sideLabel}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">FX Spot</span>
                  <span className="metric-v mono">{fmtFx(result.fxSpot)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Notionals</span>
                  <span className="metric-v mono fx-forward-notional-pair">
                    USD {fmtMoney(result.usdNotional)} · EUR{' '}
                    {fmtMoney(result.eurNotional)}
                  </span>
                </div>
              </div>

              <p className="form-note note-line">
                {result.sideLabel} · contracted{' '}
                <span className="mono">{fmtFx(result.contractedForward)}</span> · fair{' '}
                <span className="mono">{fmtFx(result.fairForward)}</span> · points{' '}
                <span className="mono">{fmtSignedPips(result.forwardPoints)} pips</span> ·{' '}
                {fxConvention}. NPV (USD) is the book value; NPV (EUR) is the
                source-currency engine value.
              </p>
            </div>

            <DeliveryTable
              rows={result.deliveries}
              valueDate={result.valueDate}
            />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">
                No live FX feed: the {fmtFx(result.fxSpot)} USD per EUR spot and{' '}
                {fmtFx(result.contractedForward)} contracted outright are demo ticket
                inputs. The fair forward and forward points are outputs implied by spot
                and the two OIS curves, not quoted market points.
              </p>
              <p className="form-note source-footnote">
                The EUR ESTR curve is the Yield Curves session, not a
                cross-currency implied discount curve. The spot date is T+2 and the value
                date is spot + tenor on the joint US SOFR / TARGET calendar, both computed
                by the service.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
