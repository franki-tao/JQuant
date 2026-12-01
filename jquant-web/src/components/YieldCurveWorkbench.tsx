import React, { useEffect, useMemo, useState } from 'react';
import { api } from '../api/client';
import type {
  OisBootstrapRequest,
  OisBootstrapResponse,
  OisCurvePreset,
  OisCurveSample,
  OisInterpolation,
} from '../types/api';
import { SvgLineChart } from './SvgLineChart';

const INTERPOLATIONS: { id: OisInterpolation; label: string }[] = [
  { id: 'LOG_LINEAR_DISCOUNT', label: 'LogLinear DF' },
  { id: 'CUBIC_SPLINE', label: 'Cubic Spline' },
  { id: 'CONVEX_MONOTONE', label: 'Convex Monotone' },
];

const INTERP_SHORT: Record<OisInterpolation, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic Spline',
  CONVEX_MONOTONE: 'Convex Monotone',
};

const DEFAULT_REQUEST: OisBootstrapRequest = {
  evaluationDate: '2026-12-01',
  currency: 'USD',
  overnightIndex: 'SOFR',
  interpolation: 'LOG_LINEAR_DISCOUNT',
  settlementDays: 2,
  quotes: [
    { tenor: '1M', rate: 0.0433 },
    { tenor: '2M', rate: 0.043 },
    { tenor: '3M', rate: 0.0425 },
    { tenor: '6M', rate: 0.041 },
    { tenor: '9M', rate: 0.0395 },
    { tenor: '1Y', rate: 0.0382 },
    { tenor: '18M', rate: 0.0365 },
    { tenor: '2Y', rate: 0.0355 },
    { tenor: '3Y', rate: 0.0348 },
    { tenor: '4Y', rate: 0.035 },
    { tenor: '5Y', rate: 0.0355 },
    { tenor: '7Y', rate: 0.0365 },
    { tenor: '10Y', rate: 0.0378 },
    { tenor: '12Y', rate: 0.0385 },
    { tenor: '15Y', rate: 0.0392 },
    { tenor: '20Y', rate: 0.0398 },
    { tenor: '25Y', rate: 0.0396 },
    { tenor: '30Y', rate: 0.039 },
  ],
};

const ratesToInputs = (quotes: OisBootstrapRequest['quotes']) =>
  Object.fromEntries(quotes.map((q) => [q.tenor, (q.rate * 100).toFixed(4)]));

const fmtPct = (rate: number, digits = 3) => `${(rate * 100).toFixed(digits)}%`;

const fmtDf = (df: number) => df.toFixed(6);

const fmtYears = (yf: number) => `${yf < 10 ? yf.toFixed(1) : yf.toFixed(0)}Y`;

const interpolationLabel = (code: OisInterpolation | string) =>
  INTERP_SHORT[code as OisInterpolation] ?? code;

const findSampleNear = (samples: OisCurveSample[], years: number) => {
  if (samples.length === 0) return null;
  return samples.reduce((best, sample) =>
    Math.abs(sample.yearFraction - years) < Math.abs(best.yearFraction - years) ? sample : best
  );
};

interface ForwardOverlay {
  interpolation: OisInterpolation;
  xValues: number[];
  values: number[];
}

