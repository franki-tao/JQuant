import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  FxSwapDeliveryRow,
  FxSwapPreset,
  FxSwapRequest,
  FxSwapResponse,
  FxSwapSide,
  OisBootstrapRequest,
} from '../types/api';

const TENORS = ['1W', '1M', '2M', '3M', '6M', '9M', '1Y', '2Y'];

const ESTR_TENORS = [
  '1M',
  '2M',
  '3M',
  '6M',
  '9M',
  '1Y',
  '18M',
  '2Y',
  '3Y',
  '4Y',
  '5Y',
  '7Y',
  '10Y',
  '12Y',
  '15Y',
  '20Y',
  '25Y',
  '30Y',
];

/**
 * Illustrative standalone ESTR OIS demo pillars, identical to the service's
 * `usd-eur-fx-swap-demo` preset and the Yield Curves `eur-estr` quotes.
 * These are editable demo levels, not a cross-currency implied discount
 * curve and not live market data.
 */
const DEMO_ESTR_RATES = [
  0.0205, 0.0204, 0.0202, 0.0198, 0.0195, 0.0194, 0.0196, 0.0199, 0.0208,
  0.0216, 0.0223, 0.0235, 0.0248, 0.0255, 0.0262, 0.0268, 0.0266, 0.0262,
];

const DEFAULT_FX_SPOT = 1.1;
const DEFAULT_FX_SPOT_TEXT = '1.10';
const DEFAULT_NEAR_OUTRIGHT = 1.1;
const DEFAULT_NEAR_OUTRIGHT_TEXT = '1.1000';
const DEFAULT_FAR_POINTS = 0;
const DEFAULT_FAR_POINTS_TEXT = '0';
const DEFAULT_EUR_NOTIONAL = 10_000_000;
const DEFAULT_SIDE: FxSwapSide = 'BUY_EUR_NEAR_SELL_EUR_FAR';

const rateToPercentText = (rate: number) =>
  String(Number((rate * 100).toFixed(6)));

const INTERP_LABEL: Record<string, string> = {
  LOG_LINEAR_DISCOUNT: 'LogLinear DF',
  CUBIC_SPLINE: 'Cubic spline',
  CONVEX_MONOTONE: 'Convex monotone',
};

const interpLabel = (interpolation: string) =>
  INTERP_LABEL[interpolation] ?? interpolation;

interface FxSwapPillarInput {
  tenor: string;
  /** Percent in the UI; sent as a decimal. */
  ratePctText: string;
}

const DEMO_ESTR_PILLARS: FxSwapPillarInput[] = ESTR_TENORS.map(
  (tenor, index) => ({
    tenor,
    ratePctText: rateToPercentText(DEMO_ESTR_RATES[index]),
  })
);

const parsePositive = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
};

const parseFiniteNumber = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : null;
};

/** ESTR demo rate in percent; the service accepts (-5%, 30%) as decimals. */
const pillarRateDecimal = (text: string): number | null => {
  const percent = parseFiniteNumber(text);
  if (percent == null || percent <= -5 || percent >= 30) return null;
  return percent / 100;
};

const pillarsValid = (pillars: FxSwapPillarInput[]): boolean =>
  pillars.length === ESTR_TENORS.length &&
  pillars.every(
    (pillar, index) =>
      pillar.tenor === ESTR_TENORS[index] &&
      pillarRateDecimal(pillar.ratePctText) != null
  );

const isUsdSofrCurve = (curve: OisBootstrapRequest): boolean =>
  curve.currency.trim().toUpperCase() === 'USD' &&
  curve.overnightIndex.trim().toUpperCase() === 'SOFR';

const fmtMoney = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

const fmtFx = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 4,
    maximumFractionDigits: 4,
  });

const fmtSignedPips = (n: number) => `${n >= 0 ? '+' : ''}${n.toFixed(1)}`;

const fmtNotionalInput = (n: number) =>
  Number.isFinite(n) && n > 0 ? String(Number(n.toFixed(2))) : '';

const curveSourceLabel = (reused: boolean) =>
  reused ? 'Cached snapshot' : 'Fresh bootstrap';

/** Human FX convention label; the raw API enum never reaches UI copy. */
const fxConventionLabel = (convention: string) =>
  convention === 'DOMESTIC_PER_FOREIGN' ? 'USD per EUR' : convention;

