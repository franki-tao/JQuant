import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  Ir01Bucket,
  OisBootstrapRequest,
  OisCashFlowRow,
  OisCurrency,
  OisPreset,
  OisRequest,
  OisResponse,
  OisSide,
} from '../types/api';

const TENORS = ['1Y', '2Y', '3Y', '5Y', '7Y', '10Y', '15Y', '20Y', '30Y'] as const;
const DEFAULT_NOTIONAL = 10_000_000;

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

const isEurEstrCurve = (curve: OisBootstrapRequest): boolean =>
  curve.currency.trim().toUpperCase() === 'EUR' &&
  curve.overnightIndex.trim().toUpperCase() === 'ESTR';

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtRatePct = (n: number) => `${(n * 100).toFixed(4)}%`;

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

type FixedMode = 'SOLVE_PAR' | 'EXPLICIT';

interface OisForm {
  currency: OisCurrency;
  side: OisSide;
  tenor: string;
  notional: number;
  fixedMode: FixedMode;
  fixedRatePctText: string;
}

const defaultForm = (): OisForm => ({
  currency: 'USD',
  side: 'PAY_FIXED',
  tenor: '5Y',
  notional: DEFAULT_NOTIONAL,
  fixedMode: 'EXPLICIT',
  fixedRatePctText: '3.0000',
});

interface OisWorkbenchProps {
  sharedUsdCurve: OisBootstrapRequest | null;
  sharedEurCurve: OisBootstrapRequest | null;
}

