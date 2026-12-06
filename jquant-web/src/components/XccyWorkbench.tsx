import React, { useEffect, useRef, useState } from 'react';
import { api } from '../api/client';
import type {
  OisBootstrapRequest,
  XccyCashFlowRow,
  XccyFxResetRow,
  XccyMode,
  XccyPreset,
  XccyRequest,
  XccyResponse,
  XccySide,
} from '../types/api';

const TENORS = ['6M', '1Y', '2Y', '3Y', '5Y', '7Y', '10Y', '15Y', '20Y', '30Y'];

const DEFAULT_FX_SPOT = 1.1;
const DEFAULT_FX_SPOT_TEXT = '1.10';
const DEFAULT_USD_NOTIONAL = 10_000_000;

const rateToBpText = (rate: number) =>
  String(Number((rate * 10_000).toFixed(6)));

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

const parseFiniteNumber = (text: string): number | null => {
  if (text.trim() === '') return null;
  const parsed = Number(text);
  return Number.isFinite(parsed) ? parsed : null;
};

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

const fmtBps = (n: number, digits = 2) => `${n.toFixed(digits)} bp`;

const fmtFx = (n: number) =>
  n.toLocaleString('en-US', {
    minimumFractionDigits: 4,
    maximumFractionDigits: 4,
  });

const fmtNotionalInput = (n: number) =>
  Number.isFinite(n) && n > 0 ? String(Number(n.toFixed(2))) : '';

/** Human FX convention label; the raw API enum never reaches UI copy. */
const fxConventionLabel = (convention: string) =>
  convention === 'DOMESTIC_PER_FOREIGN' ? 'USD per EUR' : convention;

const sideLabel = (side: string) =>
  side === 'PAY_DOMESTIC'
    ? 'Pay USD / receive EUR'
    : 'Pay EUR / receive USD';

const payLegLabel = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'Pay USD' : 'Pay EUR';

const receiveLegLabel = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'Receive EUR' : 'Receive USD';

const payLegCurrency = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'USD' : 'EUR';

const receiveLegCurrency = (side: string) =>
  side === 'PAY_DOMESTIC' ? 'EUR' : 'USD';

/** Human mode label; the raw API enum never reaches UI copy. */
const modeLabel = (mode: string | null | undefined) =>
  mode === 'MARK_TO_MARKET' ? 'Mark-to-market' : 'Constant notional';

interface XccyForm {
  /** Required positive USD per EUR. Demo value only; never silently 1. */
  fxSpotText: string;
  usdNotional: number;
  eurNotionalText: string;
  /** Once the user edits EUR, the USD/FX sync stops. */
  eurOverridden: boolean;
  side: XccySide;
  /** Constant notional by default; MtM resets the USD domestic leg. */
  mode: XccyMode;
  tenor: string;
  /** Basis points in the UI; sent as a decimal. */
  foreignBasisBpText: string;
}

const defaultForm = (): XccyForm => ({
  fxSpotText: DEFAULT_FX_SPOT_TEXT,
  usdNotional: DEFAULT_USD_NOTIONAL,
  eurNotionalText: fmtNotionalInput(DEFAULT_USD_NOTIONAL / DEFAULT_FX_SPOT),
  eurOverridden: false,
  side: 'PAY_FOREIGN',
  mode: 'CONSTANT_NOTIONAL',
  tenor: '5Y',
  foreignBasisBpText: '-25',
});

interface XccyWorkbenchProps {
  /**
   * USD SOFR and EUR ESTR session curves from Yield Curves. This tab never
   * bootstraps, never edits EUR pillars, and never falls back to a flat
   * discount curve or an FX of 1.
   */
  sharedUsdCurve: OisBootstrapRequest | null;
  sharedEurCurve: OisBootstrapRequest | null;
}

interface XccyCashFlowTableProps {
  title: string;
  subtitle: string;
  rows: XccyCashFlowRow[];
}