interface FxSwapForm {
  pillars: FxSwapPillarInput[];
  /** Required positive USD per EUR. Demo value only; never silently 1. */
  fxSpotText: string;
  /** Required positive near outright in USD per EUR. */
  nearOutrightText: string;
  /** Points-primary far input in signed EURUSD pips. */
  farPointsText: string;
  /** Derived when points-primary; the user-edited override when overridden. */
  farOutrightText: string;
  farOutrightOverridden: boolean;
  /** EUR source notional is the primary ticket size. */
  eurNotionalText: string;
  side: FxSwapSide;
  farTenor: string;
}

const defaultForm = (): FxSwapForm => ({
  pillars: DEMO_ESTR_PILLARS.map((pillar) => ({ ...pillar })),
  fxSpotText: DEFAULT_FX_SPOT_TEXT,
  nearOutrightText: DEFAULT_NEAR_OUTRIGHT_TEXT,
  farPointsText: DEFAULT_FAR_POINTS_TEXT,
  farOutrightText: DEFAULT_NEAR_OUTRIGHT_TEXT,
  farOutrightOverridden: false,
  eurNotionalText: fmtNotionalInput(DEFAULT_EUR_NOTIONAL),
  side: DEFAULT_SIDE,
  farTenor: '3M',
});

const derivedFarOutright = (
  nearOutright: number | null,
  farPoints: number | null
): number | null => {
  if (nearOutright == null || farPoints == null) return null;
  const far = nearOutright + farPoints / 10_000;
  return Number.isFinite(far) ? far : null;
};

interface FxSwapWorkbenchProps {
  /**
   * The exact OisBootstrapRequest of the last successful bootstrap on the
   * Yield Curves tab. The FX Swap tab never bootstraps and never falls back
   * to a flat discount curve or an FX of 1.
   */
  sharedCurve: OisBootstrapRequest | null;
}

