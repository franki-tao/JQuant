import { useEffect, useState } from 'react';
import { requestJson } from '../api/client';
import { SvgLineChart } from './SvgLineChart';
import './ChinaWorkbench.css';

interface Quote { months: number; rate: number }
interface CurveInput { tradeDate: string; index: string; quotes: Quote[] }
interface CurveReport {
  spot: string; holidaysThrough: number; forwardBasis: number;
  nodes: { months: number; maturity: string; parRate: number; discount: number;
    zeroRate: number; intervalForward: number; errorBp: number }[];
}
interface Bond {
  id: string; issueDate: string; maturity: string; coupon: number; frequency: number; cleanPrice: number;
}
interface FuturesInput {
  settlement: string; matchingDate: string; contract: string;
  repoRate: number; futuresPrice: number; basket: Bond[];
}
interface FuturesReport {
  paymentDate: string; deliveryEnd: string; lastTradingDay: string; holidaysThrough: number;
  financingDays: number; ctd: string | null; lowestNetBasis: string | null; face: number;
  deliveries: { id: string; conversionFactor: number; accruedSpot: number; accruedDelivery: number;
    dirtyPrice: number; invoice: number; contractInvoiceCny: number; couponIncome: number;
    carry: number; grossBasis: number; netBasis: number; impliedRepo: number; fairFutures: number }[];
  excluded: { id: string; reason: string }[];
}

function useDesk<I, R>(path: string, action: string) {
  const base = '/api/v1/china/' + path + '/';
  const [input, setInput] = useState<I>();
  const [report, setReport] = useState<R>();
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState('');

  async function run(data?: I, query = '', signal?: AbortSignal) {
    setBusy(true);
    setError('');
    setReport(undefined);
    try {
      const next = data ?? await requestJson<I>(base + 'example' + query, { signal });
      if (signal?.aborted) return;
      setInput(next);
      const result = await requestJson<R>(base + action, {
        method: 'POST', body: JSON.stringify(next), signal,
      });
      if (!signal?.aborted) setReport(result);
    } catch (e) {
      if (!signal?.aborted) setError((e as Error).message);
    } finally {
      if (!signal?.aborted) setBusy(false);
    }
  }
  useEffect(() => {
    const controller = new AbortController();
    void run(undefined, '', controller.signal);
    return () => controller.abort();
  }, [base]);

  function edit(next: I) {
    setInput(next);
    setReport(undefined);
    setError('');
  }
  return { input, report, busy, error, run, edit };
}

const pct = (n: number) => (100 * n).toFixed(4) + '%';
const tenor = (m: number) => m % 12 ? m + 'M' : m / 12 + 'Y';
const number = (n: number) => n.toFixed(4);

function Numeric({ label, value, change, percent = false, integer = false }: {
  label: string; value: number; change: (v: number) => void; percent?: boolean; integer?: boolean;
}) {
  const scale = percent ? 100 : 1;
  return <input required type="number" aria-label={label} step={integer ? 1 : 'any'}
    value={Number.isFinite(value) ? Number((value * scale).toPrecision(14)) : ''}
    onChange={e => change(e.target.valueAsNumber / scale)} />;
}

function Metric({ label, value }: { label: string; value: string }) {
  return <div className="kpi-card"><div className="kpi-label">{label}</div>
    <div className="kpi-value mono">{value}</div></div>;
}

function Curves() {
  const {input, report, busy, error, run, edit} = useDesk<CurveInput, CurveReport>('curves', 'bootstrap');
  const update = (i: number, patch: Partial<Quote>) => input && edit({
    ...input, quotes: input.quotes.map((q, j) => j === i ? {...q, ...patch} : q),
  });
  return <div className="cn-desk cn-curve">
    <form className="panel" onSubmit={e => { e.preventDefault(); void run(input); }}>
      <div className="panel-title-row"><h2>CNY swap quotes</h2><span className="pill">T+1 · IB</span></div>
      <fieldset disabled={busy} className="param-form">
        <div className="preset-row">{['FR007', 'SHIBOR_3M'].map(idx =>
          <button key={idx} type="button" className="preset-chip"
            onClick={() => run(undefined, '?index=' + idx)}>{idx.replace('_', ' ')} example</button>)}</div>
        {input && <>
          <div className="field-grid-2">
            <label><span>Trade date</span><input type="date" required value={input.tradeDate}
              onChange={e => edit({...input, tradeDate: e.target.value})} /></label>
            <label><span>Index</span><select value={input.index} onChange={e => edit({...input, index: e.target.value})}>
              <option>FR007</option><option value="SHIBOR_3M">Shibor 3M</option></select></label>
          </div>
          <div className="cn-quotes muted"><span>Months</span><span>Par rate (%)</span></div>
          {input.quotes.map((q,i) => <div className="cn-quotes" key={i}>
            <Numeric label={'Months ' + (i+1)} integer value={q.months} change={months => update(i, {months})}/>
            <Numeric label={'Rate % ' + (i+1)} percent value={q.rate} change={rate => update(i, {rate})}/>
            <button className="preset-chip" type="button" aria-label={'Remove quote ' + (i+1)}
              disabled={input.quotes.length === 1}
              onClick={() => edit({...input, quotes: input.quotes.filter((_,j) => j !== i)})}>×</button>
          </div>)}
          <button type="button" className="preset-chip" onClick={() => {
            const last = input.quotes[input.quotes.length - 1];
            edit({...input, quotes: [...input.quotes, {months: last.months === 1 ? 3 : last.months+12, rate: last.rate}]});
          }}>+ Add tenor</button>
          <button className="primary-btn">Bootstrap curve</button>
        </>}
        <div className="muted">Illustrative quotes · Ascending tenors · Quarterly fixed leg, ACT/365. Shibor starts at 6M.</div>
      </fieldset>
    </form>
    <div className="cn-results">
      {error && <div role="alert" className="error-banner">{error}</div>}
      {report ? <CurveResults report={report}/> : <div className="panel muted">
        {busy ? 'Calibrating…' : 'Bootstrap the edited quotes to refresh the curve.'}</div>}
    </div>
  </div>;
}