const XccyCashFlowTable: React.FC<XccyCashFlowTableProps> = ({
  title,
  subtitle,
  rows,
}) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>{title}</h3>
      <span className="muted">{subtitle}</span>
    </div>
    <div className="table-wrap">
      <table className="data-table xccy-cashflow-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Payment Date</th>
            <th>Type</th>
            <th>Currency</th>
            <th className="num">Amount</th>
            <th className="num">Discount Factor</th>
            <th className="num">PV (Ccy)</th>
            <th className="num">PV (USD)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((cf) => (
            <tr key={`${title}-${cf.index}`}>
              <td className="mono muted">{cf.index}</td>
              <td className="mono">{cf.paymentDate}</td>
              <td>
                <span
                  className={`badge ${
                    cf.type === 'NOTIONAL_EXCHANGE'
                      ? 'badge-amber'
                      : 'badge-cyan'
                  }`}
                >
                  {cf.type}
                </span>
              </td>
              <td className="mono">{cf.currency}</td>
              <td className="num mono">{fmtMoney(cf.amount)}</td>
              <td className="num mono">{cf.discountFactor.toFixed(6)}</td>
              <td className="num mono">{fmtMoney(cf.presentValue)}</td>
              <td className="num mono">{fmtMoney(cf.presentValueUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  </div>
);

interface XccyFxResetTableProps {
  rows: XccyFxResetRow[];
  fixingDays: number | null | undefined;
}

const XccyFxResetTable: React.FC<XccyFxResetTableProps> = ({
  rows,
  fixingDays,
}) => (
  <div className="panel">
    <div className="panel-title-row">
      <h3>FX Resets ({rows.length})</h3>
      <span className="muted">USD domestic leg · projected</span>
    </div>
    <div className="table-wrap xccy-reset-wrap">
      <table className="data-table xccy-reset-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Reset Date</th>
            <th>Value Date</th>
            <th className="num">FX Rate (USD per EUR)</th>
            <th className="num">USD Notional</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((reset) => (
            <tr key={`reset-${reset.index}`}>
              <td className="mono muted">{reset.index}</td>
              <td className="mono">{reset.resetDate}</td>
              <td className="mono">{reset.valueDate}</td>
              <td className="num mono">{fmtFx(reset.fxRate)}</td>
              <td className="num mono">{fmtMoney(reset.notionalUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className="form-note source-footnote">
      The USD domestic leg resets each period while the EUR notional stays
      constant. Rates are projected <strong>USD per EUR</strong>; notionals are
      the reset USD amount for the following period
      {fixingDays != null
        ? `, with a ${fixingDays}-day fixing offset.`
        : '.'}
    </p>
  </div>
);

export const XccyWorkbench: React.FC<XccyWorkbenchProps> = ({
  sharedUsdCurve,
  sharedEurCurve,
}) => {
  const [presets, setPresets] = useState<XccyPreset[]>([]);
  const [form, setForm] = useState<XccyForm>(defaultForm);
  const [result, setResult] = useState<XccyResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const initialRunStarted = useRef(false);

  /**
   * Builds the single POST body. Returns null while the USD SOFR session,
   * the EUR ESTR session (matching as-of), a positive FX spot, both
   * notionals or the basis are incomplete. Start and end are omitted on
   * purpose: the service locks the start to spot T+2 and applies the tenor.
   * The EUR session object is sent as-is — never rewrite its evaluation date.
   */
  const buildPayload = (
    ticket: XccyForm,
    usdCurve: OisBootstrapRequest | null,
    eurCurve: OisBootstrapRequest | null
  ): XccyRequest | null => {
    if (!usdCurve || !isUsdSofrCurve(usdCurve)) return null;
    if (!eurCurve || !isEurEstrCurve(eurCurve)) return null;
    if (usdCurve.evaluationDate !== eurCurve.evaluationDate) return null;
    if (!Number.isFinite(ticket.usdNotional) || ticket.usdNotional <= 0) {
      return null;
    }
    if (!TENORS.includes(ticket.tenor)) return null;

    const fxSpot = parsePositive(ticket.fxSpotText);
    const foreignNotional = parsePositive(ticket.eurNotionalText);
    const foreignBasisBp = parseFiniteNumber(ticket.foreignBasisBpText);
    if (fxSpot == null || foreignNotional == null || foreignBasisBp == null) {
      return null;
    }

    return {
      evaluationDate: usdCurve.evaluationDate,
      domesticCurve: usdCurve,
      foreignCurve: eurCurve,
      fxSpot,
      fxQuoteConvention: 'DOMESTIC_PER_FOREIGN',
      side: ticket.side,
      mode: ticket.mode,
      domesticNotional: ticket.usdNotional,
      foreignNotional,
      tenor: ticket.tenor,
      foreignSpread: foreignBasisBp / 10_000,
      domesticSpread: 0,
      gearing: 1,
    };
  };

  const runAnalysis = async (payload: XccyRequest) => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.analyzeXccy(payload);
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
    api.getXccyPresets().then(setPresets).catch(() => {});
    // Auto-analyze once on mount only, and only when the ticket is already
    // valid. A session-curve change while this tab is open never auto-reprices;
    // the user must click Price & Analyze. App unmounts inactive tabs, so a
    // later visit is a fresh mount and may auto-analyze once.
    if (initialRunStarted.current) return;
    initialRunStarted.current = true;
    const payload = buildPayload(defaultForm(), sharedUsdCurve, sharedEurCurve);
    if (payload) void runAnalysis(payload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // USD notional and FX keep EUR in sync until the user edits EUR itself.
  const updateUsdNotional = (value: number) => {
    setForm((prev) => {
      const next = { ...prev, usdNotional: value };
      if (!prev.eurOverridden) {
        const fxSpot = parsePositive(prev.fxSpotText);
        next.eurNotionalText =
          fxSpot != null && Number.isFinite(value) && value > 0
            ? fmtNotionalInput(value / fxSpot)
            : '';
      }
      return next;
    });
  };

  const updateFxSpot = (value: string) => {
    setForm((prev) => {
      const next = { ...prev, fxSpotText: value };
      if (!prev.eurOverridden) {
        const fxSpot = parsePositive(value);
        next.eurNotionalText =
          fxSpot != null &&
          Number.isFinite(prev.usdNotional) &&
          prev.usdNotional > 0
            ? fmtNotionalInput(prev.usdNotional / fxSpot)
            : '';
      }
      return next;
    });
  };

  const updateEurNotional = (value: string) => {
    setForm((prev) => ({
      ...prev,
      eurNotionalText: value,
      eurOverridden: true,
    }));
  };

  // Side changes what the cash flows mean, so a switch clears the old result
  // instead of relabelling it. It never fires a request.
  const selectSide = (next: XccySide) => {
    if (next === form.side) return;
    setForm((prev) => ({ ...prev, side: next }));
    setResult(null);
    setError(null);
  };

  // Mode changes the instrument and the resetting leg, so a switch clears the
  // old result instead of relabelling it. It never fires a request.
  const selectMode = (next: XccyMode) => {
    if (next === form.mode) return;
    setForm((prev) => ({ ...prev, mode: next }));
    setResult(null);
    setError(null);
  };

  // Tenor changes the schedule, so the old result is cleared as well.
  const selectTenor = (next: string) => {
    if (next === form.tenor) return;
    setForm((prev) => ({ ...prev, tenor: next }));
    setResult(null);
    setError(null);
  };

  /**
   * The demo preset loads FX, notionals, tenor and basis only. It never
   * copies EUR quotes into ticket state — the EUR ESTR session from Yield
   * Curves is the single source of truth. Keeps the user's side, resets EUR
   * notional to USD/FX, restores constant notional and never fires a request.
   */
  const applyPreset = (preset: XccyPreset) => {
    const request = preset.request;
    const fxSpot =
      request.fxSpot != null &&
      Number.isFinite(request.fxSpot) &&
      request.fxSpot > 0
        ? request.fxSpot
        : DEFAULT_FX_SPOT;
    const usdNotional =
      request.domesticNotional != null &&
      Number.isFinite(request.domesticNotional) &&
      request.domesticNotional > 0
        ? request.domesticNotional
        : DEFAULT_USD_NOTIONAL;

    setForm((prev) => ({
      ...prev,
      fxSpotText: fxSpot.toFixed(2),
      usdNotional,
      eurNotionalText: fmtNotionalInput(usdNotional / fxSpot),
      eurOverridden: false,
      tenor:
        request.tenor != null && TENORS.includes(request.tenor)
          ? request.tenor
          : prev.tenor,
      foreignBasisBpText:
        request.foreignSpread != null
          ? rateToBpText(request.foreignSpread)
          : prev.foreignBasisBpText,
      // Keep the user's side. Applying the demo must not force pay EUR.
      side: prev.side,
      // The preset is a constant-notional ticket; never auto-switch to MtM.
      mode: 'CONSTANT_NOTIONAL',
    }));
    setResult(null);
    setError(null);
  };

  const usdMissing = !sharedUsdCurve;
  const usdMismatch =
    sharedUsdCurve != null && !isUsdSofrCurve(sharedUsdCurve);
  const eurMissing = !sharedEurCurve;
  const eurMismatch =
    sharedEurCurve != null && !isEurEstrCurve(sharedEurCurve);
  const eurDateMismatch =
    sharedUsdCurve != null &&
    sharedEurCurve != null &&
    isUsdSofrCurve(sharedUsdCurve) &&
    isEurEstrCurve(sharedEurCurve) &&
    sharedUsdCurve.evaluationDate !== sharedEurCurve.evaluationDate;
  const fxSpot = parsePositive(form.fxSpotText);
  const eurNotional = parsePositive(form.eurNotionalText);
  const foreignBasisBp = parseFiniteNumber(form.foreignBasisBpText);
  const usdNotionalOk =
    Number.isFinite(form.usdNotional) && form.usdNotional > 0;
  const tenorOk = TENORS.includes(form.tenor);

  const canPrice =
    !usdMissing &&
    !usdMismatch &&
    !eurMissing &&
    !eurMismatch &&
    !eurDateMismatch &&
    fxSpot != null &&
    eurNotional != null &&
    usdNotionalOk &&
    foreignBasisBp != null &&
    tenorOk;

  const missingInputs = [
    fxSpot == null ? 'a positive USD per EUR FX spot' : null,
    !usdNotionalOk || eurNotional == null
      ? 'positive USD and EUR notionals'
      : null,
    foreignBasisBp == null ? 'a finite EUR basis in bp' : null,
    !tenorOk ? 'a tenor' : null,
  ].filter((item): item is string => item != null);

  const domesticSummary = result?.domesticCurve ?? null;
  const foreignSummary = result?.foreignCurve ?? null;

  const domesticCurrency =
    domesticSummary?.currency ?? sharedUsdCurve?.currency ?? 'USD';
  const domesticIndex =
    domesticSummary?.overnightIndex ?? sharedUsdCurve?.overnightIndex ?? 'SOFR';
  const domesticInterpolation =
    domesticSummary?.interpolation ??
    sharedUsdCurve?.interpolation ??
    'LOG_LINEAR_DISCOUNT';
  const domesticAsOf =
    domesticSummary?.evaluationDate ?? sharedUsdCurve?.evaluationDate ?? '—';
  const domesticCurveEnd = domesticSummary?.curveEnd ?? '—';
  const domesticSource = domesticSummary
    ? domesticSummary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const foreignCurrency = foreignSummary?.currency ?? 'EUR';
  const foreignIndex = foreignSummary?.overnightIndex ?? 'ESTR';
  const foreignInterpolation =
    foreignSummary?.interpolation ?? 'LOG_LINEAR_DISCOUNT';
  const foreignAsOf =
    foreignSummary?.evaluationDate ?? sharedEurCurve?.evaluationDate ?? '—';
  const foreignCurveEnd = foreignSummary?.curveEnd ?? '—';
  const foreignSource = foreignSummary
    ? foreignSummary.curveReused
      ? 'Cached snapshot'
      : 'Fresh bootstrap'
    : 'Not yet priced';

  const fxSpotDisplay = result?.fxSpot ?? fxSpot;
  const fxConvention = fxConventionLabel(
    result?.fxQuoteConvention ?? 'DOMESTIC_PER_FOREIGN'
  );

  return (
    <div className="workbench-grid xccy-grid">
      {/* Left: session USD SOFR + EUR ESTR, FX, ticket terms */}
      <aside className="panel form-panel">
        <div className="panel-title-row">
          <h2>USD / EUR Cross-Currency Basis</h2>
          <span className="pill">{modeLabel(form.mode)} · overnight</span>
        </div>

        <div className="discount-source">
          <div className="source-heading">
            <span className="source-label">Session OIS (required)</span>
            <span className="pill">USD SOFR domestic leg</span>
          </div>
          {sharedUsdCurve && isUsdSofrCurve(sharedUsdCurve) ? (
            <p className="source-note">
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>{' '}
              · session · as of{' '}
              <span className="mono">{sharedUsdCurve.evaluationDate}</span> · used for
              USD discounting and the SOFR overnight forecast. Attached from the last
              successful USD bootstrap in <strong>Yield Curves</strong>.
            </p>
          ) : (
            <p className="source-note warn">
              No USD SOFR session curve. Open <strong>Yield Curves</strong> and bootstrap
              the <span className="mono">USD SOFR</span> preset. This tab never falls back
              to a flat discount curve.
            </p>
          )}
          {usdMismatch && sharedUsdCurve && (
            <p className="source-note warn">
              The USD slot holds{' '}
              <span className="mono">
                {sharedUsdCurve.currency} {sharedUsdCurve.overnightIndex}
              </span>
              . XCCY is locked to <span className="mono">USD SOFR</span>; pricing is
              disabled.
            </p>
          )}
        </div>

        <div className="xccy-mode-row">
          <div className="source-heading">
            <span className="source-label">Mode (required)</span>
            <span className="pill">Notional treatment</span>
          </div>
          <div className="segmented cols-2 xccy-mode">
            <button
              type="button"
              className={form.mode === 'CONSTANT_NOTIONAL' ? 'active' : ''}
              onClick={() => selectMode('CONSTANT_NOTIONAL')}
            >
              Constant notional
            </button>
            <button
              type="button"
              className={form.mode === 'MARK_TO_MARKET' ? 'active' : ''}
              onClick={() => selectMode('MARK_TO_MARKET')}
            >
              Mark-to-market
            </button>
          </div>
          <p className="source-note xccy-mode-note">
            {form.mode === 'MARK_TO_MARKET'
              ? 'USD domestic leg resets each period; the EUR notional stays constant and the EUR leg keeps the quoted basis. Changing mode clears the previous result.'
              : 'USD and EUR notionals stay fixed through the life of the swap. Changing mode clears the previous result.'}
          </p>
        </div>

        {presets.length > 0 && (
          <>
            <div className="preset-row">
              {presets.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  className="preset-chip"
                  title={`${preset.description} · loads FX, notionals, tenor and basis; keeps your side; does not copy EUR quotes — attach EUR ESTR on Yield Curves`}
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
              <span className="source-label">Foreign EUR ESTR OIS (required)</span>
              <span className="pill">Session</span>
            </div>
            {sharedEurCurve && isEurEstrCurve(sharedEurCurve) ? (
              <p className="source-note">
                <span className="mono">EUR ESTR</span> · session · as of{' '}
                <span className="mono">{sharedEurCurve.evaluationDate}</span> · attached
                from the last successful EUR bootstrap in <strong>Yield Curves</strong>.
                Not a cross-currency implied discount curve.
              </p>
            ) : (
              <p className="source-note warn">
                No EUR ESTR session curve. Open <strong>Yield Curves</strong>, load the{' '}
                <span className="mono">EUR ESTR OIS</span> chip and Bootstrap. This ticket
                does not keep local EUR pillars.
              </p>
            )}
            {eurMismatch && sharedEurCurve && (
              <p className="source-note warn">
                The EUR slot holds{' '}
                <span className="mono">
                  {sharedEurCurve.currency} {sharedEurCurve.overnightIndex}
                </span>
                . XCCY requires <span className="mono">EUR ESTR</span>; pricing is
                disabled.
              </p>
            )}
            {eurDateMismatch && sharedUsdCurve && sharedEurCurve && (
              <p className="source-note warn">
                Re-bootstrap EUR ESTR on Yield Curves at as-of{' '}
                <span className="mono">{sharedUsdCurve.evaluationDate}</span>. The EUR
                session as-of is{' '}
                <span className="mono">{sharedEurCurve.evaluationDate}</span>; this
                client will not rewrite it.
              </p>
            )}
          </div>

          <div className="field-grid-2">
            <label>
              <span>Evaluation Date (session as-of)</span>
              <input
                type="date"
                value={sharedUsdCurve?.evaluationDate ?? ''}
                disabled
                readOnly
              />
            </label>
            <label>
              <span>Start Date (locked)</span>
              <input type="text" value="Spot (T+2)" disabled readOnly />
            </label>
          </div>

          <p className="form-note source-footnote">
            Evaluation is locked to the session curve as-of. The start is locked to spot
            T+2 on the joint US SOFR / TARGET calendar; there is no start-date picker. The
            effective start and end are shown from the results.
          </p>

          <div className="field-grid-2">
            <label>
              <span>Tenor</span>
              <select
                value={form.tenor}
                onChange={(e) => selectTenor(e.target.value)}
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
                onChange={(e) => updateFxSpot(e.target.value)}
              />
            </label>
          </div>

          <p className="source-note">
            <strong>USD per EUR</strong> demo FX spot, not a live feed. A blank or
            non-positive value disables pricing; there is no silent FX = 1 fallback.
          </p>

          <div className="field-grid-2">
            <label>
              <span>USD Notional (domestic)</span>
              <input
                type="number"
                step="any"
                min={1}
                value={form.usdNotional}
                onChange={(e) => updateUsdNotional(Number(e.target.value))}
              />
            </label>
            <label>
              <span>EUR Notional (foreign)</span>
              <input
                type="number"
                step="any"
                min={0}
                value={form.eurNotionalText}
                onChange={(e) => updateEurNotional(e.target.value)}
              />
            </label>
          </div>

          <p className="source-note">
            EUR defaults to USD / FX and stays in sync while you change USD or FX. Editing
            EUR overrides that link, so unmatched notionals are allowed. Applying the demo
            preset resets EUR to USD / FX.
          </p>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Side (required)</span>
              <span className="pill">Which leg you pay</span>
            </div>
            <div className="segmented cols-2 xccy-side">
              <button
                type="button"
                className={form.side === 'PAY_FOREIGN' ? 'active' : ''}
                onClick={() => selectSide('PAY_FOREIGN')}
              >
                Pay EUR / receive USD
              </button>
              <button
                type="button"
                className={form.side === 'PAY_DOMESTIC' ? 'active' : ''}
                onClick={() => selectSide('PAY_DOMESTIC')}
              >
                Pay USD / receive EUR
              </button>
            </div>
            <p className="source-note">
              Default: pay EUR / receive USD. Changing the side clears the previous result.
            </p>
          </div>

          <div className="discount-source">
            <div className="source-heading">
              <span className="source-label">Basis (required)</span>
              <span className="pill">EUR leg spread</span>
            </div>
            <label>
              <span>EUR Basis Spread (bp, pay foreign leg)</span>
              <input
                type="number"
                step="1"
                value={form.foreignBasisBpText}
                onChange={(e) =>
                  setForm((prev) => ({
                    ...prev,
                    foreignBasisBpText: e.target.value,
                  }))
                }
              />
            </label>
            <p className="source-note">
              Quoted in basis points ({form.foreignBasisBpText || '—'} bp, sent as a
              decimal). Negative means the EUR payer receives the basis. USD spread stays at
              0 bp and gearing at 1.00× as hidden defaults.
            </p>
          </div>

          <div className="xccy-action-bar">
            <button
              type="submit"
              className={`primary-btn${loading ? ' is-loading' : ''}`}
              disabled={loading || !canPrice}
              aria-busy={loading}
            >
              {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze XCCY'}
            </button>
          </div>
        </form>

        {usdMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until a USD SOFR curve is bootstrapped in Yield
            Curves.
          </p>
        )}

        {!usdMissing && usdMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-USD SOFR session curve. The service
            would reject this pair with HTTP 400.
          </p>
        )}

        {!usdMissing && !usdMismatch && eurMissing && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until an EUR ESTR curve is bootstrapped in Yield
            Curves.
          </p>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && eurMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled for a non-EUR ESTR foreign session curve.
          </p>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && !eurMismatch && eurDateMismatch && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until EUR ESTR is re-bootstrapped at as-of{' '}
            <span className="mono">{sharedUsdCurve?.evaluationDate}</span>.
          </p>
        )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          !eurDateMismatch &&
          missingInputs.length > 0 && (
          <p className="form-note source-footnote">
            Price &amp; Analyze is disabled until the ticket is complete: {missingInputs.join(', ')}.
          </p>
        )}

        {error && <div className="error-banner">{error}</div>}
      </aside>

      {/* Right: provenance, NPV / fair basis, legs and cash flows */}
      <section className="results-column">
        {sharedUsdCurve && (
          <>
            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">USD OIS</span>
                <span className="prov-value mono">
                  {domesticCurrency} · {domesticIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">
                  {interpLabel(domesticInterpolation)}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{domesticAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{domesticCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{domesticSource}</span>
              </div>
            </div>

            <div className="provenance-bar">
              <div className="prov-item">
                <span className="prov-label">EUR OIS</span>
                <span className="prov-value mono">
                  {foreignCurrency} · {foreignIndex}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Interpolation</span>
                <span className="prov-value">
                  {interpLabel(foreignInterpolation)}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">As of</span>
                <span className="prov-value mono">{foreignAsOf}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve end</span>
                <span className="prov-value mono">{foreignCurveEnd}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">Curve source</span>
                <span className="prov-value">{foreignSource}</span>
              </div>
              <div className="prov-item">
                <span className="prov-label">FX spot</span>
                <span className="prov-value mono">
                  USD per EUR{' '}
                  {fxSpotDisplay != null ? fmtFx(fxSpotDisplay) : '—'}
                </span>
              </div>
              <div className="prov-item">
                <span className="prov-label">FX convention</span>
                <span className="prov-value mono">{fxConvention}</span>
              </div>
            </div>
          </>
        )}

        {usdMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD session required</div>
            <h3>No USD SOFR session curve</h3>
            <p>
              Open the <strong>Yield Curves</strong> tab and bootstrap the{' '}
              <span className="mono">USD SOFR</span> preset. The last successful USD
              bootstrap is attached here as the domestic leg.
            </p>
            <p className="muted">
              FX desks also need an EUR ESTR session from Yield Curves. There is no
              flat-discount, ticket-local EUR pillar or FX = 1 fallback.
            </p>
          </div>
        )}

        {!usdMissing && usdMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">USD SOFR required</div>
            <h3>The USD session curve is not USD SOFR</h3>
            <p>
              This ticket is locked to a <span className="mono">USD SOFR</span> domestic
              leg. The attached curve is{' '}
              <span className="mono">
                {sharedUsdCurve?.currency} {sharedUsdCurve?.overnightIndex}
              </span>
              .
            </p>
            <p className="muted">
              Switch to the <span className="mono">USD SOFR</span> preset in Yield Curves,
              bootstrap it, then return here. Pricing is disabled until then.
            </p>
          </div>
        )}

        {!usdMissing && !usdMismatch && eurMissing && (
          <div className="panel empty-state">
            <div className="empty-kicker">EUR session required</div>
            <h3>No EUR ESTR session curve</h3>
            <p>
              Open <strong>Yield Curves</strong>, load the{' '}
              <span className="mono">EUR ESTR OIS</span> chip and Bootstrap. The USD
              session stays attached — EUR bootstrap no longer overwrites it.
            </p>
            <p className="muted">
              This ticket does not keep local EUR pillars and does not auto-bootstrap a
              demo curve.
            </p>
          </div>
        )}

        {!usdMissing && !usdMismatch && !eurMissing && eurMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">EUR ESTR required</div>
            <h3>The EUR session curve is not EUR ESTR</h3>
            <p>
              The EUR slot holds{' '}
              <span className="mono">
                {sharedEurCurve?.currency} {sharedEurCurve?.overnightIndex}
              </span>
              . Bootstrap <span className="mono">EUR ESTR</span> on Yield Curves.
            </p>
          </div>
        )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          eurDateMismatch && (
          <div className="panel empty-state">
            <div className="empty-kicker">As-of mismatch</div>
            <h3>USD and EUR session as-of dates differ</h3>
            <p>
              Re-bootstrap EUR ESTR on Yield Curves at as-of{' '}
              <span className="mono">{sharedUsdCurve?.evaluationDate}</span>. The EUR
              session as-of is{' '}
              <span className="mono">{sharedEurCurve?.evaluationDate}</span>.
            </p>
            <p className="muted">
              This client will not rewrite the EUR evaluation date without a bootstrap.
            </p>
          </div>
        )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          !eurDateMismatch &&
          missingInputs.length > 0 && (
          <div className="panel empty-state">
            <div className="empty-kicker">Ticket incomplete</div>
            <h3>Complete the required inputs to price</h3>
            <p>Missing or invalid: {missingInputs.join(', ')}.</p>
            <p className="muted">
              FX spot, notionals, tenor and basis are ticket inputs. Both discount curves
              come from Yield Curves sessions — never live market data.
            </p>
          </div>
        )}

        {!usdMissing &&
          !usdMismatch &&
          !eurMissing &&
          !eurMismatch &&
          !eurDateMismatch &&
          missingInputs.length === 0 &&
          !result && (
            <div className="panel empty-state">
              <div className="empty-kicker">{loading ? 'Running' : 'Ready'}</div>
              <h3>
                {loading ? 'Pricing with JQuanlib…' : 'Price & Analyze to run'}
              </h3>
              <p className="muted">
                {loading
                  ? 'The USD SOFR and EUR ESTR session curves and the ticket are valid; the request is in flight.'
                  : 'The ticket is valid. One POST sends the session USD SOFR and EUR ESTR curves, FX and the terms above.'}
              </p>
            </div>
          )}

        {result && (
          <>
            <div className="bond-metrics-primary">
              <div className="metric-tile">
                <div className="metric-label">NPV (USD)</div>
                <div className="metric-value mono">{fmtMoney(result.npv)}</div>
                <div className="metric-note">
                  {sideLabel(result.side)} · USD{' '}
                  <span className="mono">{fmtMoney(result.domesticNotional)}</span> / EUR{' '}
                  <span className="mono">{fmtMoney(result.foreignNotional)}</span>
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair EUR Basis</div>
                <div className="metric-value mono emerald">
                  {fmtBps(result.fairForeignSpread * 10_000, 2)}
                </div>
                <div className="metric-note">
                  par EUR spread over ESTR · always quoted in bp
                </div>
              </div>
              <div className="metric-tile">
                <div className="metric-label">Fair USD Spread</div>
                <div className="metric-value mono">
                  {fmtBps(result.fairDomesticSpread * 10_000, 2)}
                </div>
                <div className="metric-note">
                  par USD spread over SOFR · engine {result.engine}
                </div>
              </div>
            </div>

            <div className="panel">
              <div className="panel-title-row">
                <h3>Legs &amp; Execution</h3>
                <span className="muted">
                  {modeLabel(result.mode)} · {result.engine}
                </span>
              </div>
              <div className="risk-strip">
                <div className="risk-cell hero">
                  <span className="metric-k">USD IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.usdIr01)}
                  </span>
                  <span className="metric-note">+1bp USD SOFR zero · USD</span>
                </div>
                <div className="risk-cell hero">
                  <span className="metric-k">EUR IR01 · per 1bp</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.eurIr01)}
                  </span>
                  <span className="metric-note">+1bp EUR ESTR zero · USD</span>
                </div>
                <div className="risk-cell hero">
                  <span className="metric-k">FX delta · per 1%</span>
                  <span className="metric-v mono emerald">
                    {fmtMoney(result.fxDeltaUsd)}
                  </span>
                  <span className="metric-note">spot × 1.01 · USD book NPV</span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">
                    {payLegLabel(result.side)} Leg NPV
                  </span>
                  <span className="metric-v mono">
                    {fmtMoney(result.payLegNpvUsd)}
                  </span>
                  <span className="metric-note">
                    USD · signed API value ·{' '}
                    <span className="mono">
                      {fmtMoney(result.payLegNpvInCcy)}{' '}
                      {payLegCurrency(result.side)}
                    </span>{' '}
                    in currency
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">
                    {receiveLegLabel(result.side)} Leg NPV
                  </span>
                  <span className="metric-v mono">
                    {fmtMoney(result.receiveLegNpvUsd)}
                  </span>
                  <span className="metric-note">
                    USD · signed API value ·{' '}
                    <span className="mono">
                      {fmtMoney(result.receiveLegNpvInCcy)}{' '}
                      {receiveLegCurrency(result.side)}
                    </span>{' '}
                    in currency
                  </span>
                </div>
                <div className="risk-cell">
                  <span className="metric-k">Engine</span>
                  <span className="metric-v">{result.engine}</span>
                  <span className="metric-note">
                    {result.mode === 'MARK_TO_MARKET'
                      ? 'mark-to-market · USD resets each period'
                      : 'constant notional · overnight compounding'}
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

              <div className="analytics-strip xccy-analytics">
                <div className="analytics-cell">
                  <span className="metric-k">Effective Start</span>
                  <span className="metric-v mono">{result.startDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Effective End</span>
                  <span className="metric-v mono">{result.endDate}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Tenor</span>
                  <span className="metric-v mono">
                    {result.tenor ?? '—'}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">FX Spot</span>
                  <span className="metric-v mono">{fmtFx(result.fxSpot)}</span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Ticket Side</span>
                  <span className="metric-v xccy-side-value">
                    {sideLabel(result.side)}
                  </span>
                </div>
                <div className="analytics-cell">
                  <span className="metric-k">Notionals</span>
                  <span className="metric-v mono xccy-notional-pair">
                    USD {fmtMoney(result.domesticNotional)} · EUR{' '}
                    {fmtMoney(result.foreignNotional)}
                  </span>
                </div>
              </div>

              <p className="form-note note-line">
                {sideLabel(result.side)} · EUR basis{' '}
                <span className="mono">
                  {fmtBps(result.foreignSpread * 10_000, 1)}
                </span>{' '}
                · USD spread{' '}
                <span className="mono">
                  {fmtBps(result.domesticSpread * 10_000, 1)}
                </span>{' '}
                · gearing <span className="mono">{result.gearing.toFixed(2)}×</span> ·{' '}
                {fxConvention}. The leg NPVs are the signed values returned by
                the API.
              </p>
            </div>

            {result.usdBucketedIr01.length > 0 && result.eurBucketedIr01.length > 0 && (
              <div className="panel">
                <div className="panel-title-row">
                  <h3>Bucketed IR01 · per 1bp</h3>
                  <span className="muted">USD SOFR · EUR ESTR key rates</span>
                </div>
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Tenor</th>
                        <th className="num">USD IR01</th>
                        <th className="num">EUR IR01</th>
                      </tr>
                    </thead>
                    <tbody>
                      {result.usdBucketedIr01.map((usdRow, i) => {
                        const eurRow = result.eurBucketedIr01[i];
                        return (
                          <tr key={usdRow.tenor}>
                            <td className="mono">{usdRow.tenor}</td>
                            <td className="num mono emerald">{fmtMoney(usdRow.ir01)}</td>
                            <td className="num mono accent">
                              {fmtMoney(eurRow?.ir01 ?? 0)}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </div>
            )}

            {result.mode === 'MARK_TO_MARKET' &&
              (result.fxResets?.length ?? 0) > 0 && (
                <XccyFxResetTable
                  rows={result.fxResets ?? []}
                  fixingDays={result.fxResetFixingDays}
                />
              )}

            <XccyCashFlowTable
              title={`${payLegLabel(result.side)} Cash Flows (${result.payLegCashFlows.length})`}
              subtitle={`${sideLabel(result.side)} · signed API amounts`}
              rows={result.payLegCashFlows}
            />

            <XccyCashFlowTable
              title={`${receiveLegLabel(result.side)} Cash Flows (${result.receiveLegCashFlows.length})`}
              subtitle={`${sideLabel(result.side)} · signed API amounts`}
              rows={result.receiveLegCashFlows}
            />

            <div className="panel">
              <div className="panel-title-row">
                <h3>Market Data Notes</h3>
                <span className="muted">Demo inputs</span>
              </div>
              <p className="form-note source-footnote">
                <span className="mono">NOTIONAL_EXCHANGE</span> rows are the initial and
                final principal exchanges; <span className="mono">INTEREST</span> rows are
                the overnight coupon flows. Amounts and present values are the signed API
                values and are not re-signed in the UI.
              </p>
              {result.mode === 'MARK_TO_MARKET' && (
                <p className="form-note source-footnote">
                  USD resetting-leg cash flows use the engine-projected reset notionals;
                  the EUR coupons stay on the constant EUR notional. FX resets are ticket
                  projections, not historical fixings.
                </p>
              )}
              <p className="form-note source-footnote">
                No live FX feed: the {fmtFx(result.fxSpot)} USD per EUR spot is a demo
                ticket input. The EUR ESTR curve is the Yield Curves session, not a
                cross-currency implied discount curve.
              </p>
            </div>
          </>
        )}
      </section>
    </div>
  );
};