const CashFlowTable: React.FC<{ rows: OisCashFlowRow[] }> = ({ rows }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Cash Flows</h3>
      <span className="muted mono">{rows.length} remaining</span>
    </div>
    <div className="table-wrap">
      <table className="data-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Payment</th>
            <th>Accrual Start</th>
            <th>Accrual End</th>
            <th>Type</th>
            <th className="num">Rate</th>
            <th className="num">Amount</th>
            <th className="num">DF</th>
            <th className="num">PV</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={`ois-cf-${row.index}-${row.type}`}>
              <td className="mono muted">{row.index}</td>
              <td className="mono">{row.paymentDate}</td>
              <td className="mono">{row.accrualStart ?? '—'}</td>
              <td className="mono">{row.accrualEnd ?? '—'}</td>
              <td>{row.type}</td>
              <td className="num mono">
                {row.rate != null ? fmtRatePct(row.rate) : '—'}
              </td>
              <td className="num mono">{fmtMoney(row.amount)}</td>
              <td className="num mono">{row.discountFactor.toFixed(6)}</td>
              <td className="num mono">{fmtMoney(row.presentValue)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      Fixed and overnight legs, signed for the ticket side. Payer fixed amounts are
      negative.
    </p>
  </div>
);

const BucketTable: React.FC<{ rows: Ir01Bucket[] }> = ({ rows }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Bucketed IR01 · per 1bp</h3>
      <span className="muted">key-rate continuous zero · OIS</span>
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
          {rows.map((row) => (
            <tr key={row.tenor}>
              <td className="mono">{row.tenor}</td>
              <td className="num mono emerald">{fmtMoney(row.ir01)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  </div>
);

export const OisWorkbench: React.FC<OisWorkbenchProps> = ({
  sharedUsdCurve,
  sharedEurCurve,
}) => {
  const [presets, setPresets] = useState<OisPreset[]>([]);
  const [form, setForm] = useState<OisForm>(defaultForm);
  const [result, setResult] = useState<OisResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  const sessionCurveFor = (
    currency: OisCurrency
  ): OisBootstrapRequest | null => {
    if (currency === 'USD') {
      return sharedUsdCurve && isUsdSofrCurve(sharedUsdCurve)
        ? sharedUsdCurve
        : null;
    }
    return sharedEurCurve && isEurEstrCurve(sharedEurCurve)
      ? sharedEurCurve
      : null;
  };

  const parseFixedRate = (text: string): number | null => {
    if (text.trim() === '') return null;
    const parsed = Number(text);
    if (!Number.isFinite(parsed)) return null;
    const decimal = parsed / 100;
    if (decimal <= -0.05 || decimal >= 0.3) return null;
    return decimal;
  };

  const buildPayload = (
    ticket: OisForm,
    usdCurve: OisBootstrapRequest | null,
    eurCurve: OisBootstrapRequest | null
  ): OisRequest | null => {
    const curve =
      ticket.currency === 'USD'
        ? usdCurve && isUsdSofrCurve(usdCurve)
          ? usdCurve
          : null
        : eurCurve && isEurEstrCurve(eurCurve)
          ? eurCurve
          : null;
    if (!curve) return null;
    if (!Number.isFinite(ticket.notional) || ticket.notional <= 0) return null;
    if (!TENORS.includes(ticket.tenor as (typeof TENORS)[number])) return null;

    const solvePar = ticket.fixedMode === 'SOLVE_PAR';
    const fixedRate = solvePar ? null : parseFixedRate(ticket.fixedRatePctText);
    if (!solvePar && fixedRate == null) return null;

    return {
      evaluationDate: curve.evaluationDate,
      curve,
      currency: ticket.currency,
      side: ticket.side,
      notional: ticket.notional,
      tenor: ticket.tenor,
      fixedRate,
      solvePar,
    };
  };

  const runAnalysis = async (payload: OisRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeOis(payload);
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
    api
      .getOisPresets()
      .then((items) => setPresets(items))
      .catch(() => setPresets([]));
  }, []);

  useEffect(() => {
    if (initialRunStarted.current) return;
    const payload = buildPayload(form, sharedUsdCurve, sharedEurCurve);
    if (!payload) return;
    initialRunStarted.current = true;
    void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sharedUsdCurve, sharedEurCurve]);

  const applyPreset = (preset: OisPreset) => {
    const request = preset.request;
    const currency: OisCurrency =
      request.currency === 'EUR' || preset.currency === 'EUR' ? 'EUR' : 'USD';
    const side: OisSide =
      request.side === 'RECEIVE_FIXED' ? 'RECEIVE_FIXED' : 'PAY_FIXED';
    const tenor =
      request.tenor != null &&
      TENORS.includes(request.tenor as (typeof TENORS)[number])
        ? request.tenor
        : form.tenor;
    const notional =
      request.notional != null &&
      Number.isFinite(request.notional) &&
      request.notional > 0
        ? request.notional
        : DEFAULT_NOTIONAL;
    const explicit =
      request.solvePar === false &&
      request.fixedRate != null &&
      Number.isFinite(request.fixedRate);

    setForm({
      currency,
      side,
      tenor,
      notional,
      fixedMode: explicit ? 'EXPLICIT' : 'SOLVE_PAR',
      fixedRatePctText: explicit
        ? (request.fixedRate! * 100).toFixed(4)
        : form.fixedRatePctText || '3.0000',
    });
    setResult(null);
    setError(null);
  };

  const selectCurrency = (currency: OisCurrency) => {
    setForm((prev) => ({ ...prev, currency }));
    setResult(null);
    setError(null);
  };

  const selectSide = (side: OisSide) => {
    setForm((prev) => ({ ...prev, side }));
    setResult(null);
    setError(null);
  };

  const selectTenor = (tenor: string) => {
    setForm((prev) => ({ ...prev, tenor }));
    setResult(null);
    setError(null);
  };

  const selectFixedMode = (fixedMode: FixedMode) => {
    setForm((prev) => ({ ...prev, fixedMode }));
    setResult(null);
    setError(null);
  };

  const activeCurve = sessionCurveFor(form.currency);
  const usdMissing = form.currency === 'USD' && !sharedUsdCurve;
  const eurMissing = form.currency === 'EUR' && !sharedEurCurve;
  const usdMismatch =
    form.currency === 'USD' &&
    sharedUsdCurve != null &&
    !isUsdSofrCurve(sharedUsdCurve);
  const eurMismatch =
    form.currency === 'EUR' &&
    sharedEurCurve != null &&
    !isEurEstrCurve(sharedEurCurve);
  const sessionMissing = activeCurve == null;
  const sessionMismatch = usdMismatch || eurMismatch;
  const notionalOk = Number.isFinite(form.notional) && form.notional > 0;
  const tenorOk = TENORS.includes(form.tenor as (typeof TENORS)[number]);
  const fixedRateOk =
    form.fixedMode === 'SOLVE_PAR' ||
    parseFixedRate(form.fixedRatePctText) != null;

  const canPrice =
    !sessionMissing &&
    !sessionMismatch &&
    notionalOk &&
    tenorOk &&
    fixedRateOk;

  const missingInputs = [
    !notionalOk ? 'a positive notional' : null,
    !tenorOk ? 'a supported tenor' : null,
    !fixedRateOk ? 'a fixed rate between -5% and 30%' : null,
  ].filter((item): item is string => item != null);

  const curveSummary = result?.curve ?? null;
  const displayCurrency =
    curveSummary?.currency ?? activeCurve?.currency ?? form.currency;
  const displayIndex =
    curveSummary?.overnightIndex ??
    activeCurve?.overnightIndex ??
    (form.currency === 'USD' ? 'SOFR' : 'ESTR');
  const displayInterp =
    curveSummary?.interpolation ??
    activeCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const displayAsOf =
    curveSummary?.evaluationDate ?? activeCurve?.evaluationDate ?? '—';
  const displayCurveEnd = curveSummary?.curveEnd ?? '—';
  const displaySource = curveSummary
    ? curveSourceLabel(curveSummary.curveReused)
    : 'Not yet priced';

  return (
    <div className="workbench-grid">
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>Overnight Indexed Swap</h2>
          <span className="pill">OIS · session curve</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">
              {form.currency === 'USD' ? 'USD SOFR' : 'EUR ESTR'}
            </span>
          </div>
          {activeCurve ? (
            <p className="source-note">
              <span className="mono">
                {activeCurve.currency} {activeCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{activeCurve.evaluationDate}</span> ·
              attached from the last successful bootstrap in{' '}
              <strong>Yield Curves</strong>. Only the selected currency&apos;s session
              is required.
            </p>
          ) : (
            <p className="source-note warn">
              No matching session curve. Open <strong>Yield Curves</strong> and
              bootstrap the{' '}
              <span className="mono">
                {form.currency === 'USD' ? 'USD SOFR' : 'EUR ESTR'}
              </span>{' '}
              preset. This tab never falls back to a flat discount curve.
            </p>
          )}
          {usdMismatch && sharedUsdCurve && (
            <p className="source-note warn">
              The USD slot holds{' '}
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>
              . USD OIS is locked to <span className="mono">USD SOFR</span>; pricing is
              disabled.
            </p>
          )}
          {eurMismatch && sharedEurCurve && (
            <p className="source-note warn">
              The EUR slot holds{' '}
              <span className="mono">
                {sharedEurCurve.currency} {sharedEurCurve.overnightIndex}
              </span>
              . EUR OIS is locked to <span className="mono">EUR ESTR</span>; pricing is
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
                  title={`${preset.description} · loads currency, tenor, side, notional and fixed-rate mode; does not copy curve pillars — attach the matching session on Yield Curves`}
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
          <div className="field-grid-2">
            <label>
              <span>Evaluation (session as-of)</span>
              <input
                type="date"
                value={activeCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Notional</span>
              <input
                type="number"
                step="any"
                min={0}
                value={form.notional}
                onChange={(e) => {
                  const value = Number(e.target.value);
                  setForm((prev) => ({
                    ...prev,
                    notional: Number.isFinite(value) ? value : prev.notional,
                  }));
                  setResult(null);
                }}
              />
            </label>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Currency (required)</span>
              <span className="pill">Session-bound</span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.currency === 'USD' ? 'active' : ''}
                onClick={() => selectCurrency('USD')}
              >
                USD · SOFR
              </button>
              <button
                type="button"
                className={form.currency === 'EUR' ? 'active' : ''}
                onClick={() => selectCurrency('EUR')}
              >
                EUR · ESTR
              </button>
            </div>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Tenor (required)</span>
              <span className="pill">Start T+n · MF</span>
            </div>
            <div className="segmented cols-3">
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
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">Fixed versus overnight</span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.side === 'PAY_FIXED' ? 'active' : ''}
                onClick={() => selectSide('PAY_FIXED')}
              >
                Pay fixed
              </button>
              <button
                type="button"
                className={form.side === 'RECEIVE_FIXED' ? 'active' : ''}
                onClick={() => selectSide('RECEIVE_FIXED')}
              >
                Receive fixed
              </button>
            </div>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Fixed rate</span>
              <span className="pill">Solve par or explicit</span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.fixedMode === 'SOLVE_PAR' ? 'active' : ''}
                onClick={() => selectFixedMode('SOLVE_PAR')}
              >
                Solve par
              </button>
              <button
                type="button"
                className={form.fixedMode === 'EXPLICIT' ? 'active' : ''}
                onClick={() => selectFixedMode('EXPLICIT')}
              >
                Explicit
              </button>
            </div>
            {form.fixedMode === 'EXPLICIT' && (
              <label style={{ marginTop: 10, display: 'block' }}>
                <span>Fixed rate (%)</span>
                <input
                  type="text"
                  inputMode="decimal"
                  value={form.fixedRatePctText}
                  onChange={(e) => {
                    setForm((prev) => ({
                      ...prev,
                      fixedRatePctText: e.target.value,
                    }));
                    setResult(null);
                  }}
                />
              </label>
            )}
            <p className="source-note">
              Solve par sets the coupon to the fair OIS rate so NPV is near zero. The
              demo USD preset uses an explicit 3.00% coupon so NPV and IR01 are visible.
            </p>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze OIS'}
          </button>
        </form>

        {(usdMissing || eurMissing) && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the{' '}
            {form.currency === 'USD' ? 'USD SOFR' : 'EUR ESTR'} session is bootstrapped
            in Yield Curves. There is no silent flat-discount fallback.
          </p>
        )}

        {sessionMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a mismatched session curve. The service
            would reject this ticket with HTTP 400.
          </p>
        )}

        {!sessionMissing && !sessionMismatch && missingInputs.length > 0 && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the ticket is complete:{' '}
            {missingInputs.join(', ')}.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      <section className="results-column">
        {activeCurve && (
          <div className="provenance-bar">
            <div className="prov-item">
              <span className="prov-label">Session OIS</span>
              <span className="prov-value mono">
                {displayCurrency} · {displayIndex}
              </span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Interpolation</span>
              <span className="prov-value">{interpLabel(displayInterp)}</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">As of</span>
              <span className="prov-value mono">{displayAsOf}</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Curve end</span>
              <span className="prov-value mono">{displayCurveEnd}</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Curve source</span>
              <span className="prov-value">{displaySource}</span>
            </div>
          </div>
        )}

        {sessionMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session curve required</div>
            <h3>No matching OIS session in this workspace</h3>
            <p>
              Open <strong>Yield Curves</strong> and bootstrap the{' '}
              <span className="mono">
                {form.currency === 'USD' ? 'USD SOFR' : 'EUR ESTR'}
              </span>{' '}
              preset. Only that currency&apos;s session is required for this ticket.
            </p>
            <p className="muted">
              There is no flat-discount fallback, and this tab never builds its own
              curve.
            </p>
          </div>
        )}

        {!sessionMissing && sessionMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session mismatch</div>
            <h3>The attached session does not match the ticket currency</h3>
            <p className="muted">
              Switch to the matching preset in Yield Curves, bootstrap it, then return
              here. Pricing is disabled until then.
            </p>
          </div>
        )}

        {!sessionMissing &&
          !sessionMismatch &&
          missingInputs.length === 0 &&
          !result && (
            <div className="panel empty-state">
              <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
              <h3>
                {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}
              </h3>
              <p className="muted">
                {loading
                  ? 'The session curve and the ticket are valid; the request is in flight.'
                  : 'One POST sends the matching session curve and the overnight-indexed swap terms.'}
              </p>
            </div>
          )}

        {result && (
          <>
            <div className="bond-metrics-primary">
              <div className="metric-tile">
                <div className="metric-label">NPV</div>
                <div
                  className={`metric-value mono ${
                    result.npv >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtMoney(result.npv)}
                </div>
                <div className="metric-note">
                  {result.sideLabel} · {result.currency}
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair / Par Rate</div>
                <div className="metric-value mono">{fmtRatePct(result.fairRate)}</div>
                <div className="metric-note">overnight-indexed swap fair rate</div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fixed Rate</div>
                <div className="metric-value mono">{fmtRatePct(result.fixedRate)}</div>
                <div className="metric-note">applied coupon on the ticket</div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fixed / Overnight NPV</div>
                <div className="metric-value mono">
                  {fmtMoney(result.fixedLegNpv)} / {fmtMoney(result.floatingLegNpv)}
                </div>
                <div className="metric-note">signed leg present values</div>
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
                    +1bp continuous zero spread · fixed rate frozen
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v">{result.engine}</span>
                  <span className="metric-note">
                    MakeOIS · DiscountingSwapEngine
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Side</span>
                  <span className="metric-v">{result.sideLabel}</span>
                  <span className="metric-note">{result.tenor} tenor</span>
                </div>
                <div className="risk-cell quiet">
                  <span className="metric-k">Elapsed</span>
                  <span className="metric-v mono">
                    {result.elapsedMs.toFixed(1)} ms
                  </span>
                  <span className="metric-note">one POST</span>
                </div>
              </div>

              <div className="analytics-strip">
                <div className="analytics-cell">
                  <span className="metric-k">Start</span>
                  <span className="metric-v mono">{result.startDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Maturity</span>
                  <span className="metric-v mono">{result.maturityDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Fixed freq</span>
                  <span className="metric-v mono">{result.fixedFrequency}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Overnight freq</span>
                  <span className="metric-v mono">{result.floatingFrequency}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Fixed DC</span>
                  <span className="metric-v">{result.fixedDayCounter}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Calendar</span>
                  <span className="metric-v mono">{result.calendar}</span>
                </div>
              </div>

              <p className="form-note note-line">
                {result.sideLabel} {result.currency} {result.overnightIndex} OIS ·
                notional <span className="mono">{fmtMoney(result.notional)}</span> ·
                coupon <span className="mono">{fmtRatePct(result.fixedRate)}</span> ·
                fair <span className="mono">{fmtRatePct(result.fairRate)}</span>.
              </p>
            </div>

            {result.bucketedIr01 != null && result.bucketedIr01.length > 0 && (
              <BucketTable rows={result.bucketedIr01} />
            )}

            <CashFlowTable rows={result.cashFlows} />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">{result.disclaimer}</p>
              <p className="form-note source-footnote">
                Discounting and overnight forecasting use the same session OIS curve.
                This ticket is an overnight-indexed swap, not a single-curve Ibor IRS
                and not a cash-settled FX product.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