function CurveResults({ report: r }: { report: CurveReport }) {
  return <>
    <div className="cn-metrics">
      <Metric label="Spot · DF 1.0" value={r.spot}/>
      <Metric label="Pillars" value={String(r.nodes.length)}/>
      <Metric label="Max error · bp" value={Math.max(...r.nodes.map(n => Math.abs(n.errorBp))).toExponential(2)}/>
    </div>
    <SvgLineChart title="CNY term structure" subtitle="Pillar values · continuous zero rates · simple interval forwards"
      xValues={r.nodes.map(n => n.months / 12)} xAxisLabel="Tenor (years)" yFormatter={v => v.toFixed(3) + '%'}
      series={[
        {label: 'Par', color: '#38bdf8', values: r.nodes.map(n => n.parRate * 100)},
        {label: 'Zero', color: '#34d399', values: r.nodes.map(n => n.zeroRate * 100)},
        {label: 'Forward', color: '#fbbf24', dashed: true, values: r.nodes.map(n => n.intervalForward * 100)},
      ]}/>
    <section className="panel">
      <div className="panel-title-row"><h3>Calibration</h3><span className="pill">Log-linear DF</span></div>
      <div className="table-wrap"><table className="data-table mono"><thead><tr>
        <th>Tenor</th><th>Maturity</th><th>Par</th><th>DF</th><th>Zero</th><th>Fwd</th><th>Error bp</th>
      </tr></thead><tbody>{r.nodes.map(n => <tr key={n.months}>
        <td>{tenor(n.months)}</td><td>{n.maturity}</td><td>{pct(n.parRate)}</td>
        <td>{n.discount.toFixed(7)}</td><td>{pct(n.zeroRate)}</td><td>{pct(n.intervalForward)}</td>
        <td>{n.errorBp.toExponential(1)}</td>
      </tr>)}</tbody></table></div>
      <p className="muted">Single curve · ACT/{r.forwardBasis} forwards from previous pillar · China holiday data through {r.holidaysThrough}. Later dates are provisional.</p>
    </section>
  </>;
}

