import React, { useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  CallabilitySpec,
  CallableAnalyzeRequest,
  CallableAnalyzeResponse,
  ConvertibleAnalyzeRequest,
  ConvertibleAnalyzeResponse,
  HybridBondPreset,
  HybridBondPresets,
} from '../types/api';
import { SvgLineChart } from './SvgLineChart';

type LabMode = 'convertible' | 'callable';

const DEFAULT_CONVERTIBLE: ConvertibleAnalyzeRequest = {
  evaluationDate: '2026-12-01',
  issueDate: '2026-12-03',
  maturityDate: '2036-12-03',
  spot: 50,
  conversionRatio: 2,
  couponRate: 0.05,
  riskFreeRate: 0.05,
  dividendYield: 0.02,
  volatility: 0.15,
  creditSpread: 0.005,
  settlementDays: 3,
  redemption: 100,
  frequency: 'ANNUAL',
  dayCounter: 'ACT_360',
  calendar: 'TARGET',
  exerciseStyle: 'AMERICAN',
  treeType: 'COX_ROSS_RUBINSTEIN',
  timeSteps: 121,
  spotPoints: 25,
  spotMin: 10,
  spotMax: 120,
};

const DEFAULT_CALLABLE: CallableAnalyzeRequest = {
  evaluationDate: '2004-06-03',
  issueDate: '2004-02-24',
  maturityDate: '2014-02-24',
  couponRate: 0.05,
  discountRate: 0.032,
  hullWhiteMeanReversion: 0.1,
  hullWhiteVolatility: 0.01,
  settlementDays: 3,
  faceAmount: 100,
  redemption: 100,
  frequency: 'SEMIANNUAL',
  dayCounter: 'THIRTY_360_BOND',
  curveDayCounter: 'ACT_365F',
  calendar: 'TARGET',
  businessDayConvention: 'MODIFIED_FOLLOWING',
  compounding: 'COMPOUNDED',
  oasFrequency: 'SEMIANNUAL',
  marketCleanPrice: 110.60975477,
  durationBump: 0.001,
  timeSteps: 120,
  yieldPoints: 17,
  yieldMin: 0.005,
  yieldMax: 0.08,
  callSchedule: [
    { date: '2006-02-24', type: 'CALL', price: 110, priceType: 'CLEAN' },
    { date: '2008-02-25', type: 'CALL', price: 110, priceType: 'CLEAN' },
    { date: '2010-02-24', type: 'CALL', price: 110, priceType: 'CLEAN' },
    { date: '2012-02-24', type: 'CALL', price: 110, priceType: 'CLEAN' },
  ],
};

const fmtPx = (v: number, digits = 3) => v.toFixed(digits);
const fmtPct = (rate: number, digits = 2) => `${(rate * 100).toFixed(digits)}%`;
const fmtBps = (bps: number) => `${bps.toFixed(1)} bp`;

const SLIDER_DEBOUNCE_MS = 280;

