import { useEffect, useState } from 'react';
import { requestJson } from '../api/client';
import { useShellContext } from '../nav/shell';
import type { OisBootstrapRequest } from '../types/api';
import './PortfolioWorkbench.css';

type Trade = { id: string; book: string; quantity: number; terms: {type: string} };
type Curve = Omit<OisBootstrapRequest, 'evaluationDate' | 'currency'>;
interface Input {
  snapshot: {
    evaluationDate: string; curves: Record<string, Curve>;
    usdPerEur: number | null; fxVolatility: number | null;
  };
  trades: Trade[];
  reportingCurrency: string;
  keyRates: boolean;
  quoteRisk: boolean;
}
interface Risk { npv: number; pnl: Record<string, number> }
interface Report {
  snapshotId: string;
  evaluationDate: string;
  reportingCurrency: string;
  result: {
    total: Risk; books: Record<string, Risk>; nativeNpv: Record<string, number>;
    positions: {id: string; book: string; currency: string; nativeNpv: number; risk: Risk}[];
  };
}
const money = new Intl.NumberFormat('en-US', {minimumFractionDigits: 2, maximumFractionDigits: 2});
const fmt = (n?: number) => n == null ? '—' : money.format(n);
const label = (key: string) => key.replace('STRESS:', '').replace('IR01:', 'IR01 · ')
  .replace('FX:+1%', 'EUR spot +1%').replace('VOL:+1pt', 'Vol +1pt');
const serialize = (value: unknown) => JSON.stringify(value, null, 2);

function RiskReport({ report }: {report: Report}) {
  const {total, positions, books, nativeNpv} = report.result;
  const [selected, select] = useState('IR01:USD');
  const factors = Object.keys(total.pnl);
  const factor = factors.includes(selected) ? selected : factors[0];
  const buckets = factors.filter(k => k.startsWith('KEY:') || k.startsWith('QUOTE:'));
  const summary = factors.filter(k => !buckets.includes(k) && !k.startsWith('STRESS:'));
  const stress = factors.filter(k => k.startsWith('STRESS:'));
  const scale = Math.max(1e-10, ...buckets.map(k => Math.abs(total.pnl[k])));
  return <div className="pr-reports">
    <div className="panel">
      <div className="panel-title-row"><h2>Portfolio · {report.reportingCurrency}</h2>
        <span className="muted mono" title={report.snapshotId}>{report.evaluationDate} · {report.snapshotId.slice(0,12)}</span></div>
      <div className="pr-metrics">
        <div><span>Net present value</span><strong className="accent">{fmt(total.npv)}</strong></div>
        {summary.map(k => <div key={k}><span>{label(k)}</span><strong>{fmt(total.pnl[k])}</strong></div>)}
      </div>
      <p className="muted">Native NPV · {Object.entries(nativeNpv).map(([c,v]) => c+' '+fmt(v)).join('   /   ')}</p>
      <div className="table-wrap"><table className="data-table">
        <thead><tr><th>Book</th><th className="num">NPV</th>{summary.map(k => <th className="num" key={k}>{label(k)}</th>)}</tr></thead>
        <tbody>{Object.entries(books).map(([book,r]) => <tr key={book}><td>{book}</td><td className="num mono">{fmt(r.npv)}</td>
          {summary.map(k => <td key={k} className="num mono">{fmt(r.pnl[k])}</td>)}</tr>)}</tbody>
      </table></div>
    </div>
    <div className="panel param-form">
      <div className="panel-title-row"><h3>Position contributions</h3>
        <label><span>Scenario</span><select value={factor} onChange={e => select(e.target.value)}>
          {factors.map(k => <option key={k} value={k}>{label(k)}</option>)}</select></label></div>
      <div className="table-wrap"><table className="data-table">
        <thead><tr><th>Trade</th><th>Book</th><th className="num">Native NPV</th><th className="num">NPV</th><th className="num">P&amp;L</th></tr></thead>
        <tbody>{positions.map(p => <tr key={p.id}><td>{p.id}</td><td>{p.book}</td><td className="num mono">{p.currency} {fmt(p.nativeNpv)}</td>
          <td className="num mono">{fmt(p.risk.npv)}</td><td className="num mono">{fmt(p.risk.pnl[factor])}</td></tr>)}
          <tr className="strong"><td colSpan={3}>Total · {report.reportingCurrency}</td><td className="num mono">{fmt(total.npv)}</td><td className="num mono">{fmt(total.pnl[factor])}</td></tr>
        </tbody></table></div>
    </div>
    {stress.length > 0 && <div className="panel"><div className="panel-title-row"><h3>Stress tests</h3><span className="muted">Full revaluation</span></div>
      <div className="table-wrap"><table className="data-table"><thead><tr><th>Scenario</th><th className="num">Stressed NPV</th><th className="num">P&amp;L</th></tr></thead>
        <tbody>{stress.map(k => <tr key={k}><td>{label(k)}</td><td className="num mono">{fmt(total.npv + total.pnl[k])}</td>
          <td className={'num mono '+(total.pnl[k] >= 0 ? 'emerald' : 'pr-loss')}>{fmt(total.pnl[k])}</td></tr>)}</tbody></table></div></div>}
    {buckets.length > 0 && <div className="panel"><div className="panel-title-row"><h3>Curve risk · +1 bp</h3><span className="muted">P&amp;L in {report.reportingCurrency}</span></div>
      <div className="pr-buckets">{buckets.map(k => <button type="button" key={k} onClick={() => select(k)} aria-pressed={factor === k}>
        <span>{k}</span><span className="pr-track"><i style={{width: Math.abs(total.pnl[k])*50/scale+'%',
          [total.pnl[k] < 0 ? 'right' : 'left']: '50%', background: total.pnl[k] < 0 ? 'var(--rose)' : 'var(--cyan)'}}/></span>
        <span>{fmt(total.pnl[k])}</span></button>)}</div></div>}
  </div>;
}