const DeliveryTable: React.FC<{
  rows: FxSwapDeliveryRow[];
}> = ({ rows }) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>Delivery Schedule</h3>
      <span className="muted">Near + Far</span>
    </div>
    <div className="table-wrap">
      <table className="data-table fx-forward-delivery-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Leg</th>
            <th>Currency</th>
            <th>Direction</th>
            <th className="num">Notional</th>
            <th>Value Date</th>
            <th className="num">Discount Factor</th>
            <th className="num">PV (Ccy)</th>
            <th className="num">PV (USD)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={`fx-swap-delivery-${row.index}`}>
              <td className="mono muted">{row.index}</td>
              <td>
                <span
                  className={`badge ${
                    row.leg === 'NEAR' ? 'badge-cyan' : 'badge-emerald'
                  }`}
                >
                  {row.leg}
                </span>
              </td>
              <td className="mono">{row.currency}</td>
              <td>
                <span
                  className={`badge ${
                    row.direction === 'PAY' ? 'badge-amber' : 'badge-cyan'
                  }`}
                >
                  {row.direction}
                </span>
              </td>
              <td className="num mono">{fmtMoney(row.notional)}</td>
              <td className="mono">{row.valueDate}</td>
              <td className="num mono">{row.discountFactor.toFixed(6)}</td>
              <td className="num mono">{fmtMoney(row.presentValue)}</td>
              <td className="num mono">{fmtMoney(row.presentValueUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      Four deliveries: near EUR, near USD, far EUR and far USD. Notionals and
      present values are positive magnitudes; direction is PAY or RECEIVE for
      the selected ticket side. PV (USD) converts EUR PV at the request-local
      spot quote.
    </p>
  </div>
);

export const FxSwapWorkbench: React.FC<FxSwapWorkbenchProps> = ({
  sharedCurve,
}) => {
  const [presets, setPresets] = useState<FxSwapPreset[]>([]);
  const [form, setForm] = useState<FxSwapForm>(defaultForm);
  const [result, setResult] = useState<FxSwapResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null while the USD SOFR session
   * curve, the 18 EUR ESTR pillars, FX spot, near outright, EUR notional,
   * far input or far tenor are incomplete. Dates are omitted on purpose: the
   * service locks near = spot (T+2) and far = spot + far tenor.
   */
  const buildPayload = (
    ticket: FxSwapForm,
    curve: OisBootstrapRequest | null
  ): FxSwapRequest | null => {
    if (!curve || !isUsdSofrCurve(curve)) return null;
    if (!TENORS.includes(ticket.farTenor)) return null;
    if (!pillarsValid(ticket.pillars)) return null;

    const fxSpot = parsePositive(ticket.fxSpotText);
    const nearOutright = parsePositive(ticket.nearOutrightText);
    const eurNotional = parsePositive(ticket.eurNotionalText);
    if (fxSpot == null || nearOutright == null || eurNotional == null) {
      return null;
    }

    let farPoints: number | null = null;
    let farOutright: number | null = null;
    if (ticket.farOutrightOverridden) {
      farOutright = parsePositive(ticket.farOutrightText);
      if (farOutright == null) return null;
    } else {
      farPoints = parseFiniteNumber(ticket.farPointsText);
      if (farPoints == null) return null;
      const implied = derivedFarOutright(nearOutright, farPoints);
      if (implied == null || implied <= 0) return null;
    }

    const quotes: { tenor: string; rate: number }[] = [];
    for (const pillar of ticket.pillars) {
      const rate = pillarRateDecimal(pillar.ratePctText);
      if (rate == null) return null;
      quotes.push({ tenor: pillar.tenor, rate });
    }

    const payload: FxSwapRequest = {
      evaluationDate: curve.evaluationDate,
      usdCurve: curve,
      eurCurve: {
        evaluationDate: curve.evaluationDate,
        currency: 'EUR',
        overnightIndex: 'ESTR',
        interpolation: 'LOG_LINEAR_DISCOUNT',
        settlementDays: 2,
        quotes,
      },
      fxSpot,
      fxQuoteConvention: 'DOMESTIC_PER_FOREIGN',
      side: ticket.side,
      eurNotional,
      nearOutright,
      farTenor: ticket.farTenor,
    };
    if (ticket.farOutrightOverridden) {
      payload.farOutright = farOutright;
    } else {
      payload.farPoints = farPoints;
    }
    return payload;
  };

  const runAnalysis = async (payload: FxSwapRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeFxSwap(payload);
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
    api.getFxSwapPresets().then(setPresets).catch(() => {});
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

  const updatePillarRate = (index: number, value: string) => {
    setForm((prev) => ({
      ...prev,
      pillars: prev.pillars.map((pillar, i) =>
        i === index ? { ...pillar, ratePctText: value } : pillar
      ),
    }));
  };

  // Near outright and the points-primary far input stay linked: while the
  // user has not overridden the far outright, editing either recomputes the
  // derived far outright display.
  const updateNearOutright = (value: string) => {
    setForm((prev) => {
      const next = { ...prev, nearOutrightText: value };
      if (!prev.farOutrightOverridden) {
        const near = parsePositive(value);
        const points = parseFiniteNumber(prev.farPointsText);
        const far = derivedFarOutright(near, points);
        next.farOutrightText = far != null ? far.toFixed(4) : '';
      }
      return next;
    });
  };

  const updateFarPoints = (value: string) => {
    setForm((prev) => {
      const near = parsePositive(prev.nearOutrightText);
      const points = parseFiniteNumber(value);
      const far = derivedFarOutright(near, points);
      return {
        ...prev,
        farPointsText: value,
        farOutrightText: far != null ? far.toFixed(4) : '',
        farOutrightOverridden: false,
      };
    });
  };

  const updateFarOutright = (value: string) => {
    setForm((prev) => ({
      ...prev,
      farOutrightText: value,
      farOutrightOverridden: true,
    }));
  };

  const updateEurNotional = (value: string) => {
    setForm((prev) => ({ ...prev, eurNotionalText: value }));
  };

  // Side changes what the delivery rows mean, so a switch clears the old
  // result instead of relabelling it. It never fires a request.
  const selectSide = (next: FxSwapSide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  // A far-tenor change moves the far date, so the old result is cleared too.
  const selectFarTenor = (next: string) => {
    if (next === form.farTenor) return;
    setForm((prev) => ({ ...prev, farTenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * The demo preset loads EUR pillars, FX spot, near outright, far points,
   * EUR notional and far tenor only. It keeps the session curve and the
   * user's side, clears any far-outright override and never fires a request.
   */
  const applyPreset = (preset: FxSwapPreset) => {
    const request = preset.request;
    const fxSpot =
      request.fxSpot != null &&
      Number.isFinite(request.fxSpot) &&
      request.fxSpot > 0
        ? request.fxSpot
        : DEFAULT_FX_SPOT;
    const nearOutright =
      request.nearOutright != null &&
      Number.isFinite(request.nearOutright) &&
      request.nearOutright > 0
        ? request.nearOutright
        : DEFAULT_NEAR_OUTRIGHT;
    const eurNotional =
      request.eurNotional != null &&
      Number.isFinite(request.eurNotional) &&
      request.eurNotional > 0
        ? request.eurNotional
        : DEFAULT_EUR_NOTIONAL;
    const presetQuotes = request.eurCurve?.quotes ?? [];

    const explicitFar =
      request.farOutright != null &&
      Number.isFinite(request.farOutright) &&
      request.farOutright > 0
        ? request.farOutright
        : null;
    const presetPoints =
      request.farPoints != null && Number.isFinite(request.farPoints)
        ? request.farPoints
        : DEFAULT_FAR_POINTS;
    const farOutrightOverridden = explicitFar != null;
    const farOutright = explicitFar ?? nearOutright + presetPoints / 10_000;
    const farPoints = farOutrightOverridden
      ? (farOutright - nearOutright) * 10_000
      : presetPoints;

    setForm((prev) => ({
      ...prev,
      pillars: ESTR_TENORS.map((tenor) => {
        const quote = presetQuotes.find((q) => q.tenor === tenor);
        const existing = prev.pillars.find((p) => p.tenor === tenor);
        return {
          tenor,
          ratePctText:
            quote != null
              ? rateToPercentText(quote.rate)
              : existing?.ratePctText ?? '',
        };
      }),
      fxSpotText: fxSpot.toFixed(2),
      nearOutrightText: nearOutright.toFixed(4),
      farPointsText: String(farPoints),
      farOutrightText: farOutright.toFixed(4),
      farOutrightOverridden,
      eurNotionalText: fmtNotionalInput(eurNotional),
      farTenor:
        request.farTenor != null && TENORS.includes(request.farTenor)
          ? request.farTenor
          : prev.farTenor,
      // Keep the user's side. Applying the demo must not force the default.
      side: prev.side,
    }));
    setResult(null);
    setError(null);
  };

  const curveMissing = !sharedCurve;
  const curveMismatch = sharedCurve != null && !isUsdSofrCurve(sharedCurve);
  const pillarsOk = pillarsValid(form.pillars);
  const fxSpot = parsePositive(form.fxSpotText);
  const nearOutright = parsePositive(form.nearOutrightText);
  const eurNotional = parsePositive(form.eurNotionalText);
  const farTenorOk = TENORS.includes(form.farTenor);
  const farPointsDraft = parseFiniteNumber(form.farPointsText);
  const derivedFarDraft = derivedFarOutright(nearOutright, farPointsDraft);
  const explicitFarDraft = parsePositive(form.farOutrightText);
  const farOutrightEffective = form.farOutrightOverridden
    ? explicitFarDraft
    : derivedFarDraft;
  const farPointsEffective =
    form.farOutrightOverridden &&
    nearOutright != null &&
    explicitFarDraft != null
      ? (explicitFarDraft - nearOutright) * 10_000
      : farPointsDraft;
  const farInputOk = form.farOutrightOverridden
    ? explicitFarDraft != null
    : farPointsDraft != null &&
      derivedFarDraft != null &&
      derivedFarDraft > 0;

  const canPrice =
    !curveMissing &&
    !curveMismatch &&
    pillarsOk &&
    fxSpot != null &&
    nearOutright != null &&
    eurNotional != null &&
    farTenorOk &&
    farInputOk;

  const missingInputs = [
    !pillarsOk ? '18 valid EUR ESTR pillars' : null,
    fxSpot == null ? 'a positive USD per EUR FX spot' : null,
    nearOutright == null ? 'a positive USD per EUR near outright' : null,
    eurNotional == null ? 'a positive EUR notional' : null,
    !farInputOk
      ? 'finite far swap points implying a positive far outright, or a positive far outright override'
      : null,
    !farTenorOk ? 'a far tenor' : null,
  ].filter((item): item is string => item != null);

  const usdSummary = result?.usdCurve ?? null;
  const eurSummary = result?.eurCurve ?? null;
  const fxSummary = result?.fx ?? null;

  const usdCurrency =
    usdSummary?.currency ?? sharedCurve?.currency ?? 'USD';
  const usdIndex =
    usdSummary?.overnightIndex ?? sharedCurve?.overnightIndex ?? 'SOFR';
  const usdInterpolation =
    usdSummary?.interpolation ??
    sharedCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const usdAsOf =
    usdSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const usdCurveEnd = usdSummary?.curveEnd ?? '—';
  const usdSource = usdSummary
    ? curveSourceLabel(usdSummary.curveReused)
    : 'Not yet priced';

  const eurCurrency = eurSummary?.currency ?? 'EUR';
  const eurIndex = eurSummary?.overnightIndex ?? 'ESTR';
  const eurInterpolation =
    eurSummary?.interpolation ?? 'LOG_LINEAR_DISCOUNT';
  const eurAsOf =
    eurSummary?.evaluationDate ?? sharedCurve?.evaluationDate ?? '—';
  const eurCurveEnd = eurSummary?.curveEnd ?? '—';
  const eurSource = eurSummary
    ? curveSourceLabel(eurSummary.curveReused)
    : 'Not yet priced';

  const fxSpotDisplay = result?.fxSpot ?? fxSpot;
  const fxConvention = fxConventionLabel(
    result?.fxQuoteConvention ?? 'DOMESTIC_PER_FOREIGN'
  );
  const fxSource = fxSummary?.sourceCurrency ?? 'EUR';
  const fxTarget = fxSummary?.targetCurrency ?? 'USD';
  const fxSpotDate = result?.spotDate ?? '—';
  const fxNearDate = result?.nearDate ?? '—';
  const fxFarDate = result?.farDate ?? '—';

  const previewNearUsd =
    eurNotional != null && nearOutright != null
      ? eurNotional * nearOutright
      : null;
  const previewFarUsd =
    eurNotional != null && farOutrightEffective != null
      ? eurNotional * farOutrightEffective
      : null;

  return (
    <div className="workbench-grid fx-forward-grid fx-swap-grid">
      {/* Left: session USD SOFR, EUR ESTR demo pillars and swap terms */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>USD / EUR FX Swap</h2>
          <span className="pill">Spot-starting · Near + Far</span>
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
              to discount both USD delivery legs. Attached from the last successful
              bootstrap in <strong>Yield Curves</strong>.
            </p>
          ) : (
            <p className="source-note warn">
              No bootstrapped curve in this session. Open <strong>Yield Curves</strong> and
              bootstrap the <span className="mono">USD SOFR</span> preset. This tab never
              falls back to a flat discount curve or an FX of 1.
            </p>
          )}
          {curveMismatch && sharedCurve && (
            <p className="source-note warn">
              The attached curve is{' '}
              <span className="mono">
                {sharedCurve.currency} {sharedCurve.overnightIndex}
              </span>
              . FX Swap is locked to a <span className="mono">USD SOFR</span> session
              curve versus a <span className="mono">EUR ESTR</span> standalone demo.
              Switch the Yield Curves preset to USD SOFR; pricing is disabled.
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
                  title={`${preset.description} · loads demo EUR pillars, FX spot, near/far rates, EUR notional and far tenor; keeps your side`}
                  aria-label={`${preset.name}: ${preset.description}`}
                  onClick={() => applyPreset(preset)}
                >
                  {preset.name}
                </button>
              ))}
            </div>
            <p
              className="form-note preset-disclaimer"
              title={presets[0].description}
            >
              Loads demo EUR ESTR pillars, FX spot, near/far rates, EUR notional
              and far tenor. Keeps your side; quotes are illustrative, not live.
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
              <span className="source-label">Foreign EUR ESTR OIS (required)</span>
              <span className="pill">Standalone demo</span>
            </div>
            <p className="source-note">
              Editable EUR ESTR OIS quote grid in percent. This is a standalone ESTR OIS
              demo curve, <strong>not</strong> a cross-currency implied discount curve.
              It is not live market data.
            </p>
            <div className="quote-table-wrap fx-forward-pillar-wrap">
              <table className="data-table quote-table">
                <thead>
                  <tr>
                    <th>Tenor</th>
                    <th>ESTR OIS %</th>
                  </tr>
                </thead>
                <tbody>
                  {form.pillars.map((pillar, index) => (
                    <tr key={pillar.tenor}>
                      <td className="mono">{pillar.tenor}</td>
                      <td>
                        <input
                          type="number"
                          step="0.0001"
                          value={pillar.ratePctText}
                          onChange={(e) =>
                            updatePillarRate(index, e.target.value)
                          }
                          aria-label={`${pillar.tenor} ESTR OIS rate percent`}
                        />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <p className="source-note source-footnote">
              Blank or out-of-range pillars disable pricing. The EUR curve always uses
              the session as-of date and the service's joint schedule.
            </p>
          </div>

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
              <span>Near Date (locked)</span>
              <input
                type="text"
                className="fx-forward-locked-input"
                value="Spot (T+2)"
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Far Date (locked)</span>
              <input
                type="text"
                className="fx-forward-locked-input"
                value="Spot + tenor"
                title="Spot + far tenor, Modified Following on the joint US SOFR / TARGET calendar"
                disabled
                readOnly
              />
            </label>
          </div>

          <p className="form-note source-footnote">
            Evaluation is locked to the session curve as-of. The near leg is the rolled
            T+2 spot date; the far leg is spot + far tenor, Modified Following on the
            joint US SOFR / TARGET calendar. There is no free date picker; the POST omits
            both dates.
          </p>

          <div className="field-grid-2">
            <label>
              <span>Far Tenor</span>
              <select
                value={form.farTenor}
                onChange={(e) => selectFarTenor(e.target.value)}
              >
                {TENORS.map((tenor) => (
                  <option key={tenor} value={tenor}>
                    {tenor}
                  </option>
                ))}
              </select>
            </label>
            <label>
              <span>FX Spot (USD per EUR, required)</span>
              <input
                type="number"
                step="0.0001"
                min={0}
                value={form.fxSpotText}
                onChange={(e) =>
                  setForm((prev) => ({ ...prev, fxSpotText: e.target.value }))
                }
              />
            </label>
          </div>

          <div className="field-grid-2">
            <label>
              <span>Near Outright (USD per EUR, required)</span>
              <input
                type="number"
                step="0.0001"
                min={0}
                value={form.nearOutrightText}
                onChange={(e) => updateNearOutright(e.target.value)}
              />
            </label>
            <label>
              <span>Far Swap Points (EURUSD pips, primary)</span>
              <input
                type="number"
                step="0.1"
                value={form.farPointsText}
                onChange={(e) => updateFarPoints(e.target.value)}
              />
            </label>
          </div>

          <label>
            <span>
              Far Outright (USD per EUR, {form.farOutrightOverridden
                ? 'explicit override'
                : 'derived'})
            </span>
            <input
              type="number"
              step="0.0001"
              min={0}
              value={form.farOutrightText}
              onChange={(e) => updateFarOutright(e.target.value)}
            />
          </label>

          <div className="analytics-strip fx-swap-derived">
            <div className="analytics-cell">
              <span className="metric-k">Far Outright</span>
              <span className="metric-v mono">
                {farOutrightEffective != null
                  ? fmtFx(farOutrightEffective)
                  : '—'}
              </span>
            </div>
            <div className="analytics-cell">
              <span className="metric-k">Derived Swap Points</span>
              <span className="metric-v mono">
                {farPointsEffective != null
                  ? `${fmtSignedPips(farPointsEffective)} pips`
                  : '—'}
              </span>
            </div>
            <div className="analytics-cell">
              <span className="metric-k">Far Input</span>
              <span className="metric-v fx-forward-side-value">
                {form.farOutrightOverridden
                  ? 'Explicit outright wins'
                  : 'Points-primary; outright derived'}
              </span>
            </div>
          </div>

          <p className="form-note source-footnote">
            Points-primary: the far outright is near + points / 10,000 (EURUSD pip =
            0.0001). Editing the far outright explicitly overrides points; editing points
            clears the override. The default far points are 0, so the demo far outright
            equals the near outright.
          </p>

          <label>
            <span>EUR Notional (primary, source currency)</span>
            <input
              type="number"
              step="1000000"
              min={1}
              value={form.eurNotionalText}
              onChange={(e) => updateEurNotional(e.target.value)}
            />
          </label>

          <div className="analytics-strip fx-swap-derived">
            <div className="analytics-cell">
              <span className="metric-k">EUR Notional</span>
              <span className="metric-v mono">
                {eurNotional != null ? fmtMoney(eurNotional) : '—'}
              </span>
            </div>
            <div className="analytics-cell">
              <span className="metric-k">Near USD (derived)</span>
              <span className="metric-v mono">
                {previewNearUsd != null ? fmtMoney(previewNearUsd) : '—'}
              </span>
            </div>
            <div className="analytics-cell">
              <span className="metric-k">Far USD (derived)</span>
              <span className="metric-v mono">
                {previewFarUsd != null ? fmtMoney(previewFarUsd) : '—'}
              </span>
            </div>
          </div>

          <p className="source-note">
            EUR is the primary source notional (demo default 10,000,000). Near USD =
            EUR × near outright and far USD = EUR × far outright are derived ticket
            amounts, not separate inputs. Blank or non-positive values disable pricing;
            there is no silent FX = 1 fallback.
          </p>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">Near versus far</span>
            </div>
            <div className="segmented cols-2 fx-forward-side fx-swap-side">
              <button
                type="button"
                className={
                  form.side === 'BUY_EUR_NEAR_SELL_EUR_FAR' ? 'active' : ''
                }
                onClick={() => selectSide('BUY_EUR_NEAR_SELL_EUR_FAR')}
              >
                Buy EUR near / Sell EUR far
              </button>
              <button
                type="button"
                className={
                  form.side === 'SELL_EUR_NEAR_BUY_EUR_FAR' ? 'active' : ''
                }
                onClick={() => selectSide('SELL_EUR_NEAR_BUY_EUR_FAR')}
              >
                Sell EUR near / Buy EUR far
              </button>
            </div>
            <p className="source-note">
              Default: buy EUR near / sell EUR far (receive EUR near, pay EUR far).
              Changing the side clears the previous result.
            </p>
          </div>

          <div className="fx-swap-action-bar">
            <button
              type="submit"
              className={`primary-btn${loading ? ' is-loading' : ''}`}
              disabled={loading || !canPrice}
              aria-busy={loading}
            >
              {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze FX Swap'}
            </button>
          </div>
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
            would reject this pair with HTTP 400.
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

      {/* Right: provenance, hero metrics, book NPV, deliveries */}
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
                <span className="prov-label">EUR OIS</span>
                <span className="prov-value mono">
                  {eurCurrency} · {eurIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">{interpLabel(eurInterpolation)}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{eurAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{eurCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{eurSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">FX quote</span>
                <span className="prov-value mono">
                  USD per EUR{' '}
                  {fxSpotDisplay != null ? fmtFx(fxSpotDisplay) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Source → target</span>
                <span className="prov-value mono">
                  {fxSource} → {fxTarget}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Spot date</span>
                <span className="prov-value mono">{fxSpotDate}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Near / Far</span>
                <span className="prov-value mono">
                  {fxNearDate} / {fxFarDate}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">FX convention</span>
                <span className="prov-value mono">{fxConvention}</span>
              </div>
            </div>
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
              The EUR ESTR curve stays a separate standalone demo OIS curve. There is no
              flat-discount, flat-foreign-curve or FX = 1 fallback.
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
              The EUR curve is an editable standalone ESTR OIS demo. FX spot, near
              outright, far points/outright and pillars are ticket inputs, never live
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
                  ? 'The USD SOFR session curve and the EUR ESTR demo ticket are valid; the request is in flight.'
                  : 'The ticket is valid. One POST sends the session USD SOFR curve, the editable EUR ESTR demo curve, FX spot, the near outright, the points-primary far input and the far tenor.'}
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
                  {result.sideLabel} · book total, near + far
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair Swap Points</div>
                <div
                  className={`metric-value mono ${
                    result.fairSwapPoints >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtSignedPips(result.fairSwapPoints)}
                </div>
                <div className="metric-note">
                  signed EURUSD pips · (fair far − fair near) × 10,000
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Contracted Swap Points</div>
                <div
                  className={`metric-value mono ${
                    result.contractedSwapPoints >= 0 ? 'emerald' : 'amber'
                  }`}
                >
                  {fmtSignedPips(result.contractedSwapPoints)}
                </div>
                <div className="metric-note">
                  ticket far − near · {result.farTenor} far tenor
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
                  <span className="metric-note">spot × 1.01 · USD book NPV</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">NPV (EUR)</span>
                  <span className="metric-v mono">{fmtMoney(result.npvEur)}</span>
                  <span className="metric-note">
                    source-currency total · not the hero book NPV
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Near PV (USD)</span>
                  <span className="metric-v mono">{fmtMoney(result.nearPvUsd)}</span>
                  <span className="metric-note">
                    near leg · spot date {result.nearDate}
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Far PV (USD)</span>
                  <span className="metric-v mono">{fmtMoney(result.farPvUsd)}</span>
                  <span className="metric-note">
                    far leg · {result.farTenor} · {result.farDate}
                  </span>
                </div>
                <div className="risk-cell quiet">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v fx-swap-engine-value">
                    {result.engine}
                  </span>
                  <span className="metric-note">
                    two official FxForwards · {result.elapsedMs.toFixed(1)} ms
                  </span>
                </div>
              </div>

              <div className="analytics-strip fx-forward-analytics fx-swap-result-analytics">
                <div className="analytics-cell">
                  <span className="metric-k">Spot Date</span>
                  <span className="metric-v mono">{result.spotDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Near Date</span>
                  <span className="metric-v mono">{result.nearDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Far Date</span>
                  <span className="metric-v mono">{result.farDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Far Tenor</span>
                  <span className="metric-v mono">{result.farTenor}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Ticket Side</span>
                  <span className="metric-v fx-forward-side-value fx-swap-side-value">
                    {result.sideLabel}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Notionals</span>
                  <span className="metric-v mono fx-forward-notional-pair">
                    EUR {fmtMoney(result.eurNotional)} · near USD{' '}
                    {fmtMoney(result.nearUsdNotional)} · far USD{' '}
                    {fmtMoney(result.farUsdNotional)}
                  </span>
                </div>
              </div>

              <p className="form-note note-line">
                {result.sideLabel} · NPV (USD) is the book value and NPV (EUR) the
                source-currency total. Near PV (EUR){' '}
                <span className="mono">{fmtMoney(result.nearPvEur)}</span> · far PV (EUR){' '}
                <span className="mono">{fmtMoney(result.farPvEur)}</span> ·{' '}
                {fxConvention}.
              </p>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Contracted vs Fair</h3>
                <span className="muted">USD per EUR · pips × 10,000</span>
              </div>
              <div className="analytics-strip fx-swap-rates">
                <div className="analytics-cell">
                  <span className="metric-k">Contracted Near</span>
                  <span className="metric-v mono">
                    {fmtFx(result.contractedNearOutright)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Contracted Far</span>
                  <span className="metric-v mono">
                    {fmtFx(result.contractedFarOutright)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Contracted Pips</span>
                  <span className="metric-v mono">
                    {fmtSignedPips(result.contractedSwapPoints)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Fair Near</span>
                  <span className="metric-v mono">
                    {fmtFx(result.fairNearOutright)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Fair Far</span>
                  <span className="metric-v mono">
                    {fmtFx(result.fairFarOutright)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Fair Pips</span>
                  <span className="metric-v mono">
                    {fmtSignedPips(result.fairSwapPoints)}
                  </span>
                </div>
              </div>
              <p className="form-note note-line">
                Spot <span className="mono">{fmtFx(result.fxSpot)}</span> · contracted
                near/far <span className="mono">{fmtFx(result.contractedNearOutright)}</span>{' '}
                / <span className="mono">{fmtFx(result.contractedFarOutright)}</span> ·
                fair near/far <span className="mono">{fmtFx(result.fairNearOutright)}</span>{' '}
                / <span className="mono">{fmtFx(result.fairFarOutright)}</span> · fair
                swap points{' '}
                <span className="mono">{fmtSignedPips(result.fairSwapPoints)} pips</span>.
              </p>
            </div>

            <DeliveryTable rows={result.deliveries} />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">{result.disclaimer}</p>
              <p className="form-note source-footnote">
                The ticket is assembled from two official FxForward instruments with
                opposite sides and the same EUR source notional. Near = rolled T+2 spot;
                far = spot + far tenor, both computed by the service on the joint US
                SOFR / TARGET calendar.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
