import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  OisBootstrapRequest,
  SofrCapFloorCashFlowRow,
  SofrCapFloorPreset,
  SofrCapFloorRequest,
  SofrCapFloorResponse,
  SofrCapFloorSide,
  SofrCapFloorStrikeSource,
  SofrCapFloorType,
} from '../types/api';

const TENORS = ['1Y', '2Y', '3Y', '5Y', '7Y', '10Y'];

const DEFAULT_NOTIONAL = 10_000_000;
/** UI percent text. 50 is sent on the wire as the decimal 0.50. */
const DEFAULT_FLAT_VOL_PCT_TEXT = '50';

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

const interpLabel = (interpolation: string) =>
  INTERP_LABEL[interpolation] ?? interpolation;

const isUsdSofrCurve = (curve: OisBootstrapRequest): boolean =>
  curve.currency.trim().toUpperCase() === 'USD' &&
  curve.overnightIndex.trim().toUpperCase() === 'SOFR';

const parseFiniteNumber = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : null;
};

const parsePositive = (text: string): number | null => {
  const parsed = parseFiniteNumber(text);
  return parsed != null && parsed > 0 ? parsed : null;
};

const parseNonNegative = (text: string): number | null => {
  const parsed = parseFiniteNumber(text);
  return parsed != null && parsed >= 0 ? parsed : null;
};

const percentText = (decimal: number) =>
  String(Number((decimal * 100).toFixed(6)));

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtRatePct = (rate: number) => `${(rate * 100).toFixed(4)}%`;

const fmtVolPct = (vol: number) => `${(vol * 100).toFixed(2)}%`;

const fmtSignedBp = (bp: number) => `${bp >= 0 ? '+' : ''}${bp.toFixed(2)}`;

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

const typeLabel = (type: SofrCapFloorType) => (type === 'CAP' ? 'Cap' : 'Floor');

const sideLabel = (side: SofrCapFloorSide) => (side === 'BUY' ? 'Buy' : 'Sell');

const strikeSourceLabel = (source: SofrCapFloorStrikeSource): string => {
  if (source === 'ATM_PLUS_100BP') return 'ATM + 100 bp';
  if (source === 'ATM_MINUS_100BP') return 'ATM − 100 bp';
  return 'Explicit';
};

const atmOffsetLabel = (type: SofrCapFloorType) =>
  type === 'CAP' ? 'ATM + 100 bp' : 'ATM − 100 bp';

interface SofrCapFloorForm {
  type: SofrCapFloorType;
  side: SofrCapFloorSide;
  tenor: string;
  notional: number;
  strikeMode: 'ATM' | 'EXPLICIT';
  /** Percent in the UI; sent as a decimal when the mode is EXPLICIT. */
  strikePctText: string;
  /** Percent in the UI; sent as a decimal. Open list: zero is allowed. */
  flatVolPctText: string;
}

const defaultForm = (): SofrCapFloorForm => ({
  type: 'CAP',
  side: 'BUY',
  tenor: '5Y',
  notional: DEFAULT_NOTIONAL,
  strikeMode: 'ATM',
  strikePctText: '',
  flatVolPctText: DEFAULT_FLAT_VOL_PCT_TEXT,
});

interface SofrCapFloorWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. This tab never bootstraps and never falls back to a
   * flat discount curve.
   */
  sharedCurve: OisBootstrapRequest | null;
}

