import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  EquityTrsPaymentFrequency,
  EquityTrsPreset,
  EquityTrsRequest,
  EquityTrsResponse,
  EquityTrsSide,
  OisBootstrapRequest,
} from '../types/api';

const TENORS = ['6M', '1Y', '2Y', '3Y', '5Y', '7Y', '10Y', '15Y', '20Y', '30Y'];

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

const LEVEL_SOURCE_LABEL: Record<string, string> = {
  SPOT_PROXY: 'Spot proxy',
  FORECAST: 'Forecast',
  FIXING: 'Fixing',
};

const levelSourceLabel = (source: string | null | undefined) =>
  source ? LEVEL_SOURCE_LABEL[source] ?? source : '—';

const sideLabel = (side: string) =>
  side === 'PAY_EQUITY'
    ? 'Pay equity / receive funding'
    : 'Receive equity / pay funding';

const frequencyLabel = (frequency: string) =>
  frequency === 'ONCE'
    ? 'Once'
    : frequency === 'QUARTERLY'
      ? 'Quarterly'
      : frequency;

const dayCountLabel = (dayCount: string) =>
  dayCount === 'ACT_360'
    ? 'Act/360'
    : dayCount === 'ACT_365F'
      ? 'Act/365F'
      : dayCount;

const conventionLabel = (convention: string) =>
  convention === 'FOLLOWING' ? 'Following' : convention;

const rateToPercentText = (rate: number) =>
  String(Number((rate * 100).toFixed(6)));

const rateToBpText = (rate: number) =>
  String(Number((rate * 10_000).toFixed(6)));

/** Required strictly positive value; blank or invalid is null. */
const parseRequiredPositive = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
};

/** Required non-negative value; blank is missing, an explicit 0 is valid. */
const parseRequiredNonNegative = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) && parsed >= 0 ? parsed : null;
};

const parseFiniteNumber = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : null;
};

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtLevel = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtPct = (n: number, digits = 4) => `${(n * 100).toFixed(digits)}%`;

const fmtBps = (n: number, digits = 2) => `${n.toFixed(digits)} bp`;

interface EquityTrsForm {
  indexName: string;
  calendar: string;
  /** Required positive index level. */
  spotText: string;
  /** Percent in the UI; sent as a decimal. Blank disables pricing. */
  dividendYieldPctText: string;
  notional: number;
  tenor: string;
  side: EquityTrsSide;
  /** Basis points in the UI; sent as a decimal. */
  marginBpText: string;
  frequency: EquityTrsPaymentFrequency;
}

const defaultForm = (): EquityTrsForm => ({
  indexName: 'USD-DEMO-LARGECAP',
  calendar: 'US_NYSE',
  spotText: '5800',
  dividendYieldPctText: '1.40',
  notional: 10_000_000,
  tenor: '1Y',
  side: 'RECEIVE_EQUITY',
  marginBpText: '35',
  frequency: 'ONCE',
});

interface EquityTrsWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. This tab never bootstraps or edits quotes and never
   * falls back to a flat discount curve or a flat dividend yield.
   */
  sharedCurve: OisBootstrapRequest | null;
}