function Futures() {
  const {input, report, busy, error, run, edit} = useDesk<FuturesInput, FuturesReport>('futures', 'analyze');
  const update = (i: number, patch: Partial<Bond>) => input && edit({
    ...input, basket: input.basket.map((b,j) => i === j ? {...b, ...patch} : b),
  });
  const contracts = ['TS', 'TF', 'T', 'TL'];
  return <div className="cn-desk">
    <form className="panel" onSubmit={e => {e.preventDefault(); void run(input);}}>
      <div className="panel-title-row"><h2>Government bond futures</h2>
        <span className="pill">CNY · per ¥100</span></div>
      <fieldset className="param-form" disabled={busy}>
        <div className="preset-row">{contracts.map(c =>
          <button type="button" key={c} className="preset-chip"
            onClick={() => run(undefined, '?contract=' + c)}>{c} example</button>)}</div>
        {input && <>
          <div className="cn-terms">
            <label><span>Contract</span><select value={input.contract}
              onChange={e => edit({...input, contract: e.target.value})}>
              {contracts.map(c => <option key={c}>{c}</option>)}</select></label>
            <label><span>Cash settlement</span><input type="date" required value={input.settlement}
              onChange={e => edit({...input, settlement: e.target.value})}/></label>
            <label><span>Matching date</span><input type="date" required value={input.matchingDate}
              onChange={e => edit({...input, matchingDate: e.target.value})}/></label>
            <label><span>Futures price</span><Numeric label="Futures price" value={input.futuresPrice}
              change={futuresPrice => edit({...input, futuresPrice})}/></label>
            <label><span>Repo (%)</span><Numeric label="Repo %" value={input.repoRate} percent
              change={repoRate => edit({...input, repoRate})}/></label>
          </div>
          <div className="table-wrap"><table className="data-table cn-input"><thead><tr>
            <th>Bond</th><th>Accrual start</th><th>Maturity</th><th>Coupon %</th><th>Payments</th><th>Clean</th><th/>
          </tr></thead><tbody>{input.basket.map((b,i) => <tr key={i}>
            <td><input aria-label={'Bond ' + (i+1)} required type="text" value={b.id}
              onChange={e => update(i,{id:e.target.value})}/></td>
            <td><input aria-label={'Accrual start ' + (i+1)} type="date" required value={b.issueDate}
              onChange={e => update(i,{issueDate:e.target.value})}/></td>
            <td><input aria-label={'Maturity ' + (i+1)} type="date" required value={b.maturity}
              onChange={e => update(i,{maturity:e.target.value})}/></td>
            <td><Numeric label={'Coupon % ' + (i+1)} percent value={b.coupon} change={coupon => update(i,{coupon})}/></td>
            <td><select aria-label={'Frequency ' + (i+1)} value={b.frequency}
              onChange={e => update(i,{frequency:Number(e.target.value)})}>
              <option value={1}>Annual</option><option value={2}>Semiannual</option></select></td>
            <td><Numeric label={'Clean price ' + (i+1)} value={b.cleanPrice}
              change={cleanPrice => update(i,{cleanPrice})}/></td>
            <td><button className="preset-chip" type="button" aria-label={'Remove bond ' + (i+1)}
              disabled={input.basket.length === 1}
              onClick={() => edit({...input, basket:input.basket.filter((_,j) => j !== i)})}>×</button></td>
          </tr>)}</tbody></table></div>
          <div className="cn-actions">
            <button className="preset-chip" type="button" onClick={() => edit({...input,
              basket:[...input.basket,{...input.basket[input.basket.length-1],id:''}]})}>+ Add bond</button>
            <span className="muted">Illustrative prices · Delivery month follows matching date · Simple ACT/365 repo</span>
            <button className="primary-btn">Rank basket</button>
          </div>
        </>}
      </fieldset>
    </form>
    {error && <div className="error-banner" role="alert">{error}</div>}
    {report ? <FuturesResults report={report}/> : <div className="panel muted">
      {busy ? 'Pricing…' : 'Rank the edited basket to refresh delivery costs.'}</div>}
  </div>;
}

function FuturesResults({ report: r }: { report: FuturesReport }) {
  return <>
    <div className="cn-metrics">
      <Metric label="CTD · highest IRR" value={r.ctd ?? '—'}/>
      <Metric label="Lowest net basis" value={r.lowestNetBasis ?? '—'}/>
      <Metric label="Payment day" value={r.paymentDate}/>
      <Metric label="Financing days" value={String(r.financingDays)}/>
    </div>
    <section className="panel">
      <div className="panel-title-row"><h3>Delivery ranking</h3>
        <span className="pill">¥{r.face.toLocaleString('en-US')} face</span></div>
      {r.deliveries.length ? <>
        <div className="table-wrap"><table className="data-table mono"><thead><tr>
          <th>Bond</th><th>Implied repo</th><th>Net basis</th><th>Gross basis</th><th>Carry</th>
          <th>Factor</th><th>Fair futures</th><th>Invoice · CNY / lot</th>
        </tr></thead><tbody>{r.deliveries.map(d => <tr key={d.id} className={d.id === r.ctd ? 'emerald' : ''}>
          <td>{d.id}</td><td>{pct(d.impliedRepo)}</td><td>{number(d.netBasis)}</td>
          <td>{number(d.grossBasis)}</td><td>{number(d.carry)}</td><td>{number(d.conversionFactor)}</td>
          <td>{number(d.fairFutures)}</td><td>{d.contractInvoiceCny.toLocaleString('en-US',{minimumFractionDigits:2})}</td>
        </tr>)}</tbody></table></div>
        <details><summary>Cash flows per ¥100</summary>
          <div className="table-wrap"><table className="data-table mono"><thead><tr>
            <th>Bond</th><th>Accrued at spot</th><th>Dirty</th><th>Coupons</th><th>Accrued at payment</th><th>Invoice</th>
          </tr></thead><tbody>{r.deliveries.map(d => <tr key={d.id}><td>{d.id}</td>
            <td>{d.accruedSpot.toFixed(7)}</td><td>{number(d.dirtyPrice)}</td><td>{number(d.couponIncome)}</td>
            <td>{d.accruedDelivery.toFixed(7)}</td><td>{d.invoice.toFixed(7)}</td></tr>)}</tbody></table></div>
        </details>
      </> : <p>No eligible bonds in this basket.</p>}
      {r.excluded.map(b => <p key={b.id}>Excluded {b.id} · {b.reason}</p>)}
      <p className="muted">Last trade {r.lastTradingDay} · Delivery ends {r.deliveryEnd} · Exchange calendar proxy through {r.holidaysThrough}. Check official eligible lists and dates.</p>
    </section>
  </>;
}

export default function ChinaWorkbench({mode}: {mode: 'curves' | 'futures'}) {
  return mode === 'curves' ? <Curves/> : <Futures/>;
}
