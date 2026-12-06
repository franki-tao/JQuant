import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  NdfPair,
  NdfPreset,
  NdfRequest,
  NdfResponse,
  NdfSettlementRow,
  NdfSide,
  OisBootstrapRequest,
} from '../types/api';

const TENORS = ['1W', '1M', '2M', '3M', '6M', '9M', '1Y', '2Y'];

const DEFAULT_USD_NOTIONAL = 10_000_000;

interface PairUiConvention {
  pair: NdfPair;
  quoteConvention: string;
  quoteCurrency: string;
  quoteLabel: string;
  pipScale: number;
  displayDecimals: number;
  demoFxSpot: number;
  demoContractedNdf: number;
  demoMarketNdf: number;
  holidayCaveat: string;
  fixSourceLabel: string;
}

const PAIR_CONVENTIONS: PairUiConvention[] = [
  {
    pair: 'USD/CNY',
    quoteConvention: 'CNY_PER_USD',
    quoteCurrency: 'CNY',
    quoteLabel: 'CNY per USD',
    pipScale: 10_000,
    displayDecimals: 4,
    demoFxSpot: 7.25,
    demoContractedNdf: 7.25,
    demoMarketNdf: 7.26,
    holidayCaveat:
      'China SSE/IB holiday tables in the library currently end in 2025, so 2026–2027 variable holidays (including Spring Festival) may be incomplete.',
    fixSourceLabel: 'CFETS',
  },
  {
    pair: 'USD/KRW',
    quoteConvention: 'KRW_PER_USD',
    quoteCurrency: 'KRW',
    quoteLabel: 'KRW per USD',
    pipScale: 100,
    displayDecimals: 2,
    demoFxSpot: 1350,
    demoContractedNdf: 1350,
    demoMarketNdf: 1351,
    holidayCaveat: '',
    fixSourceLabel: 'KFTC',
  },
  {
    pair: 'USD/TWD',
    quoteConvention: 'TWD_PER_USD',
    quoteCurrency: 'TWD',
    quoteLabel: 'TWD per USD',
    pipScale: 1_000,
    displayDecimals: 3,
    demoFxSpot: 32,
    demoContractedNdf: 32,
    demoMarketNdf: 32.1,
    holidayCaveat:
      'Taiwan TSEC variable-holiday tables in the library currently end in 2026, so 2027 lunar festivals may be incomplete.',
    fixSourceLabel: 'TAIFX',
  },
  {
    pair: 'USD/BRL',
    quoteConvention: 'BRL_PER_USD',
    quoteCurrency: 'BRL',
    quoteLabel: 'BRL per USD',
    pipScale: 10_000,
    displayDecimals: 4,
    demoFxSpot: 5.25,
    demoContractedNdf: 5.25,
    demoMarketNdf: 5.26,
    holidayCaveat: '',
    fixSourceLabel: 'PTAX',
  },
];

const conventionFor = (pair: NdfPair): PairUiConvention =>
  PAIR_CONVENTIONS.find((item) => item.pair === pair) ?? PAIR_CONVENTIONS[0];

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

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtFx = (n: number, decimals: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
  });

const fmtSignedPips = (n: number) => `${n >= 0 ? '+' : ''}${n.toFixed(1)}`;

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

const formatOutrightText = (value: number, decimals: number) =>
  value.toFixed(decimals);

const pointsFrom = (
  outright: number | null,
  spot: number | null,
  pipScale: number
): number | null => {
  if (outright == null || spot == null) return null;
  return (outright - spot) * pipScale;
};

interface NdfForm {
  pair: NdfPair;
  fxSpotText: string;
  contractedNdfText: string;
  marketNdfText: string;
  usdNotional: number;
  side: NdfSide;
  tenor: string;
}

const defaultForm = (): NdfForm => {
  const cny = conventionFor('USD/CNY');
  return {
    pair: 'USD/CNY',
    fxSpotText: formatOutrightText(cny.demoFxSpot, cny.displayDecimals),
    contractedNdfText: formatOutrightText(
      cny.demoContractedNdf,
      cny.displayDecimals
    ),
    marketNdfText: formatOutrightText(cny.demoMarketNdf, cny.displayDecimals),
    usdNotional: DEFAULT_USD_NOTIONAL,
    side: 'BUY_USD',
    tenor: '3M',
  };
};