export const ConvertibleCallableLab: React.FC = () => {
  const [mode, setMode] = useState<LabMode>('convertible');
  const [presets, setPresets] = useState<HybridBondPresets>({ convertibles: [], callables: [] });
  const [convPresetId, setConvPresetId] = useState('official-10y-american');
  const [callPresetId, setCallPresetId] = useState('official-cached-call-110');
  const [convForm, setConvForm] = useState<ConvertibleAnalyzeRequest>(DEFAULT_CONVERTIBLE);
  const [callForm, setCallForm] = useState<CallableAnalyzeRequest>(DEFAULT_CALLABLE);
  const [convResult, setConvResult] = useState<ConvertibleAnalyzeResponse | null>(null);
  const [callResult, setCallResult] = useState<CallableAnalyzeResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const convSeq = useRef(0);
  const callSeq = useRef(0);
  const skipConvDebounce = useRef(true);
  const skipCallDebounce = useRef(true);

  const runConvertible = async (payload: ConvertibleAnalyzeRequest) => {
    const seq = ++convSeq.current;
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeConvertible(payload);
      if (seq !== convSeq.current) return;
      setConvResult(res);
    } catch (e) {
      if (seq !== convSeq.current) return;
      setError(e instanceof Error ? e.message : 'Convertible pricing failed');
    } finally {
      if (seq === convSeq.current) setLoading(false);
    }
  };

  const runCallable = async (payload: CallableAnalyzeRequest) => {
    const seq = ++callSeq.current;
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeCallable(payload);
      if (seq !== callSeq.current) return;
      setCallResult(res);
    } catch (e) {
      if (seq !== callSeq.current) return;
      setError(e instanceof Error ? e.message : 'Callable pricing failed');
    } finally {
      if (seq === callSeq.current) setLoading(false);
    }
  };

  useEffect(() => {
    api
      .getConvertiblePresets()
      .then((loaded) => {
        setPresets(loaded);
        const firstConv = loaded.convertibles[0];
        const firstCall = loaded.callables[0];
        if (firstConv) {
          setConvPresetId(firstConv.id);
          setConvForm(firstConv.request);
          skipConvDebounce.current = true;
          runConvertible(firstConv.request).finally(() => {
            skipConvDebounce.current = false;
          });
        } else {
          skipConvDebounce.current = true;
          runConvertible(DEFAULT_CONVERTIBLE).finally(() => {
            skipConvDebounce.current = false;
          });
        }
        if (firstCall) {
          setCallPresetId(firstCall.id);
          setCallForm(firstCall.request);
        }
      })
      .catch(() => {
        skipConvDebounce.current = true;
        runConvertible(DEFAULT_CONVERTIBLE).finally(() => {
          skipConvDebounce.current = false;
        });
      });
    // Initial load only.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (skipConvDebounce.current) return;
    const timer = window.setTimeout(() => runConvertible(convForm), SLIDER_DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
    // Live sliders only — other fields wait for Recalculate.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [convForm.volatility, convForm.creditSpread]);

  useEffect(() => {
    if (skipCallDebounce.current) return;
    const timer = window.setTimeout(() => runCallable(callForm), SLIDER_DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [callForm.hullWhiteVolatility, callForm.hullWhiteMeanReversion, callForm.marketCleanPrice]);

  const selectConvertiblePreset = (preset: HybridBondPreset<ConvertibleAnalyzeRequest>) => {
    skipConvDebounce.current = true;
    setConvPresetId(preset.id);
    setConvForm(preset.request);
    runConvertible(preset.request).finally(() => {
      skipConvDebounce.current = false;
    });
  };

  const selectCallablePreset = (preset: HybridBondPreset<CallableAnalyzeRequest>) => {
    skipCallDebounce.current = true;
    setCallPresetId(preset.id);
    setCallForm(preset.request);
    runCallable(preset.request).finally(() => {
      skipCallDebounce.current = false;
    });
  };

  const switchMode = (next: LabMode) => {
    setMode(next);
    setError(null);
    if (next === 'callable' && !callResult) {
      skipCallDebounce.current = true;
      runCallable(callForm).finally(() => {
        skipCallDebounce.current = false;
      });
    }
  };

  const updateConv = <K extends keyof ConvertibleAnalyzeRequest>(
    key: K,
    value: ConvertibleAnalyzeRequest[K]
  ) => setConvForm((prev) => ({ ...prev, [key]: value }));

  const updateCall = <K extends keyof CallableAnalyzeRequest>(
    key: K,
    value: CallableAnalyzeRequest[K]
  ) => setCallForm((prev) => ({ ...prev, [key]: value }));

  const updateCallRow = (index: number, patch: Partial<CallabilitySpec>) => {
    setCallForm((prev) => ({
      ...prev,
      callSchedule: prev.callSchedule.map((row, i) => (i === index ? { ...row, ...patch } : row)),
    }));
  };

  const callCapSeries = useMemo(() => {
    if (!callResult?.yieldProfile.length) return null;
    const cap = callResult.callPriceLevel;
    if (cap == null) return null;
    return {
      label: 'Call cap',
      color: '#fbbf24',
      dashed: true,
      values: callResult.yieldProfile.map(() => cap),
    };
  }, [callResult]);

  return (
    <div className="workbench-grid">
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>Convertible &amp; Callable Lab</h2>
          <span className="pill">{mode === 'convertible' ? 'Three-Line Chart' : 'OAS / Neg. Convexity'}</span>
        </div>

        <p className="form-note">
          Official QuantLib engines: BinomialConvertibleEngine (Tsiveriotis-Fernandes) and
          TreeCallableFixedRateBondEngine under Hull-White. Rates are decimals in the API and shown
          here as percent.
        </p>

        <div className="segmented cols-2 mode-toggle">
          <button
            type="button"
            className={mode === 'convertible' ? 'active' : ''}
            onClick={() => switchMode('convertible')}
          >
            Convertible
          </button>
          <button
            type="button"
            className={mode === 'callable' ? 'active' : ''}
            onClick={() => switchMode('callable')}
          >
            Callable
          </button>
        </div>

        {mode === 'convertible' ? (
          <>
            {presets.convertibles.length > 0 && (
              <div className="preset-row">
                {presets.convertibles.map((preset) => (
                  <button
                    key={preset.id}
                    type="button"
                    className={`preset-chip ${convPresetId === preset.id ? 'active' : ''}`}
                    title={preset.description}
                    onClick={() => selectConvertiblePreset(preset)}
                  >
                    {preset.name}
                  </button>
                ))}
              </div>
            )}

            <form
              className="param-form"
              onSubmit={(e) => {
                e.preventDefault();
                runConvertible(convForm);
              }}
            >
              <div className="segmented">
                <button
                  type="button"
                  className={convForm.exerciseStyle === 'AMERICAN' ? 'active' : ''}
                  onClick={() => updateConv('exerciseStyle', 'AMERICAN')}
                >
                  American
                </button>
                <button
                  type="button"
                  className={convForm.exerciseStyle === 'EUROPEAN' ? 'active' : ''}
                  onClick={() => updateConv('exerciseStyle', 'EUROPEAN')}
                >
                  European
                </button>
              </div>

              <div className="field-grid-2">
                <label>
                  <span>Evaluation Date</span>
                  <input
                    type="date"
                    value={convForm.evaluationDate}
                    onChange={(e) => updateConv('evaluationDate', e.target.value)}
                  />
                </label>
                <label>
                  <span>Maturity Date</span>
                  <input
                    type="date"
                    value={convForm.maturityDate}
                    onChange={(e) => updateConv('maturityDate', e.target.value)}
                  />
                </label>
                <label>
                  <span>Issue Date</span>
                  <input
                    type="date"
                    value={convForm.issueDate}
                    onChange={(e) => updateConv('issueDate', e.target.value)}
                  />
                </label>
                <label>
                  <span>Coupon</span>
                  <input
                    type="number"
                    step="0.001"
                    value={convForm.couponRate}
                    onChange={(e) => updateConv('couponRate', Number(e.target.value))}
                  />
                </label>
                <label>
                  <span>Spot (S)</span>
                  <input
                    type="number"
                    step="0.5"
                    value={convForm.spot}
                    onChange={(e) => updateConv('spot', Number(e.target.value))}
                  />
                </label>
                <label>
                  <span>Conversion Ratio</span>
                  <input
                    type="number"
                    step="0.05"
                    value={convForm.conversionRatio}
                    onChange={(e) => updateConv('conversionRatio', Number(e.target.value))}
                  />
                </label>
                <label>
                  <span>Risk-Free Rate</span>
                  <input
                    type="number"
                    step="0.001"
                    value={convForm.riskFreeRate}
                    onChange={(e) => updateConv('riskFreeRate', Number(e.target.value))}
                  />
                </label>
                <label>
                  <span>Dividend Yield</span>
                  <input
                    type="number"
                    step="0.001"
                    value={convForm.dividendYield}
                    onChange={(e) => updateConv('dividendYield', Number(e.target.value))}
                  />
                </label>
              </div>

              <div className="slider-group">
                <div className="slider-header">
                  <span>Equity Volatility (σ)</span>
                  <span className="mono accent">{fmtPct(convForm.volatility, 1)}</span>
                </div>
                <input
                  type="range"
                  min={0.01}
                  max={0.6}
                  step={0.005}
                  value={convForm.volatility}
                  onChange={(e) => updateConv('volatility', Number(e.target.value))}
                />
              </div>

              <div className="slider-group">
                <div className="slider-header">
                  <span>Credit Spread</span>
                  <span className="mono amber">{fmtPct(convForm.creditSpread, 2)}</span>
                </div>
                <input
                  type="range"
                  min={0}
                  max={0.04}
                  step={0.0005}
                  value={convForm.creditSpread}
                  onChange={(e) => updateConv('creditSpread', Number(e.target.value))}
                />
              </div>

              <button type="submit" className="primary-btn" disabled={loading}>
                {loading && mode === 'convertible' ? 'Pricing tree…' : 'Recalculate'}
              </button>
            </form>
          </>
        ) : (
          <>
            {presets.callables.length > 0 && (
              <div className="preset-row">
                {presets.callables.map((preset) => (
                  <button
                    key={preset.id}
                    type="button"
                    className={`preset-chip ${callPresetId === preset.id ? 'active' : ''}`}
                    title={preset.description}
                    onClick={() => selectCallablePreset(preset)}
                  >
                    {preset.name}
                  </button>
                ))}
              </div>
            )}

            <form
              className="param-form"
              onSubmit={(e) => {
                e.preventDefault();
                runCallable(callForm);
              }}
            >
              <div className="field-grid-2">
                <label>
                  <span>Evaluation Date</span>
                  <input
                    type="date"
                    value={callForm.evaluationDate}
                    onChange={(e) => updateCall('evaluationDate', e.target.value)}
                  />
                </label>
                <label>
                  <span>Maturity Date</span>
                  <input
                    type="date"
                    value={callForm.maturityDate}
                    onChange={(e) => updateCall('maturityDate', e.target.value)}
                  />
                </label>
                <label>
                  <span>Issue Date</span>
                  <input
                    type="date"
                    value={callForm.issueDate}
                    onChange={(e) => updateCall('issueDate', e.target.value)}
                  />
                </label>
                <label>
                  <span>Coupon</span>
                  <input
                    type="number"
                    step="0.001"
                    value={callForm.couponRate}
                    onChange={(e) => updateCall('couponRate', Number(e.target.value))}
                  />
                </label>
                <label>
                  <span>Flat Yield</span>
                  <input
                    type="number"
                    step="0.001"
                    value={callForm.discountRate}
                    onChange={(e) => updateCall('discountRate', Number(e.target.value))}
                  />
                </label>
                <label>
                  <span>Market Clean</span>
                  <input
                    type="number"
                    step="0.01"
                    value={callForm.marketCleanPrice}
                    onChange={(e) => updateCall('marketCleanPrice', Number(e.target.value))}
                  />
                </label>
              </div>

              <div className="slider-group">
                <div className="slider-header">
                  <span>Hull-White Volatility (σ)</span>
                  <span className="mono accent">{fmtPct(callForm.hullWhiteVolatility, 2)}</span>
                </div>
                <input
                  type="range"
                  min={0.001}
                  max={0.04}
                  step={0.0005}
                  value={callForm.hullWhiteVolatility}
                  onChange={(e) => updateCall('hullWhiteVolatility', Number(e.target.value))}
                />
              </div>

              <div className="slider-group">
                <div className="slider-header">
                  <span>Mean Reversion (a)</span>
                  <span className="mono emerald">{callForm.hullWhiteMeanReversion.toFixed(3)}</span>
                </div>
                <input
                  type="range"
                  min={0.001}
                  max={0.4}
                  step={0.001}
                  value={callForm.hullWhiteMeanReversion}
                  onChange={(e) => updateCall('hullWhiteMeanReversion', Number(e.target.value))}
                />
              </div>

              <div className="call-schedule">
                <div className="slider-header">
                  <span>Call / Put Schedule</span>
                  <button
                    type="button"
                    className="link-btn"
                    onClick={() =>
                      setCallForm((prev) => ({
                        ...prev,
                        callSchedule: [
                          ...prev.callSchedule,
                          {
                            date: prev.maturityDate,
                            type: 'CALL',
                            price: 100,
                            priceType: 'CLEAN',
                          },
                        ],
                      }))
                    }
                  >
                    + Add
                  </button>
                </div>
                <div className="table-wrap call-table-wrap">
                  <table className="data-table quote-table">
                    <thead>
                      <tr>
                        <th>Date</th>
                        <th>Type</th>
                        <th className="num">Clean</th>
                        <th />
                      </tr>
                    </thead>
                    <tbody>
                      {callForm.callSchedule.map((row, index) => (
                        <tr key={`${row.date}-${index}`}>
                          <td>
                            <input
                              type="date"
                              value={row.date}
                              onChange={(e) => updateCallRow(index, { date: e.target.value })}
                              aria-label={`Exercise date ${index + 1}`}
                            />
                          </td>
                          <td>
                            <select
                              value={row.type}
                              onChange={(e) => updateCallRow(index, { type: e.target.value })}
                              aria-label={`Exercise type ${index + 1}`}
                            >
                              <option value="CALL">Call</option>
                              <option value="PUT">Put</option>
                            </select>
                          </td>
                          <td className="num">
                            <input
                              type="number"
                              step="0.1"
                              value={row.price}
                              onChange={(e) => updateCallRow(index, { price: Number(e.target.value) })}
                              aria-label={`Exercise price ${index + 1}`}
                            />
                          </td>
                          <td>
                            <button
                              type="button"
                              className="link-btn"
                              onClick={() =>
                                setCallForm((prev) => ({
                                  ...prev,
                                  callSchedule: prev.callSchedule.filter((_, i) => i !== index),
                                }))
                              }
                            >
                              ✕
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>

              <button type="submit" className="primary-btn" disabled={loading}>
                {loading && mode === 'callable' ? 'Building lattice…' : 'Recalculate'}
              </button>
            </form>
          </>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      <section className="results-column">
        {mode === 'convertible' && !convResult && !error && (
          <div className="panel">
            <p className="muted">{loading ? 'Pricing convertible tree…' : 'No convertible profile yet.'}</p>
          </div>
        )}

        {mode === 'convertible' && convResult && (
          <>
            <div className="kpi-grid kpi-grid-5">
              <div className="kpi-card highlight">
                <div className="kpi-label">Convertible NPV</div>
                <div className="kpi-value mono">{fmtPx(convResult.convertibleNpv)}</div>
                <div className="kpi-sub">Settlement value · per 100 face</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Bond Floor</div>
                <div className="kpi-value mono">{fmtPx(convResult.bondFloor)}</div>
                <div className="kpi-sub">Risky vanilla · clean {fmtPx(convResult.bondFloorCleanPrice)}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Conversion Parity</div>
                <div className="kpi-value mono">{fmtPx(convResult.conversionParity)}</div>
                <div className="kpi-sub">Ratio × spot = {convResult.conversionRatio} × {fmtPx(convResult.spot, 2)}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Premium / Floor</div>
                <div className="kpi-value mono">{fmtPx(convResult.premiumOverFloor)}</div>
                <div className="kpi-sub">vs parity {fmtPx(convResult.premiumOverParity)}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Engine / Time</div>
                <div className="kpi-value kpi-value-sm">{convResult.treeType.replaceAll('_', ' ')}</div>
                <div className="kpi-sub">
                  {convResult.timeSteps} steps · {convResult.elapsedMs.toFixed(0)} ms
                </div>
              </div>
            </div>

            <SvgLineChart
              title="Convertible Three-Line Chart"
              subtitle="Theoretical convertible value, pure-debt bond floor, and conversion parity versus the underlying"
              height={320}
              xValues={convResult.profile.map((p) => p.spot)}
              xFormatter={(v) => v.toFixed(1)}
              yFormatter={(v) => v.toFixed(1)}
              xAxisLabel="Underlying Price"
              yAxisLabel="Value (per 100)"
              referenceX={convResult.spot}
              referenceLabel={`S=${fmtPx(convResult.spot, 1)}`}
              series={[
                {
                  label: 'Convertible',
                  color: '#38bdf8',
                  values: convResult.profile.map((p) => p.convertiblePrice),
                },
                {
                  label: 'Bond Floor',
                  color: '#fbbf24',
                  dashed: true,
                  values: convResult.profile.map((p) => p.bondFloor),
                },
                {
                  label: 'Parity',
                  color: '#34d399',
                  dashed: true,
                  values: convResult.profile.map((p) => p.conversionParity),
                },
              ]}
            />
          </>
        )}

        {mode === 'callable' && !callResult && !error && (
          <div className="panel">
            <p className="muted">{loading ? 'Building Hull-White lattice…' : 'No callable profile yet.'}</p>
          </div>
        )}

        {mode === 'callable' && callResult && (
          <>
            <div className="kpi-grid kpi-grid-6">
              <div className="kpi-card highlight">
                <div className="kpi-label">Model Clean</div>
                <div className="kpi-value mono">{fmtPx(callResult.modelCleanPrice)}</div>
                <div className="kpi-sub">Dirty {fmtPx(callResult.modelDirtyPrice)}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Option-Free</div>
                <div className="kpi-value mono">{fmtPx(callResult.optionFreeCleanPrice)}</div>
                <div className="kpi-sub">Call option {fmtPx(callResult.optionValue)}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">OAS</div>
                <div className="kpi-value mono">{fmtBps(callResult.oasBps)}</div>
                <div className="kpi-sub">
                  vs market {fmtPx(callResult.marketCleanPrice)} · {callResult.oasFrequency}
                </div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Eff. Duration</div>
                <div className="kpi-value mono">{callResult.effectiveDuration.toFixed(3)}</div>
                <div className="kpi-sub">OAS bump {fmtPct(callResult.durationBump, 1)}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Eff. Convexity</div>
                <div className="kpi-value mono">{callResult.effectiveConvexity.toFixed(1)}</div>
                <div className="kpi-sub">Dirty-price denominator</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">HW / Time</div>
                <div className="kpi-value kpi-value-sm">
                  σ {fmtPct(callResult.hullWhiteVolatility, 2)}
                </div>
                <div className="kpi-sub">
                  a={callResult.hullWhiteMeanReversion.toFixed(3)} · {callResult.elapsedMs.toFixed(0)} ms
                </div>
              </div>
            </div>

            <SvgLineChart
              title="Callable vs Option-Free Price"
              subtitle="As the flat yield falls, the embedded call caps the price and convexity turns negative"
              height={320}
              xValues={callResult.yieldProfile.map((p) => p.yield * 100)}
              xFormatter={(v) => `${v.toFixed(1)}%`}
              yFormatter={(v) => v.toFixed(1)}
              xAxisLabel="Flat Yield"
              yAxisLabel="Clean Price"
              referenceX={callResult.discountRate * 100}
              referenceLabel={`y=${fmtPct(callResult.discountRate, 2)}`}
              series={[
                {
                  label: 'Callable',
                  color: '#38bdf8',
                  values: callResult.yieldProfile.map((p) => p.callableCleanPrice),
                },
                {
                  label: 'Option-free',
                  color: '#34d399',
                  values: callResult.yieldProfile.map((p) => p.optionFreeCleanPrice),
                },
                ...(callCapSeries ? [callCapSeries] : []),
              ]}
            />
          </>
        )}
      </section>
    </div>
  );
};
