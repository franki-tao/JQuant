import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  FrnPreset,
  FrnRequest,
  FrnResponse,
  Ir01Bucket,
  OisBootstrapRequest,
} from '../types/api';

const TENORS = ['1Y', '2Y', '3Y', '5Y', '7Y', '10Y'] as const;
const DEFAULT_FACE = 1_000_000;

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

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtPrice = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 4,
    maximumFractionDigits: 4,
  });

const fmtRatePct = (n: number) => `${(n * 100).toFixed(4)}%`;

const fmtBp = (n: number) => `${(n * 10_000).toFixed(2)} bp`;

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

type SpreadMode = 'EXPLICIT' | 'SOLVE_FAIR';

interface FrnForm {
  tenor: string;
  faceAmount: number;
  spreadMode: SpreadMode;
  spreadBpText: string;
}

const defaultForm = (): FrnForm => ({
  tenor: '5Y',
  faceAmount: DEFAULT_FACE,
  spreadMode: 'EXPLICIT',
  spreadBpText: '25.00',
});

interface FrnWorkbenchProps {
  sharedCurve: OisBootstrapRequest | null;
}

const CashFlowTable: React.FC<{ rows: FrnResponse['cashFlows'] }> = ({
  rows,
}) => (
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
            <tr key={`frn-cf-${row.index}-${row.type}`}>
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
      Overnight coupons plus the final redemption. Rates are compounded SOFR plus
      the applied margin.
    </p>
  </div>
);

