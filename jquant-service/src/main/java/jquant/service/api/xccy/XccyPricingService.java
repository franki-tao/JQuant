package jquant.service.api.xccy;

import jquant.CashFlow;
import jquant.Currency;
import jquant.Handle;
import jquant.Settings;
import jquant.cashflows.SimpleCashFlow;
import jquant.indexes.Currencies;
import jquant.indexes.OvernightIndex;
import jquant.experimental.fx.DiscountingMtMCrossCurrencyBasisSwapEngine;
import jquant.experimental.fx.FxReset;
import jquant.experimental.fx.FxResetCoupon;
import jquant.experimental.fx.FxResetNotionalExchange;
import jquant.experimental.fx.MtMCrossCurrencyBasisSwap;
import jquant.instruments.ConstNotionalCrossCurrencyBasisSwap;
import jquant.pricingengines.swap.DiscountingConstNotionalCrossCurrencySwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.risk.Ir01Bucket;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.api.xccy.dto.XccyPreset;
import jquant.service.api.xccy.dto.XccyRequest;
import jquant.service.api.xccy.dto.XccyResponse;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * USD/EUR overnight basis swap pricing, constant-notional or mark-to-market.
 *
 * <p>The default constant-notional path uses
 * {@link ConstNotionalCrossCurrencyBasisSwap}. The mark-to-market path uses
 * {@link MtMCrossCurrencyBasisSwap} with FX base USD and quote EUR, so the USD
 * (domestic) leg resets each period while the EUR notional stays constant. EUR
 * remains the basis leg: the primary fair figure is the fair EUR (quote)
 * spread. Both modes are priced on the same curves and spot.
 *
 * <p>The domestic curve is locked to USD + SOFR and the foreign curve to EUR +
 * ESTR. The preset may embed a demo EUR ESTR OIS curve; the workbench attaches the EUR ESTR session. Not a
 * cross-currency implied discount curve. FX spot is a request-local
 * {@link SimpleQuote}; nothing is read from or written to a process-wide FX
 * store. Both OIS curves are read through {@link OisCurveCache#resolve} and
 * therefore share the existing LRU. No new market cache is introduced and
 * {@code resolveUncached} is never called: these are market curves, not
 * derived scenarios.
 *
 * <p>The spot start is T+2 on the joint US SOFR / TARGET calendar. The
 * overnight legs start no earlier than that date (or a supplied start on or
 * after the evaluation date and no later than the rolled spot start), so the
 * first fixing is forecast from the curve and no historic SOFR or ESTR fixing
 * is required. The service never calls {@code addFixing} and never writes
 * process-wide {@code IndexManager} state.
 *
 * <p>All QuantLib work runs on the execution guard; normalization (including
 * calendar date arithmetic) happens before the isolated Settings scope is
 * opened.
 */
@Service
public class XccyPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_PRESET_ID = "usd-eur-overnight-basis-demo";
    private static final String DOMESTIC_CURRENCY = "USD";
    private static final String DOMESTIC_INDEX = "SOFR";
    private static final String FOREIGN_CURRENCY = "EUR";
    private static final String FOREIGN_INDEX = "ESTR";
    private static final double DEFAULT_FX_SPOT = 1.10;
    private static final double DEFAULT_DOMESTIC_NOTIONAL = 10_000_000.0;
    private static final String DEFAULT_TENOR = "5Y";
    private static final double DEFAULT_FOREIGN_SPREAD = -0.0025;
    private static final double DEFAULT_DOMESTIC_SPREAD = 0.0;
    private static final double DEFAULT_GEARING = 1.0;
    private static final double MAX_SPREAD = 0.25;
    private static final double MAX_GEARING = 10.0;
    private static final String FX_QUOTE_CONVENTION = "DOMESTIC_PER_FOREIGN";
    private static final String MODE_CONSTANT_NOTIONAL = "CONSTANT_NOTIONAL";
    private static final String MODE_MARK_TO_MARKET = "MARK_TO_MARKET";
    private static final String RESETTABLE_LEG_DOMESTIC = "DOMESTIC";
    private static final String ENGINE_CONSTANT = "Discounting";
    private static final String ENGINE_MTM = "Discounting MtM";
    private static final String DEMO_DISCLAIMER =
            "FX spot and fair basis are illustrative and not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public XccyPricingService(QuantExecutionGuard executionGuard,
                              OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<XccyPreset> presets() {
        return List.of(demoPreset());
    }

    public XccyResponse analyze(XccyRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(XccyRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an XCCY request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest domesticRequest = normalizeCurveRequest(
                request.domesticCurve(), evaluationDate, "domesticCurve",
                DOMESTIC_CURRENCY, DOMESTIC_INDEX);
        OisBootstrapRequest foreignRequest = normalizeCurveRequest(
                request.foreignCurve(), evaluationDate, "foreignCurve",
                FOREIGN_CURRENCY, FOREIGN_INDEX);
        if (domesticRequest.currency().trim().equalsIgnoreCase(foreignRequest.currency().trim())
                && domesticRequest.overnightIndex().trim()
                .equalsIgnoreCase(foreignRequest.overnightIndex().trim())) {
            throw new IllegalArgumentException(
                    "foreignCurve must differ from domesticCurve");
        }

        if (request.fxSpot() == null) {
            throw new IllegalArgumentException(
                    "fxSpot is required (domestic currency per foreign currency)");
        }
        double fxSpot = request.fxSpot();
        if (!Double.isFinite(fxSpot) || fxSpot <= 0.0) {
            throw new IllegalArgumentException("fxSpot must be a positive finite number");
        }
        String fxQuoteConvention = normalizeFxQuoteConvention(request.fxQuoteConvention());
        String side = normalizeSide(request.side());
        String mode = normalizeMode(request.mode());

        double domesticNotional = request.domesticNotional() == null
                ? DEFAULT_DOMESTIC_NOTIONAL : request.domesticNotional();
        if (!Double.isFinite(domesticNotional) || domesticNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "domesticNotional must be a positive finite number");
        }
        double foreignNotional = request.foreignNotional() == null
                ? domesticNotional / fxSpot : request.foreignNotional();
        if (!Double.isFinite(foreignNotional) || foreignNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "foreignNotional must be a positive finite number");
        }

        double foreignSpread = request.foreignSpread() == null
                ? DEFAULT_FOREIGN_SPREAD : request.foreignSpread();
        double domesticSpread = request.domesticSpread() == null
                ? DEFAULT_DOMESTIC_SPREAD : request.domesticSpread();
        requireSpread(foreignSpread, "foreignSpread");
        requireSpread(domesticSpread, "domesticSpread");

        double gearing = request.gearing() == null ? DEFAULT_GEARING : request.gearing();
        if (!Double.isFinite(gearing) || gearing < 0.0 || gearing > MAX_GEARING) {
            throw new IllegalArgumentException(
                    "gearing must be a finite number between 0 and " + MAX_GEARING);
        }

        Calendar jointCalendar = jointCalendar();
        LocalDate rolledSpotDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(evaluationDate), 2, TimeUnit.DAYS)),
                jointCalendar);

        LocalDate effectiveStart;
        if (request.startDate() == null) {
            effectiveStart = rolledSpotDate;
        } else {
            LocalDate suppliedStart = request.startDate();
            if (suppliedStart.isBefore(evaluationDate)) {
                throw new IllegalArgumentException(
                        "startDate " + suppliedStart
                                + " must not be before the evaluationDate " + evaluationDate
                                + "; seasoned tickets are not supported in this slice");
            }
            LocalDate rolledStart = rollToGoodBusinessDay(suppliedStart, jointCalendar);
            if (rolledStart.isAfter(rolledSpotDate)) {
                throw new IllegalArgumentException(
                        "startDate " + suppliedStart + " rolls to " + rolledStart
                                + " which is after the rolled spot date " + rolledSpotDate
                                + "; forward-starting tickets are not supported in this slice");
            }
            effectiveStart = rolledStart;
        }

        String tenorLabel = blankToNull(request.tenor());
        Period tenorPeriod = null;
        LocalDate tenorEnd = null;
        if (tenorLabel != null) {
            tenorLabel = tenorLabel.trim().toUpperCase();
            tenorPeriod = QuantTypeMapper.toPeriod(tenorLabel);
            tenorEnd = QuantTypeMapper.toLocalDate(
                    QuantTypeMapper.toQuantDate(effectiveStart).add(tenorPeriod));
        }
        LocalDate endDate = request.endDate() != null ? request.endDate() : tenorEnd;
        if (endDate == null) {
            tenorLabel = DEFAULT_TENOR;
            tenorEnd = QuantTypeMapper.toLocalDate(
                    QuantTypeMapper.toQuantDate(effectiveStart)
                            .add(QuantTypeMapper.toPeriod(tenorLabel)));
            endDate = tenorEnd;
        }
        if (request.endDate() != null && tenorEnd != null && !request.endDate().equals(tenorEnd)) {
            throw new IllegalArgumentException(
                    "tenor " + tenorLabel + " implies endDate " + tenorEnd
                            + " but endDate " + request.endDate()
                            + " was supplied; they must agree");
        }
        if (!endDate.isAfter(effectiveStart)) {
            throw new IllegalArgumentException(
                    "endDate " + endDate + " must be strictly after startDate " + effectiveStart);
        }

        return new Normalized(
                evaluationDate,
                domesticRequest,
                foreignRequest,
                fxSpot,
                fxQuoteConvention,
                side,
                domesticNotional,
                foreignNotional,
                effectiveStart,
                endDate,
                tenorLabel,
                foreignSpread,
                domesticSpread,
                gearing,
                mode);
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve, LocalDate evaluationDate, String field,
            String expectedCurrency, String expectedOvernightIndex) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    field + " is required (a single-curve OIS bootstrap request)");
        }
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException(
                    field + ".settlementDays must not be negative");
        }
        LocalDate curveDate = curve.evaluationDate() != null
                ? curve.evaluationDate() : evaluationDate;
        if (!curveDate.equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    field + ".evaluationDate " + curveDate
                            + " must match the XCCY evaluationDate " + evaluationDate);
        }
        if (curve.currency() == null || curve.overnightIndex() == null) {
            throw new IllegalArgumentException(
                    field + " must specify currency " + expectedCurrency
                            + " and overnightIndex " + expectedOvernightIndex);
        }
        String currency = curve.currency().trim().toUpperCase();
        String overnightIndex = curve.overnightIndex().trim().toUpperCase();
        if (!currency.equals(expectedCurrency)
                || !overnightIndex.equals(expectedOvernightIndex)) {
            throw new IllegalArgumentException(
                    field + " must be " + expectedCurrency + " + " + expectedOvernightIndex
                            + " (received " + currency + " + " + overnightIndex + ")");
        }
        OisBootstrapRequest normalized = new OisBootstrapRequest(
                curveDate,
                curve.currency(),
                curve.overnightIndex(),
                curve.interpolation(),
                curve.settlementDays(),
                curve.quotes());
        OisCurveFactory.validateRequest(normalized);
        return normalized;
    }

    private static String normalizeFxQuoteConvention(String raw) {
        if (raw == null || raw.isBlank()) {
            return FX_QUOTE_CONVENTION;
        }
        String convention = raw.trim().toUpperCase().replace('-', '_');
        if (!FX_QUOTE_CONVENTION.equals(convention)) {
            throw new IllegalArgumentException(
                    "Unsupported fxQuoteConvention: " + raw
                            + " (expected " + FX_QUOTE_CONVENTION + ")");
        }
        return FX_QUOTE_CONVENTION;
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return "PAY_FOREIGN";
        }
        return switch (raw.trim().toUpperCase()) {
            case "PAY_FOREIGN" -> "PAY_FOREIGN";
            case "PAY_DOMESTIC" -> "PAY_DOMESTIC";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected PAY_FOREIGN or PAY_DOMESTIC; PAYER and RECEIVER "
                            + "aliases are not accepted)");
        };
    }

    private static String normalizeMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return MODE_CONSTANT_NOTIONAL;
        }
        return switch (raw.trim().toUpperCase().replace('-', '_')) {
            case MODE_CONSTANT_NOTIONAL -> MODE_CONSTANT_NOTIONAL;
            case MODE_MARK_TO_MARKET -> MODE_MARK_TO_MARKET;
            default -> throw new IllegalArgumentException(
                    "Unsupported mode: " + raw
                            + " (expected CONSTANT_NOTIONAL or MARK_TO_MARKET)");
        };
    }

    private static void requireSpread(double spread, String field) {
        if (!Double.isFinite(spread) || Math.abs(spread) >= MAX_SPREAD) {
            throw new IllegalArgumentException(
                    field + " must be a finite decimal rate between -" + MAX_SPREAD
                            + " and " + MAX_SPREAD);
        }
    }

    private static Calendar jointCalendar() {
        return new JointCalendar(
                new UnitedStates(UnitedStates.Market.SOFR), new Target());
    }

    private static LocalDate rollToGoodBusinessDay(LocalDate date, Calendar calendar) {
        LocalDate candidate = date;
        for (int i = 0; i < 370; i++) {
            if (calendar.isBusinessDay(QuantTypeMapper.toQuantDate(candidate))) {
                return candidate;
            }
            candidate = candidate.plusDays(1);
        }
        throw new IllegalArgumentException(
                "unable to find a good US SOFR / TARGET business day on or after " + date);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ------------------------------------------------------------------
    // Pricing on the worker
    // ------------------------------------------------------------------

    private XccyResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate = QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve domestic =
                    oisCurveCache.resolve(normalized.domesticRequest());
            OisCurveCache.ResolvedCurve foreign =
                    oisCurveCache.resolve(normalized.foreignRequest());

            Handle<YieldTermStructure> domesticHandle =
                    new Handle<>(domestic.curve(), true);
            Handle<YieldTermStructure> foreignHandle =
                    new Handle<>(foreign.curve(), true);
            Handle<jquant.Quote> fxSpotHandle =
                    new Handle<>(new SimpleQuote(normalized.fxSpot()), true);

            OvernightIndex domesticIndex = OisCurveFactory.indexOnCurve(
                    domestic.summary().overnightIndex(), domesticHandle);
            OvernightIndex foreignIndex = OisCurveFactory.indexOnCurve(
                    foreign.summary().overnightIndex(), foreignHandle);

            Calendar jointCalendar = jointCalendar();
            Schedule schedule = new MakeSchedule()
                    .from(QuantTypeMapper.toQuantDate(normalized.startDate()))
                    .to(QuantTypeMapper.toQuantDate(normalized.endDate()))
                    .withTenor(new Period(3, TimeUnit.MONTHS))
                    .withCalendar(jointCalendar)
                    .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .withTerminationDateConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .backwards()
                    .toSchedule();

            LocalDate effectiveEnd = QuantTypeMapper.toLocalDate(schedule.endDate());
            if (effectiveEnd.isAfter(domestic.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "endDate " + effectiveEnd
                                + " is past the domestic OIS curve end "
                                + domestic.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }
            if (effectiveEnd.isAfter(foreign.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "endDate " + effectiveEnd
                                + " is past the foreign OIS curve end "
                                + foreign.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }

            boolean payForeign = "PAY_FOREIGN".equals(normalized.side());
            Currency payCurrency = payForeign ? Currencies.eur() : Currencies.usd();
            Currency receiveCurrency = payForeign ? Currencies.usd() : Currencies.eur();
            YieldTermStructure payCurve = payForeign
                    ? foreign.curve() : domestic.curve();
            YieldTermStructure receiveCurve = payForeign
                    ? domestic.curve() : foreign.curve();
            double payToUsd = payForeign ? normalized.fxSpot() : 1.0;
            double receiveToUsd = payForeign ? 1.0 : normalized.fxSpot();

            double npv;
            double payLegNpvUsd;
            double receiveLegNpvUsd;
            double payLegNpvInCcy;
            double receiveLegNpvInCcy;
            double fairForeignSpread;
            double fairDomesticSpread;
            List<XccyResponse.CashFlowRow> payCashFlows;
            List<XccyResponse.CashFlowRow> receiveCashFlows;
            String engine;
            String resettableLeg = null;
            Integer fxResetFixingDays = null;
            List<XccyResponse.FxResetRow> fxResets = List.of();

            if (MODE_MARK_TO_MARKET.equals(normalized.mode())) {
                MtMCrossCurrencyBasisSwap.Type type = payForeign
                        ? MtMCrossCurrencyBasisSwap.Type.ReceiveFxBaseCurrency
                        : MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency;
                MtMCrossCurrencyBasisSwap mtm =
                        new MtMCrossCurrencyBasisSwap(
                                type,
                                normalized.domesticNotional(), Currencies.usd(),
                                schedule, domesticIndex,
                                normalized.domesticSpread(), normalized.gearing(),
                                normalized.foreignNotional(), Currencies.eur(),
                                schedule, foreignIndex,
                                normalized.foreignSpread(), normalized.gearing(),
                                /*isFxBaseCurrencyLegResettable=*/ true);
                mtm.setPricingEngine(
                        new DiscountingMtMCrossCurrencyBasisSwapEngine(
                                Currencies.usd(), domesticHandle,
                                Currencies.eur(), foreignHandle, fxSpotHandle));

                npv = finite(mtm.NPV(), "XCCY MtM NPV");
                int payLegIndex = payForeign ? 1 : 0;
                int receiveLegIndex = 1 - payLegIndex;
                payLegNpvUsd = finite(
                        mtm.legNPV(payLegIndex), "pay-leg NPV in USD");
                receiveLegNpvUsd = finite(
                        mtm.legNPV(receiveLegIndex), "receive-leg NPV in USD");
                payLegNpvInCcy = finite(
                        mtm.inCcyLegNPV(payLegIndex), "pay-leg NPV in currency");
                receiveLegNpvInCcy = finite(
                        mtm.inCcyLegNPV(receiveLegIndex), "receive-leg NPV in currency");
                fairForeignSpread =
                        finite(mtm.fairFxQuoteSpread(), "fair foreign (EUR) spread");
                fairDomesticSpread =
                        finite(mtm.fairFxBaseSpread(), "fair domestic (USD) spread");

                resettableLeg = RESETTABLE_LEG_DOMESTIC;
                fxResetFixingDays = mtm.fxResetFixingDays();
                fxResets = fxResetRows(mtm, evaluationDate);
                Map<FxReset, Double> resetNotionals =
                        resetNotionalByReset(mtm, evaluationDate);
                payCashFlows = mtmCashFlows(
                        mtm.leg(payLegIndex), payCurve, payCurrency,
                        payToUsd, evaluationDate, resetNotionals);
                receiveCashFlows = mtmCashFlows(
                        mtm.leg(receiveLegIndex), receiveCurve, receiveCurrency,
                        receiveToUsd, evaluationDate, resetNotionals);
                engine = ENGINE_MTM;
            } else {
                OvernightIndex payIndex = payForeign ? foreignIndex : domesticIndex;
                OvernightIndex receiveIndex = payForeign ? domesticIndex : foreignIndex;
                double payNotional = payForeign
                        ? normalized.foreignNotional() : normalized.domesticNotional();
                double receiveNotional = payForeign
                        ? normalized.domesticNotional() : normalized.foreignNotional();
                double paySpread = payForeign
                        ? normalized.foreignSpread() : normalized.domesticSpread();
                double receiveSpread = payForeign
                        ? normalized.domesticSpread() : normalized.foreignSpread();

                ConstNotionalCrossCurrencyBasisSwap xccy =
                        new ConstNotionalCrossCurrencyBasisSwap(
                                payNotional, payCurrency, schedule, payIndex,
                                paySpread, normalized.gearing(),
                                receiveNotional, receiveCurrency, schedule, receiveIndex,
                                receiveSpread, normalized.gearing());
                xccy.setPricingEngine(
                        new DiscountingConstNotionalCrossCurrencySwapEngine(
                                Currencies.usd(), domesticHandle,
                                Currencies.eur(), foreignHandle, fxSpotHandle));

                npv = finite(xccy.NPV(), "XCCY NPV");
                payLegNpvUsd = finite(xccy.legNPV(0), "pay-leg NPV in USD");
                receiveLegNpvUsd = finite(xccy.legNPV(1), "receive-leg NPV in USD");
                payLegNpvInCcy = finite(xccy.inCcyLegNPV(0), "pay-leg NPV in currency");
                receiveLegNpvInCcy =
                        finite(xccy.inCcyLegNPV(1), "receive-leg NPV in currency");
                double fairPaySpread = finite(xccy.fairPaySpread(), "fair pay spread");
                double fairRecSpread = finite(xccy.fairRecSpread(), "fair receive spread");
                fairForeignSpread = payForeign ? fairPaySpread : fairRecSpread;
                fairDomesticSpread = payForeign ? fairRecSpread : fairPaySpread;

                payCashFlows = cashFlows(
                        xccy.leg(0), payCurve, payCurrency, payToUsd, evaluationDate);
                receiveCashFlows = cashFlows(
                        xccy.leg(1), receiveCurve, receiveCurrency, receiveToUsd, evaluationDate);
                engine = ENGINE_CONSTANT;
            }

            // DON-82 risks: freeze normalized notionals/spreads/side; bump one
            // curve or spot at a time. Sequential inside the same guard.
            YieldTermStructure usdSpreaded =
                    RiskBumpHelpers.zeroSpreaded(domestic.curve(), RiskBumpHelpers.BP);
            YieldTermStructure eurSpreaded =
                    RiskBumpHelpers.zeroSpreaded(foreign.curve(), RiskBumpHelpers.BP);
            double usdIr01 = finite(
                    priceEngineNpv(
                            normalized, schedule,
                            new Handle<>(usdSpreaded, true),
                            foreignHandle,
                            normalized.fxSpot(),
                            domestic.summary().overnightIndex(),
                            foreign.summary().overnightIndex()) - npv,
                    "usdIr01");
            double eurIr01 = finite(
                    priceEngineNpv(
                            normalized, schedule,
                            domesticHandle,
                            new Handle<>(eurSpreaded, true),
                            normalized.fxSpot(),
                            domestic.summary().overnightIndex(),
                            foreign.summary().overnightIndex()) - npv,
                    "eurIr01");
            double fxDeltaUsd = finite(
                    priceEngineNpv(
                            normalized, schedule,
                            domesticHandle,
                            foreignHandle,
                            RiskBumpHelpers.bumpedFxSpot(normalized.fxSpot()),
                            domestic.summary().overnightIndex(),
                            foreign.summary().overnightIndex()) - npv,
                    "fxDeltaUsd");

            // DON-83 bucketed IR01: USD and EUR key grids, one currency at a time.
            OvernightIndex usdIndex = OisCurveFactory.createIndex(
                    domestic.summary().currency(),
                    domestic.summary().overnightIndex()).index();
            OvernightIndex eurIndex = OisCurveFactory.createIndex(
                    foreign.summary().currency(),
                    foreign.summary().overnightIndex()).index();
            Date[] usdKeys = RiskBumpHelpers.keyRateDates(
                    domestic.curve(), usdIndex, domestic.summary().settlementDays());
            Date[] eurKeys = RiskBumpHelpers.keyRateDates(
                    foreign.curve(), eurIndex, foreign.summary().settlementDays());
            List<Ir01Bucket> usdBucketedIr01 =
                    new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
            List<Ir01Bucket> eurBucketedIr01 =
                    new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
            for (int i = 0; i < RiskBumpHelpers.KEY_RATE_TENORS.size(); i++) {
                YieldTermStructure usdKey = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                        domestic.curve(), usdKeys, i, RiskBumpHelpers.BP);
                double usdBucket = finite(
                        priceEngineNpv(
                                normalized, schedule,
                                new Handle<>(usdKey, true),
                                foreignHandle,
                                normalized.fxSpot(),
                                domestic.summary().overnightIndex(),
                                foreign.summary().overnightIndex()) - npv,
                        "usdBucketedIr01[" + RiskBumpHelpers.KEY_RATE_TENORS.get(i) + "]");
                usdBucketedIr01.add(new Ir01Bucket(
                        RiskBumpHelpers.KEY_RATE_TENORS.get(i), usdBucket));

                YieldTermStructure eurKey = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                        foreign.curve(), eurKeys, i, RiskBumpHelpers.BP);
                double eurBucket = finite(
                        priceEngineNpv(
                                normalized, schedule,
                                domesticHandle,
                                new Handle<>(eurKey, true),
                                normalized.fxSpot(),
                                domestic.summary().overnightIndex(),
                                foreign.summary().overnightIndex()) - npv,
                        "eurBucketedIr01[" + RiskBumpHelpers.KEY_RATE_TENORS.get(i) + "]");
                eurBucketedIr01.add(new Ir01Bucket(
                        RiskBumpHelpers.KEY_RATE_TENORS.get(i), eurBucket));
            }

            XccyResponse.CurveProvenance domesticProvenance =
                    provenance(domestic, normalized);
            XccyResponse.CurveProvenance foreignProvenance =
                    provenance(foreign, normalized);

            return new XccyResponse(
                    normalized.evaluationDate(),
                    normalized.side(),
                    normalized.domesticNotional(),
                    normalized.foreignNotional(),
                    QuantTypeMapper.toLocalDate(schedule.startDate()),
                    effectiveEnd,
                    normalized.tenor(),
                    normalized.foreignSpread(),
                    normalized.domesticSpread(),
                    normalized.gearing(),
                    normalized.fxSpot(),
                    normalized.fxQuoteConvention(),
                    domestic.summary().currency(),
                    foreign.summary().currency(),
                    domestic.summary().overnightIndex(),
                    foreign.summary().overnightIndex(),
                    npv,
                    payLegNpvUsd,
                    receiveLegNpvUsd,
                    payLegNpvInCcy,
                    receiveLegNpvInCcy,
                    fairForeignSpread,
                    fairDomesticSpread,
                    engine,
                    normalized.mode(),
                    resettableLeg,
                    fxResetFixingDays,
                    fxResets,
                    domesticProvenance,
                    foreignProvenance,
                    payCashFlows,
                    receiveCashFlows,
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    usdIr01,
                    eurIr01,
                    fxDeltaUsd,
                    usdBucketedIr01,
                    eurBucketedIr01);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "XCCY pricing failed: " + ex.getMessage(), ex);
        }
    }


    /**
     * Request-local engine NPV for risk bumps. Freezes schedule, notionals,
     * spreads, gearing and side from {@code normalized}; only the supplied
     * curve handles and FX spot change.
     */
    private static double priceEngineNpv(
            Normalized normalized,
            Schedule schedule,
            Handle<YieldTermStructure> domesticHandle,
            Handle<YieldTermStructure> foreignHandle,
            double fxSpot,
            String domesticOvernightIndex,
            String foreignOvernightIndex) {
        Handle<jquant.Quote> fxSpotHandle =
                new Handle<>(new SimpleQuote(fxSpot), true);
        OvernightIndex domesticIndex = OisCurveFactory.indexOnCurve(
                domesticOvernightIndex, domesticHandle);
        OvernightIndex foreignIndex = OisCurveFactory.indexOnCurve(
                foreignOvernightIndex, foreignHandle);
        boolean payForeign = "PAY_FOREIGN".equals(normalized.side());

        if (MODE_MARK_TO_MARKET.equals(normalized.mode())) {
            MtMCrossCurrencyBasisSwap.Type type = payForeign
                    ? MtMCrossCurrencyBasisSwap.Type.ReceiveFxBaseCurrency
                    : MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency;
            MtMCrossCurrencyBasisSwap mtm =
                    new MtMCrossCurrencyBasisSwap(
                            type,
                            normalized.domesticNotional(), Currencies.usd(),
                            schedule, domesticIndex,
                            normalized.domesticSpread(), normalized.gearing(),
                            normalized.foreignNotional(), Currencies.eur(),
                            schedule, foreignIndex,
                            normalized.foreignSpread(), normalized.gearing(),
                            /*isFxBaseCurrencyLegResettable=*/ true);
            mtm.setPricingEngine(
                    new DiscountingMtMCrossCurrencyBasisSwapEngine(
                            Currencies.usd(), domesticHandle,
                            Currencies.eur(), foreignHandle, fxSpotHandle));
            return finite(mtm.NPV(), "XCCY MtM bumped NPV");
        }

        OvernightIndex payIndex = payForeign ? foreignIndex : domesticIndex;
        OvernightIndex receiveIndex = payForeign ? domesticIndex : foreignIndex;
        double payNotional = payForeign
                ? normalized.foreignNotional() : normalized.domesticNotional();
        double receiveNotional = payForeign
                ? normalized.domesticNotional() : normalized.foreignNotional();
        double paySpread = payForeign
                ? normalized.foreignSpread() : normalized.domesticSpread();
        double receiveSpread = payForeign
                ? normalized.domesticSpread() : normalized.foreignSpread();
        Currency payCurrency = payForeign ? Currencies.eur() : Currencies.usd();
        Currency receiveCurrency = payForeign ? Currencies.usd() : Currencies.eur();

        ConstNotionalCrossCurrencyBasisSwap xccy =
                new ConstNotionalCrossCurrencyBasisSwap(
                        payNotional, payCurrency, schedule, payIndex,
                        paySpread, normalized.gearing(),
                        receiveNotional, receiveCurrency, schedule, receiveIndex,
                        receiveSpread, normalized.gearing());
        xccy.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), domesticHandle,
                        Currencies.eur(), foreignHandle, fxSpotHandle));
        return finite(xccy.NPV(), "XCCY bumped NPV");
    }

    private static XccyResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved, Normalized normalized) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new XccyResponse.CurveProvenance(
                summary.currency(),
                summary.overnightIndex(),
                summary.interpolation(),
                summary.interpolatorTrait(),
                summary.evaluationDate(),
                summary.referenceDate(),
                summary.curveEnd(),
                summary.settlementDays(),
                summary.curveDayCounter(),
                resolved.reused(),
                normalized.fxSpot(),
                normalized.fxQuoteConvention());
    }

    private static List<XccyResponse.CashFlowRow> cashFlows(
            List<CashFlow> leg, YieldTermStructure curve, Currency currency,
            double toUsd, Date evaluationDate) {
        List<XccyResponse.CashFlowRow> rows = new ArrayList<>(leg.size());
        int index = 1;
        for (CashFlow flow : leg) {
            if (flow.hasOccurred(evaluationDate, Optional.empty())) {
                continue;
            }
            double amount = finite(flow.amount(), "XCCY cash-flow amount");
            double discountFactor = curve.discount(flow.date());
            double presentValue = amount * discountFactor;
            rows.add(new XccyResponse.CashFlowRow(
                    index++,
                    QuantTypeMapper.toLocalDate(flow.date()),
                    flow instanceof SimpleCashFlow ? "NOTIONAL_EXCHANGE" : "INTEREST",
                    currency.code(),
                    amount,
                    discountFactor,
                    presentValue,
                    presentValue * toUsd));
        }
        return rows;
    }

    /**
     * Projected FX resets on the resettable leg, aligned with the engine's
     * {@code fxResetRates()} / {@code fxResetNotionals()} lists.
     */
    private static List<XccyResponse.FxResetRow> fxResetRows(
            MtMCrossCurrencyBasisSwap mtm, Date evaluationDate) {
        List<Double> rates = mtm.fxResetRates();
        List<Double> notionals = mtm.fxResetNotionals();
        List<XccyResponse.FxResetRow> rows = new ArrayList<>(rates.size());
        int i = 0;
        for (CashFlow flow : mtm.resettingLeg()) {
            if (flow instanceof FxResetCoupon coupon
                    && !coupon.hasOccurred(evaluationDate, Optional.empty())
                    && i < rates.size() && i < notionals.size()) {
                rows.add(new XccyResponse.FxResetRow(
                        i + 1,
                        QuantTypeMapper.toLocalDate(coupon.fxResetDate()),
                        QuantTypeMapper.toLocalDate(coupon.fxResetValueDate()),
                        finite(rates.get(i), "FX reset rate"),
                        finite(notionals.get(i), "FX reset notional")));
                i++;
            }
        }
        return rows;
    }

    /** Reset notionals keyed by the reset object, for rebuilding resetting-leg cash flows. */
    private static Map<FxReset, Double> resetNotionalByReset(
            MtMCrossCurrencyBasisSwap mtm, Date evaluationDate) {
        List<Double> notionals = mtm.fxResetNotionals();
        Map<FxReset, Double> byReset = new IdentityHashMap<>();
        int i = 0;
        for (CashFlow flow : mtm.resettingLeg()) {
            if (flow instanceof FxResetCoupon coupon
                    && !coupon.hasOccurred(evaluationDate, Optional.empty())
                    && i < notionals.size()) {
                byReset.put(coupon.fxReset(), notionals.get(i++));
            }
        }
        return byReset;
    }

    /**
     * Cash-flow rows for a mark-to-market leg. The instrument's original
     * FX-linked flows cannot be priced directly: the engine prices local copies
     * carrying an FX-reset pricer and leaves the instrument untouched. The
     * resetting-leg amounts are rebuilt from the engine's projected reset
     * notionals, so the table matches the engine reset schedule without
     * mutating the instrument or any process-wide FX state.
     */
    private static List<XccyResponse.CashFlowRow> mtmCashFlows(
            List<CashFlow> leg, YieldTermStructure curve, Currency currency,
            double toUsd, Date evaluationDate, Map<FxReset, Double> resetNotionals) {
        List<XccyResponse.CashFlowRow> rows = new ArrayList<>(leg.size());
        int index = 1;
        for (CashFlow flow : leg) {
            if (flow.hasOccurred(evaluationDate, Optional.empty())) {
                continue;
            }
            double amount;
            String type;
            if (flow instanceof FxResetCoupon coupon) {
                Double resetNotional = resetNotionals.get(coupon.fxReset());
                if (resetNotional == null) {
                    continue;
                }
                amount = coupon.underlying().amount()
                        * resetNotional / coupon.constantLegNotional();
                type = "INTEREST";
            } else if (flow instanceof FxResetNotionalExchange exchange) {
                double previous = 0.0;
                if (exchange.previousReset().isPresent()) {
                    Double resetNotional = resetNotionals.get(
                            exchange.previousReset().get());
                    if (resetNotional == null) {
                        continue;
                    }
                    previous = resetNotional;
                }
                double current = 0.0;
                if (exchange.currentReset().isPresent()) {
                    Double resetNotional = resetNotionals.get(
                            exchange.currentReset().get());
                    if (resetNotional == null) {
                        continue;
                    }
                    current = resetNotional;
                }
                amount = previous - current;
                type = "NOTIONAL_EXCHANGE";
            } else {
                amount = finite(flow.amount(), "XCCY cash-flow amount");
                type = flow instanceof SimpleCashFlow ? "NOTIONAL_EXCHANGE" : "INTEREST";
            }
            amount = finite(amount, "XCCY cash-flow amount");
            double discountFactor = curve.discount(flow.date());
            double presentValue = amount * discountFactor;
            rows.add(new XccyResponse.CashFlowRow(
                    index++,
                    QuantTypeMapper.toLocalDate(flow.date()),
                    type,
                    currency.code(),
                    amount,
                    discountFactor,
                    presentValue,
                    presentValue * toUsd));
        }
        return rows;
    }

    private static double finite(double value, String label) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " is not finite");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Demo preset
    // ------------------------------------------------------------------

    private static XccyPreset demoPreset() {
        OisBootstrapRequest foreignCurve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                FOREIGN_CURRENCY,
                FOREIGN_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                eurEstrDemoQuotes());
        XccyRequest request = new XccyRequest(
                DEMO_EVALUATION_DATE,
                null,
                foreignCurve,
                DEFAULT_FX_SPOT,
                FX_QUOTE_CONVENTION,
                "PAY_FOREIGN",
                DEFAULT_DOMESTIC_NOTIONAL,
                null,
                DEFAULT_TENOR,
                null,
                null,
                DEFAULT_FOREIGN_SPREAD,
                DEFAULT_DOMESTIC_SPREAD,
                DEFAULT_GEARING,
                MODE_CONSTANT_NOTIONAL);
        return new XccyPreset(
                DEMO_PRESET_ID,
                "USD/EUR overnight basis swap demo",
                String.format(
                        "Demo USD SOFR versus EUR ESTR constant-notional overnight basis swap at "
                                + "FX %.2f and %+.0f bp EUR basis. The preset payload embeds a demo "
                                + "EUR ESTR OIS curve for API/Swagger clients; the workbench attaches "
                                + "the EUR ESTR session curve from Yield Curves, not a cross-currency "
                                + "implied discount curve. %s "
                                + "A mark-to-market mode is available on the ticket. "
                                + "Attach the USD SOFR and EUR ESTR session curves before analyzing.",
                        DEFAULT_FX_SPOT,
                        DEFAULT_FOREIGN_SPREAD * 10_000.0,
                        DEMO_DISCLAIMER),
                DOMESTIC_CURRENCY,
                DOMESTIC_INDEX,
                FOREIGN_CURRENCY,
                FOREIGN_INDEX,
                request);
    }

    private static List<OisBootstrapRequest.Quote> eurEstrDemoQuotes() {
        double[] rates = {
                0.0205, 0.0204, 0.0202, 0.0198, 0.0195, 0.0194, 0.0196, 0.0199,
                0.0208, 0.0216, 0.0223, 0.0235, 0.0248, 0.0255, 0.0262, 0.0268,
                0.0266, 0.0262
        };
        List<OisBootstrapRequest.Quote> quotes =
                new ArrayList<>(OisCurveFactory.STANDARD_TENORS.length);
        for (int i = 0; i < rates.length; i++) {
            quotes.add(new OisBootstrapRequest.Quote(
                    OisCurveFactory.STANDARD_TENORS[i], rates[i]));
        }
        return quotes;
    }

    // ------------------------------------------------------------------
    // Internal normalized shape
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest domesticRequest,
            OisBootstrapRequest foreignRequest,
            double fxSpot,
            String fxQuoteConvention,
            String side,
            double domesticNotional,
            double foreignNotional,
            LocalDate startDate,
            LocalDate endDate,
            String tenor,
            double foreignSpread,
            double domesticSpread,
            double gearing,
            String mode) {
    }
}