export const EquityTrsWorkbench: React.FC<EquityTrsWorkbenchProps> = ({
  sharedCurve,
}) => {
  const [presets, setPresets] = useState<EquityTrsPreset[]>([]);
  const [form, setForm] = useState<EquityTrsForm>(defaultForm);
  const [result, setResult] = useState<EquityTrsResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null until the session curve, a
   * positive spot and an explicit dividend yield (including a typed 0) are
   * all present. Start and end are omitted on purpose: the service rolls the
   * start from the curve as-of and applies the tenor.
   */
  const buildPayload = (
    ticket: EquityTrsForm,
    curve: OisBootstrapRequest | null
  ): EquityTrsRequest | null => {
    if (!curve) return null;
    if (!ticket.indexName.trim() || !ticket.calendar.trim()) return null;
    if (!Number.isFinite(ticket.notional) || ticket.notional <= 0) return null;
    if (!ticket.tenor) return null;

    const spot = parseRequiredPositive(ticket.spotText);
    const dividendYieldPct = parseRequiredNonNegative(
      ticket.dividendYieldPctText
    );
    const marginBp = parseFiniteNumber(ticket.marginBpText);
    if (spot == null || dividendYieldPct == null || marginBp == null) return null;

    return {
      evaluationDate: curve.evaluationDate,
      discountCurve: curve,
      equity: {
        name: ticket.indexName.trim(),
        currency: curve.currency,
        calendar: ticket.calendar,
        spot,
        dividendYield: dividendYieldPct / 100,
        dividendDayCounter: 'ACT_365F',
      },
      side: ticket.side,
      notional: ticket.notional,
      tenor: ticket.tenor,
      margin: marginBp / 10_000,
      gearing: 1,
      equityPaymentFrequency: ticket.frequency,
      fundingDayCounter: 'ACT_360',
      paymentConvention: 'FOLLOWING',
      paymentDelay: 0,
    };
  };

  const runAnalysis = async (payload: EquityTrsRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeEquityTrs(payload);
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
    api.getEquityTrsPresets().then(setPresets).catch(() => {});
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

  const updateField = <K extends keyof EquityTrsForm>(
    key: K,
    value: EquityTrsForm[K]
  ) => {
    setForm((prev) => ({ ...prev, [key]: value }));
  };

  // Side changes what the cash flows mean, so a switch clears the old result
  // instead of relabelling it. It never fires a request.
  const selectSide = (next: EquityTrsSide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  // Payment frequency changes the equity leg, so the old result is cleared.
  const selectFrequency = (next: EquityTrsPaymentFrequency) => {
    if (next === form.frequency) return;
    setForm((prev) => ({ ...prev, frequency: next }));
    setResult(null);
    setError(null);
  };

  // The preset loads the demo equity market and sample terms only. It keeps
  // the session curve, the user's side and the user's equity frequency, and
  // never fires a request.
  const applyPreset = (preset: EquityTrsPreset) => {
    const request = preset.request;
    const equity = request.equity;
    setForm((prev) => ({
      ...prev,
      indexName:
        equity?.name != null && equity.name.trim() !== ''
          ? equity.name
          : prev.indexName,
      calendar:
        equity?.calendar != null && equity.calendar.trim() !== ''
          ? equity.calendar
          : prev.calendar,
      spotText:
        equity?.spot != null ? String(equity.spot) : prev.spotText,
      dividendYieldPctText:
        equity?.dividendYield != null
          ? rateToPercentText(equity.dividendYield)
          : prev.dividendYieldPctText,
      notional:
        Number.isFinite(request.notional) && request.notional > 0
          ? request.notional
          : prev.notional,
      tenor:
        request.tenor != null && TENORS.includes(request.tenor)
          ? request.tenor
          : prev.tenor,
      marginBpText:
        request.margin != null
          ? rateToBpText(request.margin)
          : prev.marginBpText,
      // Keep the user's side and frequency. Applying the demo must not force
      // receive equity or silently revert Quarterly to Once.
      side: prev.side,
      frequency: prev.frequency,
    }));
    setResult(null);
    setError(null);
  };

  const curveMissing = !sharedCurve;
  const spot = parseRequiredPositive(form.spotText);
  const dividendYieldPct = parseRequiredNonNegative(
    form.dividendYieldPctText
  );
  const marginBp = parseFiniteNumber(form.marginBpText);
  const nameMissing = form.indexName.trim() === '';
  const calendarMissing = form.calendar.trim() === '';
  const equityMissing =
    spot == null || dividendYieldPct == null || nameMissing || calendarMissing;

  const canPrice =
    !curveMissing &&
    !equityMissing &&
    marginBp != null &&
    Number.isFinite(form.notional) &&
    form.notional > 0 &&
    form.tenor !== '';

  const oisSummary = result?.discountCurve ?? null;
  const equitySummary = result?.equity ?? null;

  const curveCurrency = oisSummary?.currency ?? sharedCurve?.currency ?? '—';
  const curveIndex =
    oisSummary?.overnightIndex ?? sharedCurve?.overnightIndex ?? '—';
  const curveInterpolation =
    oisSummary?.interpolation ?? sharedCurve?.interpolation ?? '—';
  const curveAsOf =
    oisSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const curveEnd = oisSummary?.curveEnd ?? '—';
  const curveSource = oisSummary
    ? oisSummary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const formDividendYield =
    dividendYieldPct != null ? dividendYieldPct / 100 : null;
  const equityName =
    equitySummary?.indexName ?? (form.indexName.trim() || '—');
  const equityCalendar =
    equitySummary?.calendar ?? (form.calendar.trim() || '—');
  const equityCurrency =
    equitySummary?.currency ?? sharedCurve?.currency ?? '—';
  const equitySpot = equitySummary?.spot ?? spot;
  const equityDividendYield =
    equitySummary?.dividendYield ?? formDividendYield;
  const startSource = result
    ? levelSourceLabel(result.startLevelSource)
    : 'Not yet priced';

  const fundingIndex =
    result?.fundingIndex ?? sharedCurve?.overnightIndex ?? 'SOFR';
  const equityTableSign = result?.side === 'PAY_EQUITY' ? -1 : 1;
  const fundingTableSign = -equityTableSign;

  return (
    <div className="workbench-grid equity-trs-grid">
      {/* Left: session OIS, demo equity market, ticket terms */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>Equity Total Return Swap</h2>
          <span className="pill">{fundingIndex} + margin</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">Same curve · three roles</span>
          </div>
          {sharedCurve ? (
            <p className="source-note">
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{sharedCurve.evaluationDate}</span> · used for
              discounting, {sharedCurve.overnightIndex} funding forecast and the equity
              interest / repo curve. The dividend yield is a separate input; this curve is
              never used as a dividend curve.
            </p>
          ) : (
            <p className="source-note warn">
              No bootstrapped curve in this session. Open <strong>Yield Curves</strong> and
              bootstrap one (the <span className="mono">USD SOFR</span> preset works as-is).
              This tab never falls back to a flat discount or flat funding curve.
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
                  title={`${preset.description} · loads the demo equity market and sample terms only`}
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
              <span className="source-label">Equity market (required)</span>
              <span className="pill">Illustrative demo</span>
            </div>

            <div className="field-grid-2">
              <label>
                <span>Index Name</span>
                <input
                  type="text"
                  value={form.indexName}
                  onChange={(e) => updateField('indexName', e.target.value)}
                />
              </label>
              <label>
                <span>Calendar</span>
                <input type="text" value={form.calendar} disabled readOnly />
              </label>
            </div>

            <div className="field-grid-2">
              <label>
                <span>Spot Level (required)</span>
                <input
                  type="number"
                  step="1"
                  min={0}
                  value={form.spotText}
                  onChange={(e) => updateField('spotText', e.target.value)}
                />
              </label>
              <label>
                <span>Dividend Yield (%, forecast)</span>
                <input
                  type="number"
                  step="0.01"
                  min={0}
                  value={form.dividendYieldPctText}
                  onChange={(e) =>
                    updateField('dividendYieldPctText', e.target.value)
                  }
                />
              </label>
            </div>

            <p className="source-note">
              Demo spot and dividend yield, not live market data. The continuously compounded
              Act/365F yield only forecasts the equity forward; it is not a cash dividend
              received. Enter an explicit 0 for a zero yield; a blank field disables pricing.
              Currency follows the session curve ({sharedCurve?.currency ?? '—'}).
            </p>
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
              <span>Start Date (locked, may roll)</span>
              <input
                type="date"
                value={sharedCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
          </div>

          <p className="form-note source-footnote">
            Start is locked to the session as-of. If that day is not good on both NYSE and
            the overnight fixing calendar, the service rolls it to the next good day; there
            is no free start-date picker.
          </p>

          <div className="field-grid-2">
            <label>
              <span>Tenor</span>
              <select
                value={form.tenor}
                onChange={(e) => updateField('tenor', e.target.value)}
              >
                {TENORS.map((tenor) => (
                  <option key={tenor} value={tenor}>
                    {tenor}
                  </option>
                ))}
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

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">Equity return vs funding</span>
            </div>
            <div className="segmented cols-2 equity-trs-side">
              <button
                type="button"
                className={form.side === 'RECEIVE_EQUITY' ? 'active' : ''}
                onClick={() => selectSide('RECEIVE_EQUITY')}
              >
                Receive equity / pay funding
              </button>
              <button
                type="button"
                className={form.side === 'PAY_EQUITY' ? 'active' : ''}
                onClick={() => selectSide('PAY_EQUITY')}
              >
                Pay equity / receive funding
              </button>
            </div>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Equity payments</span>
              <span
                className={`pill ${form.frequency === 'ONCE' ? '' : 'subtle'}`}
              >
                {form.frequency === 'ONCE'
                  ? 'Primary · Once'
                  : 'Secondary · Quarterly'}
              </span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.frequency === 'ONCE' ? 'active' : ''}
                onClick={() => selectFrequency('ONCE')}
              >
                Once (at maturity)
              </button>
              <button
                type="button"
                className={form.frequency === 'QUARTERLY' ? 'active' : ''}
                onClick={() => selectFrequency('QUARTERLY')}
              >
                Quarterly
              </button>
            </div>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Funding leg (required)</span>
              <span className="pill">{fundingIndex} + margin</span>
            </div>
            <div className="field-grid-2">
              <label>
                <span>{fundingIndex} + Margin (bp)</span>
                <input
                  type="number"
                  step="1"
                  value={form.marginBpText}
                  onChange={(e) => updateField('marginBpText', e.target.value)}
                />
              </label>
              <label>
                <span>Funding Day Count</span>
                <input type="text" value="Act/360" disabled readOnly />
              </label>
            </div>
            <p className="source-note">
              Compounded overnight funding on the session curve. The margin is quoted in
              basis points (35 = 0.0035). Gearing stays at 1.00×, payment convention is
              Following and payment delay is 0 days; these are hidden secondary terms.
            </p>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze TRS'}
          </button>
        </form>

        {curveMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a curve is bootstrapped in the Yield
            Curves tab. There is no silent flat-discount or flat-funding fallback.
          </p>
        )}

        {!curveMissing && equityMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the equity market is complete: a non-empty
            index name and calendar, a strictly positive spot, and an explicit dividend
            yield (0 is valid; blank is not).
          </p>
        )}

        {!curveMissing && !equityMissing && marginBp == null && (
          <p className="form-note source-footnote">
            Enter a finite funding margin in basis points. It may be negative; a blank field
            disables pricing.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, price / legs, equity and funding cash flows */}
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
                <span className="prov-label">Equity index</span>
                <span className="prov-value mono">{equityName}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Calendar</span>
                <span className="prov-value mono">{equityCalendar}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Currency</span>
                <span className="prov-value mono">{equityCurrency}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Spot</span>
                <span className="prov-value mono">
                  {equitySpot != null ? fmtLevel(equitySpot) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Dividend yield</span>
                <span className="prov-value mono">
                  {equityDividendYield != null
                    ? fmtPct(equityDividendYield, 2)
                    : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Start source</span>
                <span className="prov-value">{startSource}</span>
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
              <span className="mono">USD SOFR</span> preset loads and prices out of the
              box. The last successful bootstrap is attached here automatically.
            </p>
            <p className="muted">
              The same session curve is used for discounting, the overnight funding forecast
              and the equity interest / repo curve. The dividend yield is a separate ticket
              input; there is no flat-discount, flat-funding or zero-dividend fallback.
            </p>
          </div>
        )}

        {!curveMissing && equityMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Equity market required</div>
            <h3>Index, spot and an explicit dividend yield are required</h3>
            <p>
              Enter a non-empty index name, a strictly positive spot and a non-negative
              dividend yield. A blank yield disables pricing; an explicit{' '}
              <span className="mono">0</span> is a valid zero-yield forecast.
            </p>
            <p className="muted">
              The dividend yield is used only to forecast the equity forward. The session
              OIS curve is never used as a dividend curve.
            </p>
          </div>
        )}

        {!curveMissing && !equityMissing && !result && (
          <div className="panel empty-state">
            <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
            <h3>{loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}</h3>
            <p className="muted">
              {loading
                ? 'The session curve and equity market are valid; the request is in flight.'
                : 'The ticket is valid. One POST sends the session OIS curve, the equity market inputs and the terms above.'}
            </p>
          </div>
        )}

        {result && (
          <>
            <div className="bond-metrics-primary equity-trs-metrics">
              <div className="metric-tile">
                <div className="metric-label">NPV</div>
                <div className="metric-value mono">{fmtMoney(result.npv)}</div>
                <div className="metric-note">
                  {sideLabel(result.side)} ·{' '}
                  <span className="mono">{fmtMoney(result.notional)}</span> notional
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair Margin</div>
                <div className="metric-value mono emerald">
                  {fmtBps(result.fairMargin * 10_000, 2)}
                </div>
                <div className="metric-note">
                  par {result.fundingIndex} margin over funding · NPV = 0
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Implied Equity Return</div>
                <div className="metric-value mono">
                  {result.impliedEquityReturn != null
                    ? fmtPct(result.impliedEquityReturn, 3)
                    : '—'}
                </div>
                <div className="metric-note">
                  end / start − 1 · <span className="mono">{result.startDate}</span> →{' '}
                  <span className="mono">{result.endDate}</span>
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Equity Level: Start → End</div>
                <div className="metric-value mono equity-trs-levels">
                  {fmtLevel(result.equityStartLevel)} →{' '}
                  {fmtLevel(result.equityEndLevel)}
                </div>
                <div className="metric-note">
                  {levelSourceLabel(result.startLevelSource)} →{' '}
                  {levelSourceLabel(result.endLevelSource)}
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Legs &amp; Execution</h3>
                <span className="muted">{result.engine}</span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">Equity Leg NPV</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.equityLegNpv)}
                  </span>
                  <span className="metric-note">
                    signed API value · {sideLabel(result.side)}
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Funding Leg NPV</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.interestRateLegNpv)}
                  </span>
                  <span className="metric-note">
                    signed API value · {result.fundingIndex} funding
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v">{result.engine}</span>
                  <span className="metric-note">
                    {frequencyLabel(result.equityPaymentFrequency)} equity ·{' '}
                    {dayCountLabel(result.fundingDayCounter)} funding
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

              <div className="analytics-strip equity-trs-analytics">
                <div className="analytics-cell">
                  <span className="metric-k">Start Level</span>
                  <span className="metric-v mono">
                    {fmtLevel(result.equityStartLevel)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Start Source</span>
                  <span className="metric-v">
                    {levelSourceLabel(result.startLevelSource)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">End Level</span>
                  <span className="metric-v mono">
                    {fmtLevel(result.equityEndLevel)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">End Source</span>
                  <span className="metric-v">
                    {levelSourceLabel(result.endLevelSource)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Effective Start</span>
                  <span className="metric-v mono">{result.startDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Effective End</span>
                  <span className="metric-v mono">{result.endDate}</span>
                </div>
              </div>

              <p className="form-note note-line">
                {sideLabel(result.side)} · margin{' '}
                <span className="mono">
                  {fmtBps(result.margin * 10_000, 1)}
                </span>{' '}
                over {result.fundingIndex} · gearing{' '}
                <span className="mono">{result.gearing.toFixed(2)}×</span> ·{' '}
                {conventionLabel(result.paymentConvention)} · payment delay{' '}
                <span className="mono">{result.paymentDelay}d</span>. The leg NPVs above are
                the signed values returned by the API.
              </p>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Equity Cash Flows ({result.equityCashFlows.length})</h3>
                <span className="muted">Index return · signed by ticket side</span>
              </div>
              <div className="table-wrap">
                <table className="data-table equity-trs-cashflow-table">
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>Payment Date</th>
                      <th>Type</th>
                      <th>Period Start</th>
                      <th>Period End</th>
                      <th className="num">Start Level</th>
                      <th className="num">End Level</th>
                      <th className="num">Amount</th>
                      <th className="num">Discount Factor</th>
                      <th className="num">Present Value</th>
                    </tr>
                  </thead>
                  <tbody>
                    {result.equityCashFlows.map((cf) => (
                      <tr key={`equity-${cf.index}`}>
                        <td className="mono muted">{cf.index}</td>
                        <td className="mono">{cf.paymentDate}</td>
                        <td>
                          <span className="badge badge-cyan">{cf.type}</span>
                        </td>
                        <td className="mono">{cf.periodStart ?? '—'}</td>
                        <td className="mono">{cf.periodEnd ?? '—'}</td>
                        <td className="num mono">
                          {cf.startLevel != null
                            ? fmtLevel(cf.startLevel)
                            : '—'}
                        </td>
                        <td className="num mono">
                          {cf.endLevel != null ? fmtLevel(cf.endLevel) : '—'}
                        </td>
                        <td className="num mono">
                          {fmtMoney(cf.amount * equityTableSign)}
                        </td>
                        <td className="num mono">
                          {cf.discountFactor.toFixed(6)}
                        </td>
                        <td className="num mono">
                          {fmtMoney(cf.presentValue * equityTableSign)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Funding Cash Flows ({result.fundingCashFlows.length})</h3>
                <span className="muted">
                  {result.fundingIndex} compounding · signed by ticket side
                </span>
              </div>
              <div className="table-wrap">
                <table className="data-table equity-trs-cashflow-table">
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>Payment Date</th>
                      <th>Type</th>
                      <th className="num">Amount</th>
                      <th className="num">Discount Factor</th>
                      <th className="num">Present Value</th>
                    </tr>
                  </thead>
                  <tbody>
                    {result.fundingCashFlows.map((cf) => (
                      <tr key={`funding-${cf.index}`}>
                        <td className="mono muted">{cf.index}</td>
                        <td className="mono">{cf.paymentDate}</td>
                        <td>
                          <span className="badge badge-emerald">{cf.type}</span>
                        </td>
                        <td className="num mono">
                          {fmtMoney(cf.amount * fundingTableSign)}
                        </td>
                        <td className="num mono">
                          {cf.discountFactor.toFixed(6)}
                        </td>
                        <td className="num mono">
                          {fmtMoney(cf.presentValue * fundingTableSign)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="form-note note-line">
                Table amounts and present values apply the ticket side:{' '}
                {sideLabel(result.side)}. No dividend cash-flow rows are shown; the dividend
                yield only enters the equity forward forecast.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
