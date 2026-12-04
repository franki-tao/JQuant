package jquant.service.api.equitytrs;

import jquant.CashFlow;
import jquant.Currency;
import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.cashflows.EquityCashFlow;
import jquant.indexes.Currencies;
import jquant.indexes.EquityIndex;
import jquant.indexes.OvernightIndex;
import jquant.instruments.EquityTotalReturnSwap;
import jquant.instruments.Swap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.equitytrs.dto.EquityTrsEquitySpec;
import jquant.service.api.equitytrs.dto.EquityTrsPreset;
import jquant.service.api.equitytrs.dto.EquityTrsRequest;
import jquant.service.api.equitytrs.dto.EquityTrsResponse;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.calendars.UnitedStates;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Equity total-return swap pricing on the session OIS curve.
 *
 * <p>The required OIS curve plays three roles, exactly as in the accepted
 * workbench design: discounting, the compounded overnight funding forecast and
 * the equity interest / repo curve. The dividend yield is a separate explicit
 * input rebuilt as a request-local {@link FlatForward}; it is never inferred
 * from the OIS curve. Spot and dividend inputs are scalar / one-node objects,
 * so no equity market cache is used: everything is rebuilt on the pricing
 * worker from the request.
 *
 * <p>The instrument and all handles are request-local. All JQuant work runs
 * on the execution guard after the isolated {@link Settings},
 * {@code IndexManager} and {@code IborCoupon.Settings} scopes are opened.
 * The OIS LRU is read with {@link OisCurveCache#resolve}; no derived scenario
 * curve is used in this slice, so {@code resolveUncached} is never called.
 */
@Service
public class EquityTrsPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_EQUITY_NAME = "USD-DEMO-LARGECAP";
    private static final String DEMO_PRESET_ID = "usd-equity-trs-sofr-demo";
    private static final double DEFAULT_NOTIONAL = 10_000_000.0;
    private static final double DEFAULT_MARGIN = 0.0035;
    private static final double DEFAULT_GEARING = 1.0;
    private static final double DEFAULT_SPOT = 5800.0;
    private static final double DEFAULT_DIVIDEND_YIELD = 0.0140;
    private static final String DEFAULT_TENOR = "1Y";
    private static final String DEFAULT_EQUITY_CALENDAR = "US_NYSE";
    private static final String DEFAULT_DIVIDEND_DAY_COUNTER = "ACT_365F";
    private static final String DEFAULT_FUNDING_DAY_COUNTER = "ACT_360";
    private static final String DEFAULT_PAYMENT_CONVENTION = "FOLLOWING";
    private static final String DEFAULT_EQUITY_FREQUENCY = "ONCE";
    private static final double MAX_MARGIN = 0.50;
    private static final double MAX_GEARING = 10.0;
    private static final double MAX_DIVIDEND_YIELD = 1.0;
    private static final String DEMO_DISCLAIMER =
            "Illustrative demo levels only, not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public EquityTrsPricingService(QuantExecutionGuard executionGuard,
                                   OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<EquityTrsPreset> presets() {
        return List.of(demoPreset());
    }

    public EquityTrsResponse analyze(EquityTrsRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(EquityTrsRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an equity TRS request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest curveRequest =
                normalizeCurveRequest(request.discountCurve(), evaluationDate);
        String curveCurrency = curveRequest.currency().trim().toUpperCase();
        String overnightIndex = curveRequest.overnightIndex().trim().toUpperCase();

        EquityTrsEquitySpec equity = request.equity();
        if (equity == null) {
            throw new IllegalArgumentException(
                    "equity is required (name, spot and dividendYield)");
        }
        String equityName = blankToNull(equity.name()) == null
                ? DEMO_EQUITY_NAME : equity.name().trim();
        String equityCurrency = blankToNull(equity.currency()) == null
                ? curveCurrency : equity.currency().trim().toUpperCase();
        if (!equityCurrency.equals(curveCurrency)) {
            throw new IllegalArgumentException(
                    "equity.currency " + equityCurrency
                            + " must match the discount curve currency " + curveCurrency);
        }
        String equityCalendar = canonicalCalendar(
                blankToNull(equity.calendar()) == null
                        ? DEFAULT_EQUITY_CALENDAR : equity.calendar());
        if (equity.spot() == null) {
            throw new IllegalArgumentException("equity.spot is required");
        }
        double spot = equity.spot();
        if (!Double.isFinite(spot) || spot <= 0.0) {
            throw new IllegalArgumentException("equity.spot must be a positive finite number");
        }
        if (equity.dividendYield() == null) {
            throw new IllegalArgumentException(
                    "equity.dividendYield is required (use 0 for no dividend carry)");
        }
        double dividendYield = equity.dividendYield();
        if (!Double.isFinite(dividendYield)
                || Math.abs(dividendYield) >= MAX_DIVIDEND_YIELD) {
            throw new IllegalArgumentException(
                    "equity.dividendYield must be a finite decimal rate between -"
                            + MAX_DIVIDEND_YIELD + " and " + MAX_DIVIDEND_YIELD);
        }
        String dividendDayCounter = canonicalDayCounter(
                equity.dividendDayCounter(), DEFAULT_DIVIDEND_DAY_COUNTER,
                "equity.dividendDayCounter");

        String side = normalizeSide(request.side());
        double notional = request.notional();
        if (!Double.isFinite(notional) || notional <= 0.0) {
            throw new IllegalArgumentException("notional must be a positive finite number");
        }
        double margin = request.margin() == null ? DEFAULT_MARGIN : request.margin();
        if (!Double.isFinite(margin) || Math.abs(margin) >= MAX_MARGIN) {
            throw new IllegalArgumentException(
                    "margin must be a finite decimal rate between -" + MAX_MARGIN
                            + " and " + MAX_MARGIN);
        }
        double gearing = request.gearing() == null ? DEFAULT_GEARING : request.gearing();
        if (!Double.isFinite(gearing) || gearing < 0.0 || gearing > MAX_GEARING) {
            throw new IllegalArgumentException(
                    "gearing must be a finite number between 0 and " + MAX_GEARING);
        }
        String equityPaymentFrequency = normalizeEquityFrequency(
                request.equityPaymentFrequency());
        String fundingDayCounter = canonicalDayCounter(
                request.fundingDayCounter(), DEFAULT_FUNDING_DAY_COUNTER,
                "fundingDayCounter");
        String paymentConvention = canonicalPaymentConvention(request.paymentConvention());
        int paymentDelay = request.paymentDelay() == null ? 0 : request.paymentDelay();
        if (paymentDelay < 0) {
            throw new IllegalArgumentException("paymentDelay must not be negative");
        }

        Calendar equityFixingCalendar = QuantTypeMapper.toCalendar(equityCalendar);
        Calendar fundingFixingCalendar = overnightFixingCalendar(overnightIndex);
        LocalDate rolledSpotDate =
                rollToGoodBusinessDay(evaluationDate, equityFixingCalendar, fundingFixingCalendar);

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
            LocalDate rolledStart = rollToGoodBusinessDay(
                    suppliedStart, equityFixingCalendar, fundingFixingCalendar);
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
                curveRequest,
                equityName,
                equityCurrency,
                equityCalendar,
                spot,
                dividendYield,
                dividendDayCounter,
                side,
                notional,
                effectiveStart,
                endDate,
                tenorLabel,
                margin,
                gearing,
                equityPaymentFrequency,
                fundingDayCounter,
                paymentConvention,
                paymentDelay);
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve, LocalDate evaluationDate) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    "discountCurve is required (a single-curve OIS bootstrap request)");
        }
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException("discountCurve.settlementDays must not be negative");
        }
        LocalDate curveDate = curve.evaluationDate() != null
                ? curve.evaluationDate() : evaluationDate;
        if (!curveDate.equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    "discountCurve.evaluationDate " + curveDate
                            + " must match the equity TRS evaluationDate " + evaluationDate);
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

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return "RECEIVE_EQUITY";
        }
        return switch (raw.trim().toUpperCase()) {
            case "RECEIVE_EQUITY" -> "RECEIVE_EQUITY";
            case "PAY_EQUITY" -> "PAY_EQUITY";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected RECEIVE_EQUITY or PAY_EQUITY)");
        };
    }

    private static String normalizeEquityFrequency(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_EQUITY_FREQUENCY;
        }
        return switch (raw.trim().toUpperCase()) {
            case "ONCE" -> "ONCE";
            case "QUARTERLY" -> "QUARTERLY";
            default -> throw new IllegalArgumentException(
                    "Unsupported equityPaymentFrequency: " + raw
                            + " (expected ONCE or QUARTERLY)");
        };
    }

    private static Frequency equityFrequency(String normalized) {
        return "QUARTERLY".equals(normalized) ? Frequency.QUARTERLY : Frequency.ONCE;
    }

    private static Swap.Type swapType(String normalizedSide) {
        return "PAY_EQUITY".equals(normalizedSide) ? Swap.Type.Payer : Swap.Type.Receiver;
    }

    private static String canonicalCalendar(String raw) {
        String code = raw.trim().toUpperCase().replace('-', '_');
        QuantTypeMapper.toCalendar(code);
        return switch (code) {
            case "NYSE" -> "US_NYSE";
            default -> code;
        };
    }

    private static String canonicalDayCounter(String raw, String fallback, String field) {
        String code = blankToNull(raw) == null
                ? fallback : raw.trim().toUpperCase().replace('-', '_');
        try {
            QuantTypeMapper.toDayCounter(code);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unsupported " + field + ": " + raw, ex);
        }
        return switch (code) {
            case "ACTUAL_365_FIXED" -> "ACT_365F";
            case "ACTUAL_360" -> "ACT_360";
            default -> code;
        };
    }

    private static String canonicalPaymentConvention(String raw) {
        String code = blankToNull(raw) == null
                ? DEFAULT_PAYMENT_CONVENTION
                : raw.trim().toUpperCase().replace('-', '_');
        try {
            QuantTypeMapper.toBusinessDayConvention(code);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unsupported paymentConvention: " + raw, ex);
        }
        return code;
    }

    private static Calendar overnightFixingCalendar(String overnightIndex) {
        return switch (overnightIndex) {
            case "SOFR" -> new UnitedStates(UnitedStates.Market.SOFR);
            case "ESTR" -> new Target();
            case "SONIA" -> new UnitedKingdom(UnitedKingdom.Market.Exchange);
            default -> throw new IllegalArgumentException(
                    "Unsupported overnightIndex: " + overnightIndex
                            + " (expected SOFR, ESTR, or SONIA)");
        };
    }

    private static LocalDate rollToGoodBusinessDay(
            LocalDate date, Calendar equityCalendar, Calendar fundingCalendar) {
        LocalDate candidate = date;
        for (int i = 0; i < 370; i++) {
            Date quantDate = QuantTypeMapper.toQuantDate(candidate);
            if (equityCalendar.isBusinessDay(quantDate)
                    && fundingCalendar.isBusinessDay(quantDate)) {
                return candidate;
            }
            candidate = candidate.plusDays(1);
        }
        throw new IllegalArgumentException(
                "unable to find a good NYSE / overnight business day on or after " + date);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ------------------------------------------------------------------
    // Pricing on the worker
    // ------------------------------------------------------------------

    private EquityTrsResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate = QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve ois = oisCurveCache.resolve(normalized.curveRequest());
            LocalDate curveEnd = ois.summary().curveEnd();
            if (normalized.endDate().isAfter(curveEnd)) {
                throw new IllegalArgumentException(
                        "endDate " + normalized.endDate()
                                + " is past the OIS curve end " + curveEnd
                                + "; use a shorter tenor or extend the quote set");
            }

            Handle<YieldTermStructure> curveHandle = new Handle<>(ois.curve(), true);
            OvernightIndex fundingIndex = OisCurveFactory.indexOnCurve(
                    ois.summary().overnightIndex(), curveHandle);
            Calendar equityCalendar =
                    QuantTypeMapper.toCalendar(normalized.equityCalendar());
            Currency equityCurrency = equityCurrency(normalized.equityCurrency());
            DayCounter dividendDayCounter =
                    QuantTypeMapper.toDayCounter(normalized.dividendDayCounter());
            DayCounter fundingDayCounter =
                    QuantTypeMapper.toDayCounter(normalized.fundingDayCounter());
            BusinessDayConvention paymentConvention =
                    QuantTypeMapper.toBusinessDayConvention(normalized.paymentConvention());

            Handle<Quote> spotHandle =
                    new Handle<>(new SimpleQuote(normalized.spot()), true);
            Handle<YieldTermStructure> dividendHandle = new Handle<>(
                    new FlatForward(evaluationDate, normalized.dividendYield(),
                            dividendDayCounter),
                    true);
            EquityIndex equityIndex = new EquityIndex(
                    normalized.equityName(),
                    equityCalendar,
                    equityCurrency,
                    curveHandle,
                    dividendHandle,
                    spotHandle);

            Schedule schedule = new MakeSchedule()
                    .from(QuantTypeMapper.toQuantDate(normalized.startDate()))
                    .to(QuantTypeMapper.toQuantDate(normalized.endDate()))
                    .withTenor(new Period(3, TimeUnit.MONTHS))
                    .withCalendar(equityCalendar)
                    .withConvention(BusinessDayConvention.FOLLOWING)
                    .withTerminationDateConvention(BusinessDayConvention.FOLLOWING)
                    .backwards()
                    .toSchedule();

            EquityTotalReturnSwap trs = new EquityTotalReturnSwap(
                    swapType(normalized.side()),
                    normalized.notional(),
                    schedule,
                    equityIndex,
                    fundingIndex,
                    fundingDayCounter,
                    normalized.margin(),
                    normalized.gearing(),
                    equityCalendar,
                    paymentConvention,
                    normalized.paymentDelay(),
                    equityFrequency(normalized.equityPaymentFrequency()));
            trs.setPricingEngine(new DiscountingMultiLegSwapEngine(curveHandle));

            double npv = finite(trs.NPV(), "equity TRS NPV");
            double equityLegNpv = finite(trs.equityLegNPV(), "equity-leg NPV");
            double interestRateLegNpv =
                    finite(trs.interestRateLegNPV(), "funding-leg NPV");
            double fairMargin = finite(trs.fairMargin(), "fair margin");

            Date scheduleStart = schedule.startDate();
            Date scheduleEnd = schedule.endDate();
            double equityStartLevel = finite(
                    equityIndex.fixing(scheduleStart, false), "equity start level");
            double equityEndLevel = finite(
                    equityIndex.fixing(scheduleEnd, false), "equity end level");
            String startLevelSource = levelSource(scheduleStart, evaluationDate);
            String endLevelSource = levelSource(scheduleEnd, evaluationDate);
            Double impliedEquityReturn = equityStartLevel != 0.0
                    && Double.isFinite(equityStartLevel)
                    && Double.isFinite(equityEndLevel)
                    ? equityEndLevel / equityStartLevel - 1.0
                    : null;

            List<EquityTrsResponse.CashFlowRow> equityCashFlows =
                    equityCashFlows(trs.equityLeg(), ois.curve(), evaluationDate);
            List<EquityTrsResponse.CashFlowRow> fundingCashFlows =
                    fundingCashFlows(trs.interestRateLeg(), ois.curve(), evaluationDate);

            return new EquityTrsResponse(
                    normalized.evaluationDate(),
                    normalized.side(),
                    normalized.notional(),
                    normalized.startDate(),
                    normalized.endDate(),
                    normalized.tenorLabel(),
                    normalized.margin(),
                    normalized.gearing(),
                    normalized.equityPaymentFrequency(),
                    normalized.fundingDayCounter(),
                    ois.summary().overnightIndex(),
                    normalized.paymentConvention(),
                    normalized.paymentDelay(),
                    normalized.equityName(),
                    normalized.equityCalendar(),
                    normalized.equityCurrency(),
                    normalized.spot(),
                    normalized.dividendYield(),
                    normalized.dividendDayCounter(),
                    npv,
                    equityLegNpv,
                    interestRateLegNpv,
                    fairMargin,
                    equityStartLevel,
                    equityEndLevel,
                    startLevelSource,
                    endLevelSource,
                    impliedEquityReturn,
                    "Discounting",
                    new EquityTrsResponse.OisCurveSummary(
                            ois.summary().currency(),
                            ois.summary().overnightIndex(),
                            ois.summary().interpolation(),
                            ois.summary().interpolatorTrait(),
                            ois.summary().evaluationDate(),
                            ois.summary().referenceDate(),
                            ois.summary().curveEnd(),
                            ois.summary().settlementDays(),
                            ois.summary().curveDayCounter(),
                            ois.reused()),
                    new EquityTrsResponse.EquityProvenance(
                            normalized.equityName(),
                            normalized.equityCalendar(),
                            normalized.equityCurrency(),
                            normalized.evaluationDate(),
                            normalized.spot(),
                            normalized.dividendYield(),
                            normalized.dividendDayCounter(),
                            "CONTINUOUS"),
                    equityCashFlows,
                    fundingCashFlows,
                    (System.nanoTime() - startNanos) / 1_000_000.0);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "equity TRS pricing failed: " + ex.getMessage(), ex);
        }
    }

    private static List<EquityTrsResponse.CashFlowRow> equityCashFlows(
            List<CashFlow> leg, YieldTermStructure curve, Date evaluationDate) {
        List<EquityTrsResponse.CashFlowRow> rows = new ArrayList<>(leg.size());
        int index = 1;
        for (CashFlow flow : leg) {
            if (flow.hasOccurred(evaluationDate, Optional.empty())) {
                continue;
            }
            double amount = finite(flow.amount(), "equity cash-flow amount");
            double discountFactor = curve.discount(flow.date());
            Double periodStartLevel = null;
            Double periodEndLevel = null;
            LocalDate periodStart = null;
            LocalDate periodEnd = null;
            if (flow instanceof EquityCashFlow equityFlow) {
                periodStart = QuantTypeMapper.toLocalDate(equityFlow.baseDate());
                periodEnd = QuantTypeMapper.toLocalDate(equityFlow.fixingDate());
                periodStartLevel = finite(
                        equityFlow.baseFixing(), "equity period start fixing");
                periodEndLevel = finite(
                        equityFlow.indexFixing(), "equity period end fixing");
            }
            rows.add(new EquityTrsResponse.CashFlowRow(
                    index++,
                    QuantTypeMapper.toLocalDate(flow.date()),
                    "EQUITY",
                    amount,
                    discountFactor,
                    amount * discountFactor,
                    periodStart,
                    periodEnd,
                    periodStartLevel,
                    periodEndLevel));
        }
        return rows;
    }

    private static List<EquityTrsResponse.CashFlowRow> fundingCashFlows(
            List<CashFlow> leg, YieldTermStructure curve, Date evaluationDate) {
        List<EquityTrsResponse.CashFlowRow> rows = new ArrayList<>(leg.size());
        int index = 1;
        for (CashFlow flow : leg) {
            if (flow.hasOccurred(evaluationDate, Optional.empty())) {
                continue;
            }
            double amount = finite(flow.amount(), "funding cash-flow amount");
            double discountFactor = curve.discount(flow.date());
            rows.add(new EquityTrsResponse.CashFlowRow(
                    index++,
                    QuantTypeMapper.toLocalDate(flow.date()),
                    "FUNDING",
                    amount,
                    discountFactor,
                    amount * discountFactor,
                    null,
                    null,
                    null,
                    null));
        }
        return rows;
    }

    private static String levelSource(Date levelDate, Date evaluationDate) {
        if (levelDate.serialNumber() < evaluationDate.serialNumber()) {
            return "FIXING";
        }
        if (levelDate.serialNumber() == evaluationDate.serialNumber()) {
            return "SPOT_PROXY";
        }
        return "FORECAST";
    }

    private static Currency equityCurrency(String code) {
        return switch (code) {
            case "USD" -> Currencies.usd();
            case "EUR" -> Currencies.eur();
            case "GBP" -> Currencies.gbp();
            default -> throw new IllegalArgumentException(
                    "Unsupported equity currency: " + code + " (expected USD, EUR, or GBP)");
        };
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

    private static EquityTrsPreset demoPreset() {
        EquityTrsEquitySpec equity = new EquityTrsEquitySpec(
                DEMO_EQUITY_NAME,
                "USD",
                DEFAULT_EQUITY_CALENDAR,
                DEFAULT_SPOT,
                DEFAULT_DIVIDEND_YIELD,
                DEFAULT_DIVIDEND_DAY_COUNTER);
        EquityTrsRequest request = new EquityTrsRequest(
                DEMO_EVALUATION_DATE,
                null,
                equity,
                "RECEIVE_EQUITY",
                DEFAULT_NOTIONAL,
                null,
                null,
                DEFAULT_TENOR,
                DEFAULT_MARGIN,
                DEFAULT_GEARING,
                DEFAULT_EQUITY_FREQUENCY,
                DEFAULT_FUNDING_DAY_COUNTER,
                DEFAULT_PAYMENT_CONVENTION,
                0);
        return new EquityTrsPreset(
                DEMO_PRESET_ID,
                "USD equity total-return swap demo",
                String.format(
                        "Demo %s spot %.0f and a %.2f%% constant dividend yield used to forecast the equity forward, "
                                + "not dividends received. %s Attach the USD SOFR session curve before analyzing.",
                        DEMO_EQUITY_NAME,
                        DEFAULT_SPOT,
                        DEFAULT_DIVIDEND_YIELD * 100.0,
                        DEMO_DISCLAIMER),
                "USD",
                "SOFR",
                request);
    }

    // ------------------------------------------------------------------
    // Internal normalized shape
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest curveRequest,
            String equityName,
            String equityCurrency,
            String equityCalendar,
            double spot,
            double dividendYield,
            String dividendDayCounter,
            String side,
            double notional,
            LocalDate startDate,
            LocalDate endDate,
            String tenorLabel,
            double margin,
            double gearing,
            String equityPaymentFrequency,
            String fundingDayCounter,
            String paymentConvention,
            int paymentDelay) {
    }
}