interface NdfWorkbenchProps {
  /**
   * USD SOFR session curve from Yield Curves. This tab never bootstraps,
   * never requires EUR, and never falls back to a flat discount curve.
   */
  sharedUsdCurve: OisBootstrapRequest | null;
}

const SettlementTable: React.FC<{
  rows: NdfSettlementRow[];
  valueDate: string;
  displayDecimals: number;
}> = ({ rows, valueDate, displayDecimals }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Cash Settlement</h3>
      <span className="muted mono">{valueDate}</span>
    </div>
    <div className="table-wrap">
      <table className="data-table fx-forward-delivery-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Fixing Date</th>
            <th>Value Date</th>
            <th className="num">Contracted</th>
            <th className="num">Market Mark</th>
            <th className="num">Settlement (USD)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={`ndf-settlement-${row.index}`}>
              <td className="mono muted">{row.index}</td>
              <td className="mono">{row.fixingDate}</td>
              <td className="mono">{row.valueDate}</td>
              <td className="num mono">
                {fmtFx(row.contractedNdf, displayDecimals)}
              </td>
              <td className="num mono">
                {fmtFx(row.marketNdf, displayDecimals)}
              </td>
              <td className="num mono">{fmtMoney(row.settlementAmountUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      One USD cash settlement at the value date. The amount is undiscounted;
      the headline NPV discounts it on the USD SOFR session curve.
    </p>
  </div>
);

export const NdfWorkbench: React.FC<NdfWorkbenchProps> = ({
  sharedUsdCurve,
}) => {
  const [presets, setPresets] = useState<NdfPreset[]>([]);
  const [form, setForm] = useState<NdfForm>(defaultForm);
  const [result, setResult] = useState<NdfResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  const activeConvention = conventionFor(form.pair);

  /**
   * Builds the single POST body. Returns null while the USD SOFR session,
   * FX spot, contracted/market NDF, notional or tenor are incomplete. The
   * value date is omitted on purpose: the service locks spot to T+2 and
   * applies spot + tenor. EUR is never part of this payload.
   */
  const buildPayload = (
    ticket: NdfForm,
    usdCurve: OisBootstrapRequest | null
  ): NdfRequest | null => {
    if (!usdCurve || !isUsdSofrCurve(usdCurve)) return null;
    if (!Number.isFinite(ticket.usdNotional) || ticket.usdNotional <= 0) {
      return null;
    }
    if (!TENORS.includes(ticket.tenor)) return null;

    const fxSpot = parsePositive(ticket.fxSpotText);
    const contractedNdf = parsePositive(ticket.contractedNdfText);
    const marketNdf = parsePositive(ticket.marketNdfText);
    if (fxSpot == null || contractedNdf == null || marketNdf == null) {
      return null;
    }

    const convention = conventionFor(ticket.pair);
    return {
      evaluationDate: usdCurve.evaluationDate,
      usdCurve,
      pair: ticket.pair,
      settlementCurrency: 'USD',
      quoteConvention: convention.quoteConvention,
      fxSpot,
      contractedNdf,
      marketNdf,
      side: ticket.side,
      usdNotional: ticket.usdNotional,
      tenor: ticket.tenor,
      fixingLagDays: 2,
    };
  };

  const runAnalysis = async (payload: NdfRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeNdf(payload);
      setResult(res);
    } catch (e) {
      setResult(null);
      setError(e instanceof Error ? e.message : 'Calculation failed');
    } finally {
      setLoading(false);
    }
  };

  const analyzeCurrent = () => {
    const payload = buildPayload(form, sharedUsdCurve);
    if (!payload) return;
    void runAnalysis(payload);
  };

  useEffect(() => {
    api.getNdfPresets().then(setPresets).catch(() => {});
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(defaultForm(), sharedUsdCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const selectSide = (next: NdfSide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  const selectTenor = (next: string) => {
    if (next === form.tenor) return;
    setForm((prev) => ({ ...prev, tenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * Pair selector loads that pair's illustrative demo marks, preserves the
   * user's side, clears the previous result, and never copies USD curve
   * pillars.
   */
  const selectPair = (next: NdfPair) => {
    if (next === form.pair) return;
    const convention = conventionFor(next);
    setForm((prev) => ({
      ...prev,
      pair: next,
      fxSpotText: formatOutrightText(
        convention.demoFxSpot,
        convention.displayDecimals
      ),
      contractedNdfText: formatOutrightText(
        convention.demoContractedNdf,
        convention.displayDecimals
      ),
      marketNdfText: formatOutrightText(
        convention.demoMarketNdf,
        convention.displayDecimals
      ),
      usdNotional: DEFAULT_USD_NOTIONAL,
      tenor: '3M',
      side: prev.side,
    }));
    setResult(null);
    setError(null);
  };

  /**
   * Applying a preset selects that pair and loads marks / notional / tenor.
   * Keeps the user's side. Never copies USD pillars.
   */
  const applyPreset = (preset: NdfPreset) => {
    const request = preset.request;
    const pairRaw = (request.pair ?? 'USD/CNY').toUpperCase();
    const pair = (
      PAIR_CONVENTIONS.some((item) => item.pair === pairRaw)
        ? pairRaw
        : 'USD/CNY'
    ) as NdfPair;
    const convention = conventionFor(pair);
    const fxSpot =
      request.fxSpot != null &&
      Number.isFinite(request.fxSpot) &&
      request.fxSpot > 0
        ? request.fxSpot
        : convention.demoFxSpot;
    const contractedNdf =
      request.contractedNdf != null &&
      Number.isFinite(request.contractedNdf) &&
      request.contractedNdf > 0
        ? request.contractedNdf
        : convention.demoContractedNdf;
    const marketNdf =
      request.marketNdf != null &&
      Number.isFinite(request.marketNdf) &&
      request.marketNdf > 0
        ? request.marketNdf
        : convention.demoMarketNdf;
    const usdNotional =
      request.usdNotional != null &&
      Number.isFinite(request.usdNotional) &&
      request.usdNotional > 0
        ? request.usdNotional
        : DEFAULT_USD_NOTIONAL;

    setForm((prev) => ({
      ...prev,
      pair,
      fxSpotText: formatOutrightText(fxSpot, convention.displayDecimals),
      contractedNdfText: formatOutrightText(
        contractedNdf,
        convention.displayDecimals
      ),
      marketNdfText: formatOutrightText(marketNdf, convention.displayDecimals),
      usdNotional,
      tenor:
        request.tenor != null && TENORS.includes(request.tenor)
          ? request.tenor
          : prev.tenor,
      side: prev.side,
    }));
    setResult(null);
    setError(null);
  };

  const usdMissing = !sharedUsdCurve;
  const usdMismatch =
    sharedUsdCurve != null && !isUsdSofrCurve(sharedUsdCurve);
  const fxSpot = parsePositive(form.fxSpotText);
  const contractedNdf = parsePositive(form.contractedNdfText);
  const marketNdf = parsePositive(form.marketNdfText);
  const usdNotionalOk =
    Number.isFinite(form.usdNotional) && form.usdNotional > 0;
  const tenorOk = TENORS.includes(form.tenor);

  const canPrice =
    !usdMissing &&
    !usdMismatch &&
    fxSpot != null &&
    contractedNdf != null &&
    marketNdf != null &&
    usdNotionalOk &&
    tenorOk;

  const missingInputs = [
    fxSpot == null
      ? `a positive ${activeConvention.quoteLabel} FX spot`
      : null,
    contractedNdf == null ? 'a positive contracted NDF' : null,
    marketNdf == null ? 'a positive market NDF' : null,
    !usdNotionalOk ? 'a positive USD notional' : null,
    !tenorOk ? 'a supported tenor' : null,
  ].filter((item): item is string => item != null);

  const contractedPoints = pointsFrom(
    contractedNdf,
    fxSpot,
    activeConvention.pipScale
  );
  const marketPoints = pointsFrom(marketNdf, fxSpot, activeConvention.pipScale);

  const resultDecimals =
    result != null
      ? conventionFor(
          (PAIR_CONVENTIONS.some((item) => item.pair === result.pair)
            ? result.pair
            : form.pair) as NdfPair
        ).displayDecimals
      : activeConvention.displayDecimals;
  const resultPipScale = result?.pipScale ?? activeConvention.pipScale;
  const resultQuoteLabel =
    result != null
      ? conventionFor(
          (PAIR_CONVENTIONS.some((item) => item.pair === result.pair)
            ? result.pair
            : form.pair) as NdfPair
        ).quoteLabel
      : activeConvention.quoteLabel;
  const resultHolidayCaveat =
    result?.holidayCaveat && result.holidayCaveat.trim() !== ''
      ? result.holidayCaveat
      : activeConvention.holidayCaveat;
  const resultCalendar =
    result?.calendarName ??
    (form.pair === 'USD/CNY'
      ? 'US SOFR + China IB'
      : form.pair === 'USD/KRW'
        ? 'US SOFR + South-Korean settlement'
        : form.pair === 'USD/TWD'
          ? 'US SOFR + Taiwan TSEC'
          : 'US SOFR + Brazil settlement');

  const usdSummary = result?.usdCurve;
  const usdCurrency = usdSummary?.currency ?? 'USD';
  const usdIndex = usdSummary?.overnightIndex ?? 'SOFR';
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

  const titlePair = form.pair.replace('/', ' / ');
  const quoteCurrency = activeConvention.quoteCurrency;

  return (
    <div className="workbench-grid fx-forward-grid">
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>{titlePair} NDF</h2>
          <span className="pill">Cash settlement · T+2 spot</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR only</span>
          </div>
          {sharedUsdCurve && isUsdSofrCurve(sharedUsdCurve) ? (
            <p className="source-note">
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>{' '}
              · session · as of{' '}
              <span className="mono">{sharedUsdCurve.evaluationDate}</span> · used to
              discount the USD cash settlement. Attached from the last successful USD
              bootstrap in <strong>Yield Curves</strong>. EUR is not required on this
              ticket.
            </p>
          ) : (
            <p className="source-note warn">
              No USD SOFR session curve. Open <strong>Yield Curves</strong> and bootstrap
              the <span className="mono">USD SOFR</span> preset. This tab never falls back
              to a flat discount curve, and a missing EUR session does not block pricing.
            </p>
          )}
          {usdMismatch && sharedUsdCurve && (
            <p className="source-note warn">
              The USD slot holds{' '}
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>
              . NDF is locked to <span className="mono">USD SOFR</span>; pricing is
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
                  title={`${preset.description} · loads pair, spot, contracted, market, notional and tenor; keeps your side; does not copy USD quotes — attach USD SOFR on Yield Curves`}
                  aria-label={`${preset.name}: ${preset.description}`}
                  onClick={() => applyPreset(preset)}
                >
                  {preset.name}
                </button>
              ))}
            </div>
            <p className="form-note source-footnote">
              Demo spot and NDF outrights are illustrative and not{' '}
              {activeConvention.fixSourceLabel} or any live fix.
              {activeConvention.holidayCaveat
                ? ` ${activeConvention.holidayCaveat}`
                : ''}
            </p>
          </>
        )}

        <form
          className="param-form"
          onSubmit={(event) => {
            event.preventDefault();
            analyzeCurrent();
          }}
        >
          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Pair &amp; convention</span>
              <span className="pill">{activeConvention.quoteLabel}</span>
            </div>
            <div className="field-grid-2">
              <label>
                Pair
                <select
                  value={form.pair}
                  onChange={(e) => selectPair(e.target.value as NdfPair)}
                >
                  {PAIR_CONVENTIONS.map((item) => (
                    <option key={item.pair} value={item.pair}>
                      {item.pair}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Quote
                <input
                  className="fx-forward-locked-input"
                  value={activeConvention.quoteLabel}
                  readOnly
                />
              </label>
            </div>
            <p className="source-note">
              Quotation is <strong>{activeConvention.quoteLabel}</strong>. Settlement
              currency is USD cash. Changing the pair loads that pair&apos;s illustrative
              demo marks and clears the previous result; it does not copy curve pillars.
            </p>
          </div>

          <div className="field-grid-2">
            <label>
              FX spot ({activeConvention.quoteLabel})
              <input
                type="number"
                step="any"
                value={form.fxSpotText}
                onChange={(e) =>
                  setForm((prev) => ({ ...prev, fxSpotText: e.target.value }))
                }
              />
            </label>
            <label>
              USD notional
              <input
                type="number"
                step="any"
                value={form.usdNotional}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    usdNotional: Number(e.target.value),
                  }))
                }
              />
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              Contracted NDF
              <input
                type="number"
                step="any"
                value={form.contractedNdfText}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    contractedNdfText: e.target.value,
                  }))
                }
              />
            </label>
            <label>
              Market NDF
              <input
                type="number"
                step="any"
                value={form.marketNdfText}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    marketNdfText: e.target.value,
                  }))
                }
              />
            </label>
          </div>

          <div className="analytics-strip fx-swap-derived">
            <div className="analytics-cell">
              <span className="metric-k">Contracted points</span>
              <span className="metric-v mono">
                {contractedPoints != null
                  ? `${fmtSignedPips(contractedPoints)} pips`
                  : '—'}
              </span>
            </div>
            <div className="analytics-cell">
              <span className="metric-k">Market points</span>
              <span className="metric-v mono">
                {marketPoints != null ? `${fmtSignedPips(marketPoints)} pips` : '—'}
              </span>
            </div>
            <div className="analytics-cell">
              <span className="metric-k">Pip scale</span>
              <span className="metric-v mono">
                × {activeConvention.pipScale.toLocaleString('en-US')}
              </span>
            </div>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Tenor</span>
              <span className="pill">Spot + tenor · MF</span>
            </div>
            <div className="segmented cols-4">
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
              <span className="pill">USD versus {quoteCurrency}</span>
            </div>
            <div className="segmented cols-2 fx-forward-side">
              <button
                type="button"
                className={form.side === 'BUY_USD' ? 'active' : ''}
                onClick={() => selectSide('BUY_USD')}
              >
                Buy USD / sell {quoteCurrency}
              </button>
              <button
                type="button"
                className={form.side === 'SELL_USD' ? 'active' : ''}
                onClick={() => selectSide('SELL_USD')}
              >
                Sell USD / buy {quoteCurrency}
              </button>
            </div>
            <p className="source-note">
              Default: buy USD / sell {quoteCurrency} (s = +1). Changing the side clears
              the previous result.
            </p>
          </div>

          <button type="submit" className="primary-btn" disabled={loading || !canPrice}>
            {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze NDF'}
          </button>
        </form>

        {usdMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a USD SOFR curve is bootstrapped in the
            Yield Curves tab. There is no silent flat-discount fallback. EUR is not
            required.
          </p>
        )}

        {!usdMissing && usdMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-USD SOFR session curve. The service
            would reject this pair with HTTP 400.
          </p>
        )}

        {!usdMissing && !usdMismatch && missingInputs.length > 0 && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the ticket is complete:{' '}
            {missingInputs.join(', ')}.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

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
                <span className="prov-label">Source</span>
                <span className="prov-value">{usdSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">FX quote</span>
                <span className="prov-value mono">
                  {resultQuoteLabel}{' '}
                  {fxSpot != null
                    ? fmtFx(result?.fxSpot ?? fxSpot, resultDecimals)
                    : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Settlement</span>
                <span className="prov-value mono">USD cash</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Spot date</span>
                <span className="prov-value mono">{result?.spotDate ?? '—'}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Fixing date</span>
                <span className="prov-value mono">{result?.fixingDate ?? '—'}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Value date</span>
                <span className="prov-value mono">{result?.valueDate ?? '—'}</span>
              </div>
            </div>
          </>
        )}

        {!result && !loading && (
          <div className="panel empty-state">
            <div className="empty-kicker">NDF</div>
            <h3>Price a cash-settled {form.pair} NDF</h3>
            <p>
              Attach a USD SOFR session on Yield Curves, set spot / contracted / market
              NDF in <strong>{activeConvention.quoteLabel}</strong>, then Price &amp;
              Analyze. EUR is not required.
            </p>
            <p className="form-note source-footnote">
              {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}
            </p>
          </div>
        )}

        {result && (
          <>
            <div className="bond-metrics-primary fx-forward-metrics">
              <div className="metric-tile">
                <div className="metric-label">NPV (USD)</div>
                <div className="metric-value mono">{fmtMoney(result.npvUsd)}</div>
                <div className="metric-note">
                  cash settlement discounted on the value date
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Market Points</div>
                <div
                  className={`metric-value mono ${
                    result.marketPoints >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtSignedPips(result.marketPoints)}
                </div>
                <div className="metric-note">
                  signed pips · (market − spot) ×{' '}
                  {resultPipScale.toLocaleString('en-US')}
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Contracted / Market</div>
                <div className="metric-value mono">
                  {fmtFx(result.contractedNdf, resultDecimals)} /{' '}
                  {fmtFx(result.marketNdf, resultDecimals)}
                </div>
                <div className="metric-note">
                  {result.sideLabel} · {resultQuoteLabel}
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
                  <span className="metric-note">
                    market NDF × 1.01 · contracted held · USD book NPV
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">IR01 · per 1bp</span>
                  <span className="metric-v mono">{fmtMoney(result.ir01)}</span>
                  <span className="metric-note">parallel USD discounting bump</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">USD DF</span>
                  <span className="metric-v mono">
                    {result.usdDiscountFactor.toFixed(6)}
                  </span>
                  <span className="metric-note">discount factor on the value date</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v fx-swap-engine-value">{result.engine}</span>
                  <span className="metric-note">
                    USD cash settlement · no physical exchange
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
                  <span className="metric-k">Side</span>
                  <span className="metric-v fx-forward-side-value">
                    {result.sideLabel}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">USD notional</span>
                  <span className="metric-v mono">{fmtMoney(result.usdNotional)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Settlement (undisc.)</span>
                  <span className="metric-v mono">
                    {fmtMoney(result.undiscountedSettlementUsd)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Contracted points</span>
                  <span className="metric-v mono">
                    {fmtSignedPips(result.contractedPoints)} pips
                  </span>
                </div>
              </div>

              <p className="form-note note-line">
                {result.sideLabel} · contracted{' '}
                <span className="mono">
                  {fmtFx(result.contractedNdf, resultDecimals)}
                </span>{' '}
                · market{' '}
                <span className="mono">
                  {fmtFx(result.marketNdf, resultDecimals)}
                </span>{' '}
                · points{' '}
                <span className="mono">
                  {fmtSignedPips(result.marketPoints)} pips
                </span>{' '}
                · {resultQuoteLabel}. NPV discounts the USD cash settlement on the value
                date.
              </p>
            </div>

            <SettlementTable
              rows={result.settlements}
              valueDate={result.valueDate}
              displayDecimals={resultDecimals}
            />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">
                No live FX feed: the {fmtFx(result.fxSpot, resultDecimals)}{' '}
                {resultQuoteLabel} spot,{' '}
                {fmtFx(result.contractedNdf, resultDecimals)} contracted NDF and{' '}
                {fmtFx(result.marketNdf, resultDecimals)} market mark are demo ticket
                inputs, not {activeConvention.fixSourceLabel} or any live fix.
              </p>
              <p className="form-note source-footnote">
                Discounting uses the USD SOFR session only; EUR is not required. Spot is
                T+2 and value is spot + tenor on the joint {resultCalendar} calendar.
                {resultHolidayCaveat ? ` ${resultHolidayCaveat}` : ''}
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