export const YieldCurveWorkbench: React.FC = () => {
  const [presets, setPresets] = useState<OisCurvePreset[]>([]);
  const [activePresetId, setActivePresetId] = useState('usd-sofr');
  const [form, setForm] = useState<OisBootstrapRequest>(DEFAULT_REQUEST);
  const [rateInputs, setRateInputs] = useState<Record<string, string>>(ratesToInputs(DEFAULT_REQUEST.quotes));
  const [result, setResult] = useState<OisBootstrapResponse | null>(null);
  const [overlay, setOverlay] = useState<ForwardOverlay | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const applyRequest = (next: OisBootstrapRequest) => {
    setForm(next);
    setRateInputs(ratesToInputs(next.quotes));
  };

  const runBootstrap = async (
    payload: OisBootstrapRequest,
    previous?: OisBootstrapResponse | null
  ) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.bootstrapOisCurve(payload);
      if (
        previous &&
        previous.interpolation !== res.interpolation &&
        previous.samples.length > 0
      ) {
        setOverlay({
          interpolation: previous.interpolation,
          xValues: previous.samples.map((s) => s.yearFraction),
          values: previous.samples.map((s) => s.forwardRate * 100),
        });
      }
      setResult(res);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Bootstrap failed');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    api
      .getCurvePresets()
      .then((loaded) => {
        setPresets(loaded);
        const first = loaded[0];
        if (first) {
          setActivePresetId(first.id);
          applyRequest(first.request);
          runBootstrap(first.request);
          return;
        }
        runBootstrap(DEFAULT_REQUEST);
      })
      .catch(() => {
        runBootstrap(DEFAULT_REQUEST);
      });
    // Initial load only.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const selectPreset = (preset: OisCurvePreset) => {
    const next = { ...preset.request, interpolation: form.interpolation };
    setActivePresetId(preset.id);
    setOverlay(null);
    applyRequest(next);
    runBootstrap(next);
  };

  const selectInterpolation = (interpolation: OisInterpolation) => {
    if (interpolation === form.interpolation) return;
    const next = { ...form, interpolation };
    setForm(next);
    runBootstrap(next, result);
  };

  const updateRate = (tenor: string, text: string) => {
    setRateInputs((prev) => ({ ...prev, [tenor]: text }));
    const parsed = Number(text);
    if (!Number.isFinite(parsed)) return;
    setForm((prev) => ({
      ...prev,
      quotes: prev.quotes.map((quote) =>
        quote.tenor === tenor ? { ...quote, rate: parsed / 100 } : quote
      ),
    }));
  };

  const kpis = useMemo(() => {
    if (!result) return null;
    const zero5 = findSampleNear(result.samples, 5);
    const zero10 = findSampleNear(result.samples, 10);
    const last = result.samples[result.samples.length - 1];
    return { zero5, zero10, last };
  }, [result]);

  return (
    <div className="workbench-grid curve-grid">
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>OIS Yield Curve</h2>
          <span className="pill">Piecewise Bootstrap</span>
        </div>

        <p className="form-note">
          Quotes are realistic demo levels, not live market data. Switch the interpolator to
          compare 3M forward-curve smoothness.
        </p>

        {presets.length > 0 && (
          <div className="preset-row">
            {presets.map((preset) => (
              <button
                key={preset.id}
                type="button"
                className={`preset-chip ${activePresetId === preset.id ? 'active' : ''}`}
                title={preset.description}
                onClick={() => selectPreset(preset)}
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
            setOverlay(null);
            runBootstrap(form);
          }}
        >
          <label>
            <span>Interpolation</span>
            <div className="segmented cols-3">
              {INTERPOLATIONS.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  className={form.interpolation === item.id ? 'active' : ''}
                  onClick={() => selectInterpolation(item.id)}
                >
                  {item.label}
                </button>
              ))}
            </div>
          </label>

          <div className="field-grid-2">
            <label>
              <span>Evaluation Date</span>
              <input
                type="date"
                value={form.evaluationDate}
                onChange={(e) => {
                  const next = { ...form, evaluationDate: e.target.value };
                  setForm(next);
                }}
              />
            </label>
            <label>
              <span>Index</span>
              <input
                type="text"
                readOnly
                value={`${form.currency} ${form.overnightIndex}`}
              />
            </label>
          </div>

          <div className="quote-table-wrap">
            <table className="data-table quote-table">
              <thead>
                <tr>
                  <th>Tenor</th>
                  <th className="num">Rate %</th>
                  {result && (
                    <>
                      <th className="num">Implied</th>
                      <th className="num">Err bp</th>
                    </>
                  )}
                </tr>
              </thead>
              <tbody>
                {form.quotes.map((quote) => {
                  const pillar = result?.pillars.find((row) => row.tenor === quote.tenor);
                  return (
                    <tr key={quote.tenor}>
                      <td className="mono">{quote.tenor}</td>
                      <td className="num">
                        <input
                          type="number"
                          step="0.0001"
                          value={rateInputs[quote.tenor] ?? (quote.rate * 100).toFixed(4)}
                          onChange={(e) => updateRate(quote.tenor, e.target.value)}
                          aria-label={`${quote.tenor} OIS rate percent`}
                        />
                      </td>
                      {result && (
                        <>
                          <td className="num mono muted">
                            {pillar ? (pillar.impliedRate * 100).toFixed(4) : '—'}
                          </td>
                          <td className="num mono muted">
                            {pillar ? (pillar.quoteError * 10_000).toFixed(3) : '—'}
                          </td>
                        </>
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <button type="submit" className="primary-btn" disabled={loading}>
            {loading ? 'Bootstrapping…' : 'Bootstrap / Recalculate'}
          </button>
        </form>

        {error && <div className="error-banner">{error}</div>}
      </aside>

      <section className="results-column">
        {!result && !error && (
          <div className="panel">
            <p className="muted">{loading ? 'Bootstrapping OIS curve…' : 'No curve yet.'}</p>
          </div>
        )}

        {result && (
          <>
            <div className="kpi-grid kpi-grid-5">
              <div className="kpi-card highlight">
                <div className="kpi-label">Interpolator</div>
                <div className="kpi-value kpi-value-sm">{interpolationLabel(result.interpolation)}</div>
                <div className="kpi-sub mono">{result.interpolatorTrait}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">5Y Zero</div>
                <div className="kpi-value mono">
                  {kpis?.zero5 ? fmtPct(kpis.zero5.zeroRate) : '—'}
                </div>
                <div className="kpi-sub">Continuous · {result.zeroRateDayCounter}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">10Y Zero</div>
                <div className="kpi-value mono">
                  {kpis?.zero10 ? fmtPct(kpis.zero10.zeroRate) : '—'}
                </div>
                <div className="kpi-sub">Continuous · {result.zeroRateDayCounter}</div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">30Y Discount</div>
                <div className="kpi-value mono">
                  {kpis?.last ? fmtDf(kpis.last.discountFactor) : '—'}
                </div>
                <div className="kpi-sub">
                  {result.referenceDate} → {kpis?.last?.date}
                </div>
              </div>
              <div className="kpi-card">
                <div className="kpi-label">Reprice / Time</div>
                <div className="kpi-value mono">
                  {(result.maxAbsQuoteError * 10_000).toExponential(1)} bp
                </div>
                <div className="kpi-sub">{result.elapsedMs.toFixed(0)} ms · {result.overnightIndex}</div>
              </div>
            </div>

            <div className="charts-2col">
              <SvgLineChart
                title="Zero Rate"
                subtitle="Continuously compounded, Actual/365 Fixed"
                height={210}
                xValues={result.samples.map((s) => s.yearFraction)}
                xFormatter={fmtYears}
                yFormatter={(v) => v.toFixed(2)}
                xAxisLabel="Year"
                yAxisLabel="Zero Rate (%)"
                series={[
                  {
                    label: 'Zero',
                    color: '#38bdf8',
                    values: result.samples.map((s) => s.zeroRate * 100),
                  },
                ]}
              />
              <SvgLineChart
                title="Forward Rate"
                subtitle="3M simply compounded, Actual/365 Fixed"
                height={210}
                xValues={result.samples.map((s) => s.yearFraction)}
                xFormatter={fmtYears}
                yFormatter={(v) => v.toFixed(2)}
                xAxisLabel="Year"
                yAxisLabel="3M Forward (%)"
                series={[
                  {
                    label: `Fwd ${interpolationLabel(result.interpolation)}`,
                    color: '#34d399',
                    values: result.samples.map((s) => s.forwardRate * 100),
                  },
                  ...(overlay
                    ? [
                        {
                          label: `Prev · ${interpolationLabel(overlay.interpolation)}`,
                          color: '#94a3b8',
                          dashed: true,
                          values: result.samples.map((sample) => {
                            const idx = overlay.xValues.findIndex(
                              (yf) => Math.abs(yf - sample.yearFraction) < 1e-8
                            );
                            return idx >= 0 ? overlay.values[idx] : null;
                          }),
                        },
                      ]
                    : []),
                ]}
              />
            </div>

            <SvgLineChart
              title="Discount Factor"
              subtitle="Discount curve in decimal (DF = 1 at the reference date)"
              height={200}
              xValues={result.samples.map((s) => s.yearFraction)}
              xFormatter={fmtYears}
              yFormatter={(v) => v.toFixed(3)}
              xAxisLabel="Year"
              yAxisLabel="Discount Factor"
              series={[
                {
                  label: 'DF',
                  color: '#fbbf24',
                  values: result.samples.map((s) => s.discountFactor),
                },
              ]}
            />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Pillar Nodes</h3>
                <span className="pill subtle">Zero / 3M Forward / Discount at helper dates</span>
              </div>
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Tenor</th>
                      <th>Pillar</th>
                      <th className="num">Year</th>
                      <th className="num">Market</th>
                      <th className="num">Zero</th>
                      <th className="num">3M Fwd</th>
                      <th className="num">DF</th>
                    </tr>
                  </thead>
                  <tbody>
                    {result.pillars.map((pillar) => (
                      <tr key={pillar.tenor}>
                        <td className="mono">{pillar.tenor}</td>
                        <td className="mono">{pillar.pillarDate}</td>
                        <td className="num mono">{pillar.yearFraction.toFixed(3)}</td>
                        <td className="num mono">{fmtPct(pillar.marketRate, 3)}</td>
                        <td className="num mono">{fmtPct(pillar.zeroRate, 3)}</td>
                        <td className="num mono">{fmtPct(pillar.forwardRate, 3)}</td>
                        <td className="num mono">{fmtDf(pillar.discountFactor)}</td>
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
