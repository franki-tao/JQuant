import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  DiscountMode,
  FixedRateBondRequest,
  FixedRateBondResponse,
  OisBootstrapRequest,
  PresetItem,
} from '../types/api';
import { SvgLineChart } from './SvgLineChart';

const DEFAULT_REQUEST: FixedRateBondRequest = {
  evaluationDate: '2025-01-15',
  issueDate: '2025-01-15',
  maturityDate: '2030-01-15',
  faceAmount: 1_000_000,
  couponRate: 0.0425,
  discountRate: 0.045,
  settlementDays: 1,
  redemption: 100.0,
  frequency: 'SEMIANNUAL',
  dayCounter: 'ACT_ACT_ISMA',
  calendar: 'US_GOV',
  compounding: 'COMPOUNDED',
  businessDayConvention: 'MODIFIED_FOLLOWING',
};

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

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

const fmtBps = (n: number, digits = 2) => `${n.toFixed(digits)} bp`;

interface BondWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. This is the session's market curve; the bond tab never
   * bootstraps or re-enters quotes itself.
   */
  sharedCurve: OisBootstrapRequest | null;
}

export const BondWorkbench: React.FC<BondWorkbenchProps> = ({ sharedCurve }) => {
  const [presets, setPresets] = useState<PresetItem<FixedRateBondRequest>[]>([]);
  const [mode, setMode] = useState<DiscountMode>('OIS_CURVE');
  const [form, setForm] = useState<FixedRateBondRequest>(DEFAULT_REQUEST);
  const [marketPriceText, setMarketPriceText] = useState('');
  const [result, setResult] = useState<FixedRateBondResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single request sent to the analyze endpoint. Returns null when
   * OIS mode has no session curve, so we never issue a request that would
   * 400 for a missing discount curve or an evaluation-date mismatch.
   */
  const buildPayload = (
    ticket: FixedRateBondRequest,
    discountMode: DiscountMode,
    curve: OisBootstrapRequest | null,
    marketPrice: string
  ): FixedRateBondRequest | null => {
    if (discountMode === 'OIS_CURVE' && !curve) return null;
    const parsedMarket = Number(marketPrice);
    const marketCleanPrice =
      marketPrice.trim() !== '' && Number.isFinite(parsedMarket) && parsedMarket > 0
        ? parsedMarket
        : undefined;
    return {
      ...ticket,
      // The service rejects a curve whose as-of date differs from the bond
      // evaluation date, and treats the curve as-of date as the pricing date.
      evaluationDate: discountMode === 'OIS_CURVE' && curve
        ? curve.evaluationDate
        : ticket.evaluationDate,
      discountMode,
      discountCurve: discountMode === 'OIS_CURVE' && curve ? curve : undefined,
      marketCleanPrice,
    };
  };

  const runAnalysis = async (payload: FixedRateBondRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeFixedRateBond(payload);
      setResult(res);
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : 'Calculation failed');
    } finally {
      setLoading(false);
    }
  };

  const analyzeCurrent = () => {
    const payload = buildPayload(form, mode, sharedCurve, marketPriceText);
    if (!payload) return;
    void runAnalysis(payload);
  };

  useEffect(() => {
    api.getBondPresets().then(setPresets).catch(() => {});
    // Auto-analyze once on mount only, and only when the request is valid.
    // A later session-curve change never auto-reprices: the user must click
    // Price & Analyze.
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(DEFAULT_REQUEST, 'OIS_CURVE', sharedCurve, '');
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const updateField = <K extends keyof FixedRateBondRequest>(
    key: K,
    value: FixedRateBondRequest[K]
  ) => {
    setForm((prev) => ({ ...prev, [key]: value }));
  };

  // The discount source changes the meaning of every price and spread, so a
  // mode switch clears the old result instead of relabelling it.
  const selectMode = (next: DiscountMode) => {
    if (next === mode) return;
    setMode(next);
    setResult(null);
    setError(null);
  };

  // Applying a preset changes bond terms only. It keeps the chosen discount
  // mode and the session curve, and does not fire an extra request.
  const applyPreset = (request: FixedRateBondRequest) => {
    setForm({ ...request });
    setMarketPriceText('');
    setError(null);
  };

  const curveMissing = mode === 'OIS_CURVE' && !sharedCurve;
  const oisModeResult = result?.discountMode === 'OIS_CURVE';
  const summary = result && result.discountMode === 'OIS_CURVE' ? result.discountCurve : null;

  const curveCurrency = sharedCurve?.currency ?? summary?.currency ?? '—';
  const curveIndex = sharedCurve?.overnightIndex ?? summary?.overnightIndex ?? '—';
  const curveInterpolation =
    sharedCurve?.interpolation ?? summary?.interpolation ?? '—';
  const curveAsOf = sharedCurve?.evaluationDate ?? summary?.evaluationDate ?? '—';
  const curveEnd = summary?.curveEnd ?? '—';
  const curveSettlementDays = sharedCurve?.settlementDays ?? summary?.settlementDays;
  const curveDayCounter = summary?.curveDayCounter ?? 'ACT/365F';

  return (
    <div className="workbench-grid bond-grid">
      {/* Left: bond ticket + discount source */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>Fixed-Rate Bond</h2>
          <span className="pill">DiscountingBondEngine</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Discount source</span>
            <span className={`pill ${mode === 'OIS_CURVE' ? '' : 'subtle'}`}>
              {mode === 'OIS_CURVE' ? 'Primary · OIS' : 'Secondary · flat'}
            </span>
          </div>
          <div className="segmented cols-2">
            <button
              type="button"
              className={mode === 'OIS_CURVE' ? 'active' : ''}
              onClick={() => selectMode('OIS_CURVE')}
            >
              OIS curve
            </button>
            <button
              type="button"
              className={mode === 'FLAT' ? 'active' : ''}
              onClick={() => selectMode('FLAT')}
            >
              Flat yield
            </button>
          </div>
          {mode === 'OIS_CURVE' ? (
            sharedCurve ? (
              <p className="source-note">
                <span className="mono">
                  {sharedCurve.currency} {sharedCurve.overnightIndex}
                </span>{' '}
                · as of <span className="mono">{sharedCurve.evaluationDate}</span> · attached
                from Yield Curves
              </p>
            ) : (
              <p className="source-note warn">
                No bootstrapped curve in this session. Open <strong>Yield Curves</strong> and
                bootstrap one (the <span className="mono">USD SOFR</span> preset works as-is).
              </p>
            )
          ) : (
            <p className="source-note">
              Standalone flat discount rate. Switch back to OIS curve for curve discounting.
            </p>
          )}
        </div>

        {presets.length > 0 && (
          <div className="preset-row">
            {presets.map((p) => (
              <button
                key={p.id}
                type="button"
                className="preset-chip"
                title={`${p.description} · applies bond terms only`}
                onClick={() => applyPreset(p.request)}
              >
                {p.name}
              </button>
            ))}
          </div>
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
              <span>Evaluation Date {mode === 'OIS_CURVE' ? '(curve as-of)' : ''}</span>
              <input
                type="date"
                value={
                  mode === 'OIS_CURVE'
                    ? sharedCurve?.evaluationDate ?? form.evaluationDate
                    : form.evaluationDate
                }
                disabled={mode === 'OIS_CURVE'}
                onChange={(e) => updateField('evaluationDate', e.target.value)}
              />
            </label>
            <label>
              <span>Settlement Days (T+n)</span>
              <input
                type="number"
                min={0}
                max={10}
                value={form.settlementDays}
                onChange={(e) => updateField('settlementDays', Number(e.target.value))}
              />
            </label>
            <label>
              <span>Issue Date</span>
              <input
                type="date"
                value={form.issueDate}
                onChange={(e) => updateField('issueDate', e.target.value)}
              />
            </label>
            <label>
              <span>Maturity Date</span>
              <input
                type="date"
                value={form.maturityDate}
                onChange={(e) => updateField('maturityDate', e.target.value)}
              />
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Face Amount</span>
              <input
                type="number"
                step="10000"
                value={form.faceAmount}
                onChange={(e) => updateField('faceAmount', Number(e.target.value))}
              />
            </label>
            <label>
              <span>Redemption (per 100)</span>
              <input
                type="number"
                step="0.5"
                value={form.redemption}
                onChange={(e) => updateField('redemption', Number(e.target.value))}
              />
            </label>
          </div>

          <div className="slider-group">
            <div className="slider-header">
              <span>Coupon Rate</span>
              <span className="mono accent">{(form.couponRate * 100).toFixed(2)}%</span>
            </div>
            <input
              type="range"
              min={0}
              max={0.12}
              step={0.0005}
              value={form.couponRate}
              onChange={(e) => updateField('couponRate', Number(e.target.value))}
            />
          </div>

          {mode === 'FLAT' && (
            <div className="slider-group">
              <div className="slider-header">
                <span>Flat Discount Rate</span>
                <span className="mono emerald">{(form.discountRate * 100).toFixed(2)}%</span>
              </div>
              <input
                type="range"
                min={0.001}
                max={0.12}
                step={0.0005}
                value={form.discountRate}
                onChange={(e) => updateField('discountRate', Number(e.target.value))}
              />
            </div>
          )}

          <label>
            <span>Market Clean Price (optional)</span>
            <input
              type="number"
              step="0.01"
              min={0}
              placeholder="e.g. 101.25 — reports a market Z-spread"
              value={marketPriceText}
              onChange={(e) => setMarketPriceText(e.target.value)}
            />
          </label>

          <div className="field-grid-2">
            <label>
              <span>Frequency</span>
              <select
                value={form.frequency}
                onChange={(e) => updateField('frequency', e.target.value)}
              >
                <option value="ANNUAL">Annual</option>
                <option value="SEMIANNUAL">Semiannual</option>
                <option value="QUARTERLY">Quarterly</option>
                <option value="MONTHLY">Monthly</option>
              </select>
            </label>
            <label>
              <span>Day Counter</span>
              <select
                value={form.dayCounter}
                onChange={(e) => updateField('dayCounter', e.target.value)}
              >
                <option value="ACT_ACT_ISMA">Act/Act (ISMA)</option>
                <option value="ACT_ACT_ISDA">Act/Act (ISDA)</option>
                <option value="ACT_365F">Act/365 Fixed</option>
                <option value="ACT_360">Act/360</option>
                <option value="THIRTY_360_USA">30/360 (USA)</option>
              </select>
            </label>
            <label>
              <span>Calendar</span>
              <select
                value={form.calendar}
                onChange={(e) => updateField('calendar', e.target.value)}
              >
                <option value="US_GOV">US Government Bond</option>
                <option value="US_SETTLEMENT">US Settlement</option>
                <option value="TARGET">TARGET (EUR)</option>
                <option value="UK">United Kingdom</option>
                <option value="NULL">Null Calendar</option>
              </select>
            </label>
            <label>
              <span>Compounding</span>
              <select
                value={form.compounding}
                onChange={(e) => updateField('compounding', e.target.value)}
              >
                <option value="COMPOUNDED">Compounded</option>
                <option value="CONTINUOUS">Continuous</option>
                <option value="SIMPLE">Simple</option>
              </select>
            </label>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || curveMissing}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze Bond'}
          </button>
        </form>

        {curveMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a curve is bootstrapped in the Yield Curves
            tab. This tab never silently falls back to a flat rate while OIS curve is selected.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, metrics, risk, cash flows */}
      <section className="results-column">
        {mode === 'OIS_CURVE' && sharedCurve && (
          <div className="provenance-bar">
            <div className="prov-item">
              <span className="prov-label">Currency</span>
              <span className="prov-value mono">{curveCurrency}</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Overnight index</span>
              <span className="prov-value mono">{curveIndex}</span>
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
              <span className="prov-label">Settlement</span>
              <span className="prov-value mono">
                {curveSettlementDays != null ? `T+${curveSettlementDays}` : '—'}
              </span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Day count</span>
              <span className="prov-value">{curveDayCounter}</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Source</span>
              <span className="prov-value">
                {summary
                  ? summary.curveReused
                    ? 'Cached snapshot'
                    : 'Fresh bootstrap'
                  : 'Not yet priced'}
              </span>
            </div>
          </div>
        )}

        {mode === 'FLAT' && (
          <div className="provenance-bar">
            <div className="prov-item">
              <span className="prov-label">Discount source</span>
              <span className="prov-value">Flat yield</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Discount rate</span>
              <span className="prov-value mono">{(form.discountRate * 100).toFixed(4)}%</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">As of</span>
              <span className="prov-value mono">{form.evaluationDate}</span>
            </div>
            <div className="prov-item">
              <span className="prov-label">Compounding</span>
              <span className="prov-value">{form.compounding}</span>
            </div>
          </div>
        )}

        {curveMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">OIS curve required</div>
            <h3>No bootstrapped curve in this session</h3>
            <p>
              Open the <strong>Yield Curves</strong> tab and bootstrap a curve. The{' '}
              <span className="mono">USD SOFR</span> preset loads and prices out of the box.
              The last successful bootstrap is attached here automatically as the discount
              curve.
            </p>
            <p className="muted">
              Quotes are never re-entered or re-bootstrapped on this tab. Choose{' '}
              <strong>Flat yield</strong> above if you explicitly want a standalone flat-rate
              price instead.
            </p>
          </div>
        )}

        {result && (
          <>
            <div className="bond-metrics-primary">
              <div className="metric-tile">
                <div className="metric-label">Clean Price</div>
                <div className="metric-value mono">{fmtNum(result.cleanPrice, 4)}</div>
                <div className="metric-note">
                  per 100 · {oisModeResult ? 'OIS-discounted' : 'flat-discounted'}
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Dirty Price</div>
                <div className="metric-value mono">{fmtNum(result.dirtyPrice, 4)}</div>
                <div className="metric-note">
                  accrued <span className="mono">{fmtNum(result.accruedAmount, 4)}</span>
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Yield to Maturity</div>
                <div className="metric-value mono emerald">
                  {(result.yieldToMaturity * 100).toFixed(4)}%
                </div>
                <div className="metric-note">
                  {result.settlementDate} settle · {result.elapsedMs.toFixed(1)} ms
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Risk vs {oisModeResult ? 'OIS curve' : 'flat curve'}</h3>
                <span className="muted">
                  {oisModeResult ? 'parallel OIS quote risk' : 'parallel flat-rate risk'}
                </span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.ir01)}
                  </span>
                  <span className="metric-note">
                    +1bp continuous zero spread · settlement value
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">DV01 · central ±1bp</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.quoteBump.centralPvChange)}
                  </span>
                  <span className="metric-note">{result.dv01Method}</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Par Z-spread</span>
                  <span className="metric-v mono">
                    {fmtBps(result.parZSpreadBps)}
                  </span>
                  <span className="metric-note">spread that reprices at clean 100</span>
                </div>
                {result.marketZSpreadBps != null && (
                  <div className="risk-cell">
                    <span className="metric-k">Market Z-spread</span>
                    <span className="metric-v mono">
                      {fmtBps(result.marketZSpreadBps)}
                    </span>
                    <span className="metric-note">
                      at clean{' '}
                      <span className="mono">
                        {fmtNum(result.marketCleanPrice ?? 0, 4)}
                      </span>
                    </span>
                  </div>
                )}
                <div className="risk-cell quiet">
                  <span className="metric-k">Model Z-spread</span>
                  <span className="metric-v mono muted">
                    {fmtBps(result.zSpreadBps, 3)}
                  </span>
                  <span className="metric-note">
                    ≈ 0 by construction · not a rich/cheap signal
                  </span>
                </div>
              </div>
              {oisModeResult && (
                <p className="form-note note-line">
                  A bond discounted on OIS can trade away from par, so the par Z-spread is the
                  spread that reprices it at clean 100 on that curve.
                </p>
              )}
            </div>

            {oisModeResult && result.bucketedIr01 != null && result.bucketedIr01.length > 0 && (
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
                <span className="muted">Yield conventions follow the ticket</span>
              </div>
              <div className="analytics-strip">
                <div className="analytics-cell">
                  <span className="metric-k">Modified Duration</span>
                  <span className="metric-v mono">
                    {fmtNum(result.modifiedDuration, 4)} y
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Macaulay Duration</span>
                  <span className="metric-v mono">
                    {fmtNum(result.macaulayDuration, 4)} y
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Convexity</span>
                  <span className="metric-v mono">{fmtNum(result.convexity, 2)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Accrued Amount</span>
                  <span className="metric-v mono">{fmtMoney(result.accruedAmount)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Settlement Value</span>
                  <span className="metric-v mono">{fmtMoney(result.settlementValue)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">BPV (yield)</span>
                  <span className="metric-v mono">{fmtMoney(result.basisPointValue)}</span>
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Cash-Flow Schedule ({result.cashFlows.length} flows)</h3>
                <span className="muted">Excluding flows on or before settlement</span>
              </div>
              <div className="table-wrap">
                <table className="data-table">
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
                    {result.cashFlows.map((cf) => (
                      <tr key={`${cf.index}-${cf.type}`}>
                        <td className="mono muted">{cf.index}</td>
                        <td className="mono">{cf.paymentDate}</td>
                        <td>
                          <span
                            className={`badge ${
                              cf.type === 'REDEMPTION' ? 'badge-amber' : 'badge-cyan'
                            }`}
                          >
                            {cf.type}
                          </span>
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

            <SvgLineChart
              title="Price–Yield Repricing (secondary)"
              subtitle="Clean and dirty price per 100 across ±200 bp of flat yield"
              height={180}
              xValues={result.priceYieldCurve.map((p) => p.yieldPct)}
              xFormatter={(v) => `${v.toFixed(2)}%`}
              yFormatter={(v) => v.toFixed(2)}
              referenceX={result.yieldToMaturity * 100}
              referenceLabel={`YTM ${(result.yieldToMaturity * 100).toFixed(2)}%`}
              series={[
                {
                  label: 'Clean Price',
                  color: '#38bdf8',
                  values: result.priceYieldCurve.map((p) => p.cleanPrice),
                },
                {
                  label: 'Dirty Price',
                  color: '#34d399',
                  dashed: true,
                  values: result.priceYieldCurve.map((p) => p.dirtyPrice),
                },
              ]}
            />
          </>
        )}
      </section>
    </div>
  );
};