function parse(text: string): Input {
  const input = JSON.parse(text);
  if (typeof input?.snapshot?.evaluationDate !== 'string' || !input.snapshot.curves
    || !['USD','EUR'].includes(input.reportingCurrency) || !Array.isArray(input.trades)
    || !input.trades.every((t: Trade) => typeof t?.id === 'string' && typeof t.book === 'string'
      && typeof t.terms?.type === 'string' && Number.isFinite(t.quantity))) {
    throw new Error('Use a portfolio request with an inline snapshot and trade terms.');
  }
  return input;
}

export default function PortfolioWorkbench() {
  const { bootstrappedUsdCurve: usd, bootstrappedEurCurve: eur } = useShellContext();
  const [input, setInput] = useState<Input>();
  const [report, setReport] = useState<Report>();
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [draft, edit] = useState<string>();
  const update = (next: Input) => { setInput(next); setReport(undefined); setError(''); edit(undefined); };
  const fail = (e: unknown) => setError(e instanceof Error ? e.message : String(e));
  const load = async () => {
    setBusy(true);
    try { update(await requestJson<Input>('/api/v1/portfolios/example')); }
    catch(e) { fail(e); } finally { setBusy(false); }
  };
  useEffect(() => { void load(); }, []);

  const run = async () => {
    setBusy(true); setError(''); setReport(undefined);
    try {
      setReport(await requestJson<Report>('/api/v1/portfolios/risk', {method: 'POST', body: JSON.stringify(input)}));
    } catch(e) { fail(e); } finally { setBusy(false); }
  };
  const useCurves = () => {
    if (!input || !usd || !eur) return;
    if (usd.evaluationDate !== eur.evaluationDate) return setError('Session curve dates must match.');
    const curve = ({overnightIndex, interpolation, settlementDays, quotes}: OisBootstrapRequest) =>
      ({overnightIndex, interpolation, settlementDays, quotes});
    update({...input, snapshot: {...input.snapshot, evaluationDate: usd.evaluationDate,
      curves: {USD: curve(usd), EUR: curve(eur)}}});
  };
  const save = () => {
    const uri = URL.createObjectURL(new Blob([serialize(input)], {type: 'application/json'}));
    const a = document.createElement('a');
    a.href = uri; a.download = 'portfolio-'+input?.snapshot.evaluationDate+'.json'; a.click();
    setTimeout(() => URL.revokeObjectURL(uri), 1000);
  };
  return <div className="workbench-grid pr-workbench">
    <aside className="panel">
      <div className="panel-title-row"><h2>Portfolio risk</h2><button className="preset-chip" disabled={busy} onClick={load}>Load demo</button></div>
      {error && <div className="error-banner" role="alert">{error}</div>}
      {input && <fieldset className="param-form" disabled={busy}>
        <div className="muted">Market snapshot · {input.snapshot.evaluationDate}</div>
        <div className="preset-row">
          <button className="preset-chip" disabled={!usd || !eur || draft != null} onClick={useCurves}>Use session curves</button>
          <button className="preset-chip" disabled={draft != null} onClick={save}>Save JSON</button>
          <button className="preset-chip" onClick={() => edit(serialize(input))}>Edit / replay</button>
        </div>
        {draft != null ? <>
          <label><span>Portfolio JSON · paste a saved request to replay</span>
            <textarea className="mono" value={draft} onChange={e => edit(e.target.value)} rows={25} spellCheck={false}/></label>
          <div className="field-grid-2"><button className="preset-chip" onClick={() => { edit(undefined); setError(''); }}>Cancel</button>
            <button className="primary-btn" onClick={() => {try {update(parse(draft));} catch(e) {fail(e);} }}>Apply JSON</button></div>
        </> : <>
          <div className="field-grid-2">{(['usdPerEur','fxVolatility'] as const).map(k => <label key={k}>
            <span>{k === 'usdPerEur' ? 'USD per EUR' : 'Black vol · decimal'}</span>
            <input type="number" step="any" value={input.snapshot[k] ?? ''}
              onChange={e => update({...input, snapshot:{...input.snapshot, [k]: e.target.value === '' ? null : Number(e.target.value)}})}/></label>)}</div>
          <label><span>Reporting currency</span><select value={input.reportingCurrency} onChange={e => update({...input, reportingCurrency:e.target.value})}><option>USD</option><option>EUR</option></select></label>
          <div className="pr-toggles"><label><input type="checkbox" checked={input.keyRates} onChange={e => update({...input,keyRates:e.target.checked})}/>Key rates</label>
            <label><input type="checkbox" checked={input.quoteRisk} onChange={e => update({...input,quoteRisk:e.target.checked})}/>Rebuild per quote</label></div>
          <div className="pr-trade"><strong>Positions</strong><span className="muted">Signed units</span></div>
          {input.trades.map((t,i) => <div className="pr-trade" key={i}><div>{t.id}<div className="muted">{t.terms.type} · {t.book}</div></div>
            <input type="number" aria-label={t.id+' quantity'} step="any" value={Number.isFinite(t.quantity) ? t.quantity : ''}
              onChange={e => update({...input,trades:input.trades.map((item,j) => j===i ? {...item,quantity:e.target.valueAsNumber} : item)})}/></div>)}
          <button className="primary-btn" onClick={run}
            disabled={busy || input.trades.some(t => !Number.isFinite(t.quantity) || t.quantity === 0)}>
            {busy ? 'Revaluing…' : 'Run portfolio'}
          </button>
          {input.trades.some(t => !Number.isFinite(t.quantity) || t.quantity === 0) &&
            <span className="amber">Enter nonzero signed units for each position.</span>}
          <span className="muted">Positive units pay fixed, hold a bond, buy EUR forward or buy an option. Negative units reverse the position.</span>
        </>}
      </fieldset>}
    </aside>
    {report && draft == null ? <RiskReport report={report}/> : <div className="panel empty-state">
      <div className="empty-kicker">Full revaluation</div>
      <h3>{busy ? 'Calculating…' : 'One market snapshot across all books'}</h3>
      <p>Use the demo quotes or attach both session curves. Run the portfolio to compare P&amp;L by trade, book and risk factor.</p>
      <p>Key rates shift continuous zero yields. Quote risk rebuilds the curve after moving each market quote by 1 bp.</p>
    </div>}
  </div>;
}