const BucketTable: React.FC<{ rows: Ir01Bucket[] }> = ({ rows }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Bucketed IR01 · per 1bp</h3>
      <span className="muted">key-rate continuous zero · SOFR</span>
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

export const FrnWorkbench: React.FC<FrnWorkbenchProps> = ({ sharedCurve }) => {
  const [presets, setPresets] = useState<FrnPreset[]>([]);
  const [form, setForm] = useState<FrnForm>(defaultForm);
  const [result, setResult] = useState<FrnResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  const sessionCurve =
    sharedCurve && isUsdSofrCurve(sharedCurve) ? sharedCurve : null;

  const parseSpread = (text: string): number | null => {
    if (text.trim() === '') return null;
    const parsed = Number(text);
    if (!Number.isFinite(parsed)) return null;
    const decimal = parsed / 10_000;
    if (decimal <= -0.05 || decimal >= 0.1) return null;
    return decimal;
  };

  const buildPayload = (
    ticket: FrnForm,
    curve: OisBootstrapRequest | null
  ): FrnRequest | null => {
    if (!curve || !isUsdSofrCurve(curve)) return null;
    if (!Number.isFinite(ticket.faceAmount) || ticket.faceAmount <= 0) return null;
    if (!TENORS.includes(ticket.tenor as (typeof TENORS)[number])) return null;

    const solveFairSpread = ticket.spreadMode === 'SOLVE_FAIR';
    const spread = solveFairSpread ? null : parseSpread(ticket.spreadBpText);
    if (!solveFairSpread && spread == null) return null;

    return {
      evaluationDate: curve.evaluationDate,
      curve,
      tenor: ticket.tenor,
      faceAmount: ticket.faceAmount,
      spread,
      solveFairSpread,
    };
  };

  const runAnalysis = async (payload: FrnRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeFrn(payload);
      setResult(res);
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : 'Calculation failed');
    } finally {
      setLoading(false);
    }
  };

  const analyzeCurrent = () => {
    const payload = buildPayload(form, sessionCurve);
    if (!payload) return;
    void runAnalysis(payload);
  };

  useEffect(() => {
    api
      .getFrnPresets()
      .then((items) => setPresets(items))
      .catch(() => setPresets([]));
  }, []);

  useEffect(() => {
    if (initialRunStarted.current) return;
    const payload = buildPayload(form, sessionCurve);
    if (!payload) return;
    initialRunStarted.current = true;
    void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sharedCurve]);

  const applyPreset = (preset: FrnPreset) => {
    const request = preset.request;
    const tenor =
      request.tenor != null &&
      TENORS.includes(request.tenor as (typeof TENORS)[number])
        ? request.tenor
        : form.tenor;
    const faceAmount =
      request.faceAmount != null &&
      Number.isFinite(request.faceAmount) &&
      request.faceAmount > 0
        ? request.faceAmount
        : DEFAULT_FACE;
    const explicit =
      request.solveFairSpread === false &&
      request.spread != null &&
      Number.isFinite(request.spread);

    setForm({
      tenor,
      faceAmount,
      spreadMode: explicit ? 'EXPLICIT' : 'SOLVE_FAIR',
      spreadBpText: explicit
        ? (request.spread! * 10_000).toFixed(2)
        : form.spreadBpText || '25.00',
    });
    setResult(null);
    setError(null);
  };

  const selectTenor = (tenor: string) => {
    setForm((prev) => ({ ...prev, tenor }));
    setResult(null);
    setError(null);
  };

  const selectSpreadMode = (spreadMode: SpreadMode) => {
    setForm((prev) => ({ ...prev, spreadMode }));
    setResult(null);
    setError(null);
  };

  const sessionMissing = sessionCurve == null;
  const sessionMismatch =
    sharedCurve != null && !isUsdSofrCurve(sharedCurve);
  const faceOk = Number.isFinite(form.faceAmount) && form.faceAmount > 0;
  const tenorOk = TENORS.includes(form.tenor as (typeof TENORS)[number]);
  const spreadOk =
    form.spreadMode === 'SOLVE_FAIR' ||
    parseSpread(form.spreadBpText) != null;

  const canPrice =
    !sessionMissing && !sessionMismatch && faceOk && tenorOk && spreadOk;

  const missingInputs = [
    !faceOk ? 'a positive face amount' : null,
    !tenorOk ? 'a supported tenor' : null,
    !spreadOk ? 'a spread between -500 bp and 1000 bp' : null,
  ].filter((item): item is string => item != null);

  const curveSummary = result?.curve ?? null;
  const displayInterp =
    curveSummary?.interpolation ??
    sessionCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const displayAsOf =
    curveSummary?.evaluationDate ?? sessionCurve?.evaluationDate ?? '—';
  const displayCurveEnd = curveSummary?.curveEnd ?? '—';
  const displaySource = curveSummary
    ? curveSourceLabel(curveSummary.curveReused)
    : 'Not yet priced';

  return (
    <div className="workbench-grid">
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>SOFR Floating-Rate Note</h2>
          <span className="pill">FRN · session curve</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR</span>
          </div>
          {sessionCurve ? (
            <p className="source-note">
              <span className="mono">
                {sessionCurve.currency} {sessionCurve.overnightIndex}
              </span>{' '}
              · as of <span className="mono">{sessionCurve.evaluationDate}</span> ·
              attached from the last successful bootstrap in{' '}
              <strong>Yield Curves</strong>.
            </p>
          ) : (
            <p className="source-note warn">
              No USD SOFR session curve. Open <strong>Yield Curves</strong> and
              bootstrap the <span className="mono">USD SOFR</span> preset. This
              tab never pastes preset pillars and never falls back to a flat
              discount curve.
            </p>
          )}
          {sessionMismatch && sharedCurve && (
            <p className="source-note warn">
              The USD slot holds{' '}
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>
              . FRN is locked to <span className="mono">USD SOFR</span>; pricing
              is disabled.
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
                  title={`${preset.description} · loads tenor, face and spread mode; does not copy curve pillars — attach the USD SOFR session on Yield Curves`}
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
                value={sessionCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Face amount</span>
              <input
                type="number"
                step="any"
                min={0}
                value={form.faceAmount}
                onChange={(e) => {
                  const value = Number(e.target.value);
                  setForm((prev) => ({
                    ...prev,
                    faceAmount: Number.isFinite(value) ? value : prev.faceAmount,
                  }));
                  setResult(null);
                }}
              />
            </label>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Tenor (required)</span>
              <span className="pill">Issue T+2 · MF</span>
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
              <span className="source-label">Spread / margin</span>
              <span className="pill">Quoted over compounded SOFR</span>
            </div>
            <div className="segmented cols-2">
              <button
                type="button"
                className={form.spreadMode === 'EXPLICIT' ? 'active' : ''}
                onClick={() => selectSpreadMode('EXPLICIT')}
              >
                Explicit spread
              </button>
              <button
                type="button"
                className={form.spreadMode === 'SOLVE_FAIR' ? 'active' : ''}
                onClick={() => selectSpreadMode('SOLVE_FAIR')}
              >
                Solve fair spread
              </button>
            </div>
          </div>

          {form.spreadMode === 'EXPLICIT' && (
            <div className="field-grid-2">
              <label>
                <span>Spread (bp)</span>
                <input
                  type="number"
                  step="any"
                  value={form.spreadBpText}
                  onChange={(e) => {
                    setForm((prev) => ({
                      ...prev,
                      spreadBpText: e.target.value,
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
                    parseSpread(form.spreadBpText) != null
                      ? parseSpread(form.spreadBpText)!.toFixed(6)
                      : '—'
                  }
                />
              </label>
            </div>
          )}

          <p className="form-note">
            Locked conventions: quarterly Actual/360, Modified Following, payment
            lag 2, lookback 2, observation shift, telescopic value dates,
            Compound averaging. Issue at SOFR spot T+2.
          </p>

          <button
            type="submit"
            className="primary-btn"
            disabled={loading || !canPrice}
            style={
              !canPrice
                ? { background: '#1e293b', color: '#64748b', borderColor: '#1e293b' }
                : undefined
            }
          >
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze FRN'}
          </button>

          {sessionMissing && (
            <p className="form-note warn">
              Price &amp; Analyze is disabled until the USD SOFR session is
              bootstrapped on Yield Curves.
            </p>
          )}
          {sessionMismatch && (
            <p className="form-note warn">
              Price &amp; Analyze is disabled for a mismatched session curve.
            </p>
          )}
          {!sessionMissing && !sessionMismatch && missingInputs.length > 0 && (
            <p className="form-note warn">
              Price &amp; Analyze is disabled until the ticket is complete:{' '}
              {missingInputs.join(', ')}.
            </p>
          )}
        </form>

        {error && <div className="error-banner">{error}</div>}
      </aside>

      <section className="results-column">
        {sessionMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session required</div>
            <h3>No USD SOFR session in this workspace</h3>
            <p>
              Bootstrap the USD SOFR curve on <strong>Yield Curves</strong>, then
              return here. Presets load tenor and spread only — never the curve.
            </p>
            <p className="muted">
              Product: USD SOFR compounded-in-arrears FRN · DiscountingBondEngine
            </p>
          </div>
        )}

        {!sessionMissing && sessionMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">Session mismatch</div>
            <h3>The attached session is not USD SOFR</h3>
            <p className="muted">
              Replace it with the USD SOFR preset on Yield Curves. Pricing stays
              disabled until then.
            </p>
          </div>
        )}

        {!sessionMissing &&
          !sessionMismatch &&
          !result &&
          !error && (
            <div className="panel empty-state">
              <div className="empty-kicker">Ready</div>
              <h3>
                {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}
              </h3>
              <p className="muted">
                {loading
                  ? 'The session curve and the ticket are valid; the request is in flight.'
                  : 'One POST sends the USD SOFR session and the FRN terms.'}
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
                  <span className="metric-k">Dirty price</span>
                  <span className="metric-v mono cyan">
                    {fmtPrice(result.dirtyPrice)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Clean price</span>
                  <span className="metric-v mono">
                    {fmtPrice(result.cleanPrice)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">NPV (money)</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.npv)}
                  </span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Fair spread</span>
                  <span className="metric-v mono">{fmtBp(result.fairSpread)}</span>
                </div>
                <div className="metric-tile">
                  <span className="metric-k">Applied spread</span>
                  <span className="metric-v mono">{fmtBp(result.spread)}</span>
                </div>
              </div>

              <div className="risk-strip">
                <div className="analytics-cell">
                  <span className="metric-k">IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.ir01)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v mono">{result.engine}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Index</span>
                  <span className="metric-v mono">{result.overnightIndex}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Elapsed</span>
                  <span className="metric-v mono">
                    {result.elapsedMs.toFixed(1)} ms
                  </span>
                </div>
              </div>

              <div className="field-grid-2" style={{ marginTop: '1rem' }}>
                <div className="analytics-cell">
                  <span className="metric-k">Issue</span>
                  <span className="metric-v mono">{result.issueDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Maturity</span>
                  <span className="metric-v mono">{result.maturityDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Session as-of</span>
                  <span className="metric-v mono">{displayAsOf}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Curve end</span>
                  <span className="metric-v mono">{displayCurveEnd}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Interpolation</span>
                  <span className="metric-v">{interpLabel(displayInterp)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Curve source</span>
                  <span className="metric-v">{displaySource}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Frequency</span>
                  <span className="metric-v">{result.paymentFrequency}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Day count</span>
                  <span className="metric-v">{result.dayCounter}</span>
                </div>
              </div>

              <p className="form-note note-line">
                USD {result.overnightIndex} FRN · face{' '}
                <span className="mono">{fmtMoney(result.faceAmount)}</span> ·
                applied <span className="mono">{fmtBp(result.spread)}</span> ·
                fair <span className="mono">{fmtBp(result.fairSpread)}</span>.
                NPV is dirty settlement value.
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
                Compounded overnight SOFR FRN on a single session curve — not a
                legacy LIBOR FloatingRateBond and not a capped/floored note.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