const OptionletTable: React.FC<{
  rows: SofrCapFloorCashFlowRow[];
  side: SofrCapFloorSide;
}> = ({ rows, side }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Optionlet Cash Flows</h3>
      <span className="muted mono">{rows.length} quarterly coupons</span>
    </div>
    <div className="table-wrap">
      <table className="data-table sofr-capfloor-cashflow-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Payment Date</th>
            <th>Accrual Start</th>
            <th>Accrual End</th>
            <th>Fixing Date</th>
            <th className="num">Rate</th>
            <th className="num">Discount Factor</th>
            <th className="num">PV (USD)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={`sofr-capfloor-optionlet-${row.index}`}>
              <td className="mono muted">{row.index}</td>
              <td className="mono">{row.paymentDate}</td>
              <td className="mono">{row.accrualStart}</td>
              <td className="mono">{row.accrualEnd}</td>
              <td className="mono">{row.fixingDate}</td>
              <td className="num mono">{fmtRatePct(row.rate)}</td>
              <td className="num mono">{row.discountFactor.toFixed(6)}</td>
              <td className="num mono">{fmtMoney(row.presentValue)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      {rows.length} naked optionlet coupons on the quarterly schedule. Row present
      values are always from the <strong>Buy</strong> perspective.{' '}
      {side === 'SELL'
        ? 'This is a Sell ticket: only the headline NPV (USD) and premium (bp) flip sign.'
        : 'A Sell ticket would flip only the headline NPV (USD) and premium (bp).'}
    </p>
  </div>
);

export const SofrCapFloorWorkbench: React.FC<SofrCapFloorWorkbenchProps> = ({
  sharedCurve,
}) => {
  const [presets, setPresets] = useState<SofrCapFloorPreset[]>([]);
  const [form, setForm] = useState<SofrCapFloorForm>(defaultForm);
  const [result, setResult] = useState<SofrCapFloorResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null while the USD SOFR session
   * curve, notional, tenor, flat vol or an explicit strike are invalid.
   *
   * In ATM mode the body deliberately omits `strike`: the service computes
   * ATM on the uncapped overnight leg and applies ATM + 100 bp for a Cap or
   * ATM - 100 bp for a Floor. The effective start and end dates are never
   * sent; the service locks start to T+2 and end to start + tenor.
   */
  const buildPayload = (
    ticket: SofrCapFloorForm,
    curve: OisBootstrapRequest | null
  ): SofrCapFloorRequest | null => {
    if (!curve || !isUsdSofrCurve(curve)) return null;
    if (!TENORS.includes(ticket.tenor)) return null;
    if (!Number.isFinite(ticket.notional) || ticket.notional <= 0) return null;

    const flatVolPercent = parseNonNegative(ticket.flatVolPctText);
    if (flatVolPercent == null) return null;

    let strike: number | undefined;
    if (ticket.strikeMode === 'EXPLICIT') {
      const strikePercent = parsePositive(ticket.strikePctText);
      if (strikePercent == null) return null;
      strike = strikePercent / 100;
    }

    return {
      evaluationDate: curve.evaluationDate,
      type: ticket.type,
      side: ticket.side,
      notional: ticket.notional,
      tenor: ticket.tenor,
      ...(strike != null ? { strike } : {}),
      flatVol: flatVolPercent / 100,
      usdCurve: curve,
    };
  };

  const runAnalysis = async (payload: SofrCapFloorRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeSofrCapFloor(payload);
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
    api.getSofrCapFloorPresets().then(setPresets).catch(() => {});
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

  // Type changes the ATM offset and the payoff, so the old result is cleared.
  const selectType = (next: SofrCapFloorType) => {
    if (next === form.type) return;
    setForm((prev) => ({ ...prev, type: next }));
    setResult(null);
    setError(null);
  };

  // Side changes what the headline NPV means, so a switch clears the result.
  const selectSide = (next: SofrCapFloorSide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  // Tenor changes effective dates, so the old result is cleared as well.
  const selectTenor = (next: string) => {
    if (next === form.tenor) return;
    setForm((prev) => ({ ...prev, tenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * The demo preset loads notional, tenor and flat vol. It returns the strike
   * to the ATM +/- 100 bp mode, keeps the user's type and side and the session
   * USD SOFR curve, and never fires a request.
   */
  const applyPreset = (preset: SofrCapFloorPreset) => {
    const request = preset.request;
    setForm((prev) => {
      const presetNotional =
        Number.isFinite(request.notional) && request.notional > 0
          ? request.notional
          : prev.notional;
      const presetVol =
        Number.isFinite(request.flatVol) && request.flatVol >= 0
          ? request.flatVol
          : null;
      return {
        ...prev,
        type: prev.type,
        side: prev.side,
        tenor: TENORS.includes(request.tenor) ? request.tenor : prev.tenor,
        notional: presetNotional,
        strikeMode: 'ATM',
        strikePctText: '',
        flatVolPctText:
          presetVol != null ? percentText(presetVol) : prev.flatVolPctText,
      };
    });
    setResult(null);
    setError(null);
  };

  const curveMissing = !sharedCurve;
  const curveMismatch = sharedCurve != null && !isUsdSofrCurve(sharedCurve);
  const notionalOk =
    Number.isFinite(form.notional) && form.notional > 0;
  const tenorOk = TENORS.includes(form.tenor);
  const flatVolPercent = parseNonNegative(form.flatVolPctText);
  const explicitStrikePercent =
    form.strikeMode === 'EXPLICIT'
      ? parsePositive(form.strikePctText)
      : null;
  const strikeOk =
    form.strikeMode === 'ATM' || explicitStrikePercent != null;

  const canPrice =
    !curveMissing &&
    !curveMismatch &&
    notionalOk &&
    tenorOk &&
    flatVolPercent != null &&
    strikeOk;

  const missingInputs = [
    !tenorOk ? 'a tenor' : null,
    !notionalOk ? 'a positive USD notional' : null,
    flatVolPercent == null ? 'a non-negative flat Black vol' : null,
    !strikeOk ? 'a positive explicit strike' : null,
  ].filter((item): item is string => item != null);

  const curveSummary = result?.usdCurve ?? null;
  const volSummary = result?.volatility ?? null;

  const usdCurrency = curveSummary?.currency ?? sharedCurve?.currency ?? 'USD';
  const usdIndex =
    curveSummary?.overnightIndex ?? sharedCurve?.overnightIndex ?? 'SOFR';
  const usdInterpolation =
    curveSummary?.interpolation ??
    sharedCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const usdAsOf =
    curveSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const usdCurveEnd = curveSummary?.curveEnd ?? '—';
  const usdSource = curveSummary
    ? curveSourceLabel(curveSummary.curveReused)
    : 'Not yet priced';

  const volDecimal =
    volSummary?.flatVol ??
    (flatVolPercent != null ? flatVolPercent / 100 : null);
  const volModel = volSummary?.model ?? 'Black';
  const volType =
    volSummary?.volatilityType === 'SHIFTED_LOGNORMAL'
      ? 'Shifted lognormal'
      : volSummary?.volatilityType ?? 'Shifted lognormal';
  const volDisplacement = volSummary?.displacement ?? 0;
  const volLive = volSummary?.live ? 'Yes' : 'No';
  const volNote =
    volSummary?.note ??
    'Flat demo Black vol only; not a term surface and not live market data.';

  return (
    <div className="workbench-grid sofr-capfloor-grid">
      {/* Left: session USD SOFR and the compounded Cap/Floor ticket */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>USD SOFR Cap/Floor</h2>
          <span className="pill">Compounded overnight · T+2</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR book curve</span>
          </div>
          {sharedCurve ? (
            <p className="source-note">
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{sharedCurve.evaluationDate}</span> · used
              to discount the optionlets and compute ATM. Attached from the last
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
              . SOFR Cap/Floor is locked to a <span className="mono">USD SOFR</span>{' '}
              session curve. Switch the Yield Curves preset to USD SOFR; pricing is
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
                  title={`${preset.description} · loads the demo notional, tenor and flat vol; returns to ATM ± 100 bp and keeps your type and side`}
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
          <div className="field-grid-3">
            <label>
              <span>Evaluation (session as-of)</span>
              <input
                type="date"
                value={sharedCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Start (T+2)</span>
              <input
                type="text"
                className="sofr-capfloor-locked-input"
                value="Start (T+2)"
                disabled
                readOnly
              />
            </label>
            <label>
              <span>End</span>
              <input
                type="text"
                className="sofr-capfloor-locked-input"
                value="Start + tenor"
                disabled
                readOnly
              />
            </label>
          </div>

          <p className="form-note source-footnote">
            Evaluation is locked to the session curve as-of. Start is T+2 on the US SOFR
            calendar and End is Start + tenor, holiday-rolled by the service. There is no
            free date picker; the effective dates come back in the results.
          </p>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Type (required)</span>
              <span className="pill">Naked optionlets</span>
            </div>
            <div className="segmented cols-2 sofr-capfloor-type">
              <button
                type="button"
                className={form.type === 'CAP' ? 'active' : ''}
                onClick={() => selectType('CAP')}
              >
                Cap
              </button>
              <button
                type="button"
                className={form.type === 'FLOOR' ? 'active' : ''}
                onClick={() => selectType('FLOOR')}
              >
                Floor
              </button>
            </div>
            <p className="source-note">
              A Cap pays when compounded SOFR fixes above the strike; a Floor pays below
              it. Default: Cap. Changing the type clears the previous result.
            </p>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">Buy / Sell</span>
            </div>
            <div className="segmented cols-2 sofr-capfloor-side">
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
              Default: Buy. Sell flips the sign of the headline NPV (USD) and premium
              (bp); the optionlet row present values stay Buy perspective.
            </p>
          </div>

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
              <span>USD Notional</span>
              <input
                type="number"
                step="1000000"
                min={1}
                value={form.notional}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    notional: Number(e.target.value),
                  }))
                }
              />
            </label>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Strike (required)</span>
              <span className="pill">Default ATM ± 100 bp</span>
            </div>
            <div className="segmented cols-2 sofr-capfloor-strike-mode">
              <button
                type="button"
                className={form.strikeMode === 'ATM' ? 'active' : ''}
                onClick={() =>
                  setForm((prev) => ({ ...prev, strikeMode: 'ATM' }))
                }
              >
                ATM ± 100 bp
              </button>
              <button
                type="button"
                className={form.strikeMode === 'EXPLICIT' ? 'active' : ''}
                onClick={() =>
                  setForm((prev) => ({ ...prev, strikeMode: 'EXPLICIT' }))
                }
              >
                Explicit strike
              </button>
            </div>
            {form.strikeMode === 'ATM' ? (
              <>
                <p className="source-note">
                  <strong>{atmOffsetLabel(form.type)}</strong> · the POST omits{' '}
                  <span className="mono">strike</span>; the service computes ATM on the
                  uncapped overnight leg and rounds the ± 100 bp offset to 1 bp.
                </p>
              </>
            ) : (
              <>
                <label>
                  <span>Explicit Strike (%)</span>
                  <input
                    type="number"
                    step="0.0001"
                    min={0}
                    value={form.strikePctText}
                    onChange={(e) =>
                      setForm((prev) => ({
                        ...prev,
                        strikePctText: e.target.value,
                      }))
                    }
                  />
                </label>
                <p className="source-note">
                  Percent in the UI; sent as a decimal rate. Blank, zero or negative
                  values disable pricing.
                </p>
              </>
            )}
          </div>

          <label>
            <span>Flat Black Vol (%)</span>
            <input
              type="number"
              step="0.1"
              min={0}
              value={form.flatVolPctText}
              onChange={(e) =>
                setForm((prev) => ({
                  ...prev,
                  flatVolPctText: e.target.value,
                }))
              }
            />
          </label>
          <p className="source-note">
            Demo flat Black (shifted-lognormal) optionlet vol, <strong>not live market
            data</strong>. UI percent; sent as a decimal (50 → 0.50). Zero is allowed;
            blank or negative disables pricing.
          </p>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Conventions (locked)</span>
              <span className="pill">Not free controls</span>
            </div>
            <div className="analytics-strip sofr-capfloor-conventions">
              <div className="analytics-cell">
                <span className="metric-k">Frequency</span>
                <span className="metric-v mono">Quarterly</span>
              </div>
              <div className="analytics-cell">
                <span className="metric-k">Day Count</span>
                <span className="metric-v mono">Act/360</span>
              </div>
              <div className="analytics-cell">
                <span className="metric-k">Rate Averaging</span>
                <span className="metric-v mono">Compounded in arrears</span>
              </div>
              <div className="analytics-cell">
                <span className="metric-k">Lookback / Lockout</span>
                <span className="metric-v mono">None</span>
              </div>
            </div>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze Cap/Floor'}
          </button>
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
            would reject this ticket with HTTP 400.
          </p>
        )}

        {!curveMissing && !curveMismatch && missingInputs.length > 0 && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the ticket is complete:{' '}
            {missingInputs.join(', ')}.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, NPV / premium, engine caveats, optionlet table */}
      <section className="results-column">
        {sharedCurve && (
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
                <span className="prov-label">Flat Black vol</span>
                <span className="prov-value mono">
                  {volDecimal != null ? fmtVolPct(volDecimal) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Model</span>
                <span className="prov-value">{volModel}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Volatility type</span>
                <span className="prov-value">{volType}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Displacement</span>
                <span className="prov-value mono">
                  {volDisplacement.toFixed(2)}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Live feed</span>
                <span className="prov-value">{volLive}</span>
              </div>
            </div>
            <p className="form-note source-footnote">{volNote}</p>
          </>
        )}

        {curveMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session curve required</div>
            <h3>No bootstrapped OIS curve in this session</h3>
            <p>
              Open the <strong>Yield Curves</strong> tab and bootstrap the{' '}
              <span className="mono">USD SOFR</span> preset. The last successful bootstrap
              is attached here automatically as the USD book curve.
            </p>
            <p className="muted">
              There is no flat-discount fallback, and this tab never builds its own curve.
            </p>
          </div>
        )}

        {!curveMissing && curveMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD SOFR required</div>
            <h3>The attached session curve is not USD SOFR</h3>
            <p>
              This ticket is locked to a <span className="mono">USD SOFR</span> book
              curve. The attached curve is{' '}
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
              The flat Black vol and the ATM ± 100 bp strike are demo inputs, not live
              market data.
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
                  ? 'The USD SOFR session curve and the ticket are valid; the request is in flight.'
                  : 'The ticket is valid. One POST sends the session USD SOFR curve, the terms above and the flat Black vol.'}
              </p>
            </div>
          )}

        {result && (
          <>
            <div className="bond-metrics-primary sofr-capfloor-metrics">
              <div className="metric-tile">
                <div className="metric-label">NPV (USD)</div>
                <div
                  className={`metric-value mono ${
                    result.npvUsd >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtMoney(result.npvUsd)}
                </div>
                <div className="metric-note">
                  {sideLabel(result.side)} {typeLabel(result.type)} ·{' '}
                  {result.side === 'SELL' ? 'sign flipped for Sell' : 'Buy perspective'}
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Premium (bp of notional)</div>
                <div
                  className={`metric-value mono ${
                    result.premiumBp >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtSignedBp(result.premiumBp)}
                </div>
                <div className="metric-note">
                  npvUsd / notional × 10,000 · signed
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">ATM</div>
                <div className="metric-value mono">{fmtRatePct(result.atmRate)}</div>
                <div className="metric-note">
                  CashFlows.atmRate on the uncapped overnight leg
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Applied Strike</div>
                <div className="metric-value mono">{fmtRatePct(result.strike)}</div>
                <div className="metric-note">
                  {strikeSourceLabel(result.strikeSource)} · source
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
                  <span className="metric-k">IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.ir01)}
                  </span>
                  <span className="metric-note">
                    +1bp continuous zero spread · signed NPV
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v sofr-capfloor-engine-value">
                    {result.engine}
                  </span>
                  <span className="metric-note">
                    naked optionlet coupons · Black compounding overnight
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Strike Source</span>
                  <span className="metric-v">
                    {strikeSourceLabel(result.strikeSource)}
                  </span>
                  <span className="metric-note">
                    {result.strikeSource === 'EXPLICIT'
                      ? 'explicit ticket input'
                      : 'service-computed and rounded to 1 bp'}
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Flat Black Vol</span>
                  <span className="metric-v mono">{fmtVolPct(result.flatVol)}</span>
                  <span className="metric-note">
                    demo input · not live market data
                  </span>
                </div>
                <div className="risk-cell quiet">
                  <span className="metric-k">Elapsed</span>
                  <span className="metric-v mono">
                    {result.elapsedMs.toFixed(1)} ms
                  </span>
                  <span className="metric-note">{result.tenor} tenor · one POST</span>
                </div>
              </div>

              <div className="analytics-strip sofr-capfloor-analytics">
                <div className="analytics-cell">
                  <span className="metric-k">Start</span>
                  <span className="metric-v mono">{result.startDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">End</span>
                  <span className="metric-v mono">{result.endDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Tenor</span>
                  <span className="metric-v mono">{result.tenor}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Type</span>
                  <span className="metric-v">{typeLabel(result.type)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Side</span>
                  <span className="metric-v">{sideLabel(result.side)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Notional</span>
                  <span className="metric-v mono">{fmtMoney(result.notional)}</span>
                </div>
              </div>

              <p className="form-note note-line">
                {sideLabel(result.side)} {typeLabel(result.type)} · strike{' '}
                <span className="mono">{fmtRatePct(result.strike)}</span> (
                {strikeSourceLabel(result.strikeSource)}) · ATM{' '}
                <span className="mono">{fmtRatePct(result.atmRate)}</span> ·{' '}
                {result.conventions}.
              </p>
            </div>

            {result.bucketedIr01 != null && result.bucketedIr01.length > 0 && (
              <div className="panel">
                <div className="panel-title-row">
                  <h3>Bucketed IR01 · per 1bp</h3>
                  <span className="muted">key-rate continuous zero · signed NPV</span>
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
                <h3>Model &amp; Data Caveats</h3>
                <span className="badge badge-amber">Experimental</span>
              </div>
              <div className="discount-source sofr-capfloor-engine">
                <div className="source-heading">
                  <span className="source-label">Engine</span>
                  <span className="pill">Exact service label</span>
                </div>
                <p className="source-note">
                  <strong>{result.engine}</strong>
                </p>
                <p className="source-note warn">{result.disclaimer}</p>
                <p className="source-note">
                  The official compounding-overnight option methods are highly
                  experimental and ad-hoc. The flat Black vol and the ATM ± 100 bp strike
                  are demo inputs, not live market data. This is a compounded SOFR
                  Cap/Floor, not a classic Ibor CapFloor.
                </p>
              </div>
            </div>

            <OptionletTable rows={result.cashFlows} side={result.side} />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">
                No live vol or strike feed: {fmtVolPct(result.flatVol)} flat Black vol
                and {strikeSourceLabel(result.strikeSource).toLowerCase()} are demo
                ticket inputs. The service computes ATM from the attached USD SOFR
                session curve.
              </p>
              <p className="form-note source-footnote">
                Start is T+2 and End is Start + tenor on the US SOFR calendar, both
                computed by the service. Conventions are fixed: quarterly, Act/360,
                compounded in arrears, no lookback or lockout.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
