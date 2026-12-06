package jquant.service.api.frn;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Settings;
import jquant.cashflows.CompoundingOvernightIndexedCouponPricer;
import jquant.cashflows.Coupon;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.Redemption;
import jquant.indexes.OvernightIndex;
import jquant.instruments.Bond;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.frn.dto.FrnPreset;
import jquant.service.api.frn.dto.FrnRequest;
import jquant.service.api.frn.dto.FrnResponse;
import jquant.service.api.risk.Ir01Bucket;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Session-curve USD SOFR compounded-in-arrears floating-rate note pricing.
 *
 * <p>Assembles official {@link OvernightLeg} + {@link Bond} +
 * {@link DiscountingBondEngine}. Does not use {@code FloatingRateBond},
 * {@code IborLeg}, or {@code BlackIborCouponPricer}. Curves are read through
 * {@link OisCurveCache#resolve} only. Conventions follow ARRC-style SOFR FRN
 * (lookback 2, observation shift, payment lag 2, telescopic value dates).
 */
@Service
public class FrnPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final double DEFAULT_FACE = 1_000_000.0;
    private static final double DEFAULT_SPREAD = 0.0025;
    private static final String DEFAULT_TENOR = "5Y";
    private static final String ENGINE = "Discounting";
    private static final int PAYMENT_LAG = 2;
    private static final int LOOKBACK_DAYS = 2;
    private static final int LOCKOUT_DAYS = 0;
    private static final boolean OBSERVATION_SHIFT = true;
    private static final boolean TELESCOPIC = true;
    private static final String PAYMENT_FREQUENCY = "Quarterly";
    private static final String DAY_COUNTER = "Actual/360";
    private static final String CALENDAR_LABEL = "UnitedStates(SOFR)";
    private static final String BDC_LABEL = "MODIFIED_FOLLOWING";
    private static final String AVERAGING = "Compound";
    private static final String DEMO_DISCLAIMER =
            "Demo spreads and curve pillars are illustrative, not live market data. "
                    + "Attach the USD SOFR session curve before analyzing on the workbench; "
                    + "the workbench does not copy preset pillars.";
    private static final Set<String> CLOSED_TENORS =
            Set.of("1Y", "2Y", "3Y", "5Y", "7Y", "10Y");
    private static final double SPREAD_BUMP = 1.0e-4;
    private static final int FAIR_SPREAD_MAX_ITERS = 8;
    private static final double FAIR_SPREAD_TOL_MONEY = 0.01;

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public FrnPricingService(QuantExecutionGuard executionGuard,
                             OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<FrnPreset> presets() {
        return List.of(usdSpreadDemoPreset(), usdSolveFairSpreadPreset());
    }

    public FrnResponse analyze(FrnRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization
    // ------------------------------------------------------------------

    private static Normalized normalize(FrnRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an FRN request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest curve = normalizeCurveRequest(
                request.curve(), evaluationDate);

        String tenor = blankToNull(request.tenor());
        tenor = tenor == null ? DEFAULT_TENOR : tenor.trim().toUpperCase();
        if (!CLOSED_TENORS.contains(tenor)) {
            throw new IllegalArgumentException(
                    "Unsupported tenor: " + request.tenor()
                            + " (expected one of 1Y, 2Y, 3Y, 5Y, 7Y, 10Y)");
        }
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        double faceAmount = request.faceAmount() == null
                ? DEFAULT_FACE : request.faceAmount();
        if (!Double.isFinite(faceAmount) || faceAmount <= 0.0) {
            throw new IllegalArgumentException(
                    "faceAmount must be a positive finite number");
        }

        boolean solveFairSpread = resolveSolveFairSpread(request);
        Double spread = request.spread();
        if (!solveFairSpread) {
            if (spread == null) {
                throw new IllegalArgumentException(
                        "spread is required when solveFairSpread is false");
            }
            if (!Double.isFinite(spread)) {
                throw new IllegalArgumentException("spread must be finite");
            }
        } else if (spread != null && !Double.isFinite(spread)) {
            throw new IllegalArgumentException("spread must be finite when supplied");
        }

        Calendar calendar = usdSofrCalendar();
        LocalDate issueDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(
                        calendar.advance(
                                QuantTypeMapper.toQuantDate(evaluationDate),
                                2, TimeUnit.DAYS)),
                calendar);
        if (request.issueDate() != null && !request.issueDate().equals(issueDate)) {
            throw new IllegalArgumentException(
                    "issueDate " + request.issueDate()
                            + " must equal the USD SOFR spot start " + issueDate
                            + " (T+2 after evaluationDate " + evaluationDate
                            + ", holiday-rolled); do not issue on the evaluation date");
        }

        LocalDate maturityDate = QuantTypeMapper.toLocalDate(
                calendar.advance(
                        QuantTypeMapper.toQuantDate(issueDate),
                        tenorPeriod,
                        BusinessDayConvention.MODIFIED_FOLLOWING));
        if (request.maturityDate() != null
                && !request.maturityDate().equals(maturityDate)) {
            throw new IllegalArgumentException(
                    "maturityDate " + request.maturityDate()
                            + " must equal issueDate + tenor (" + maturityDate
                            + ") under Modified Following on the SOFR calendar");
        }
        if (!maturityDate.isAfter(issueDate)) {
            throw new IllegalArgumentException(
                    "maturityDate " + maturityDate
                            + " must be after the issue date " + issueDate);
        }

        int settlementDays;
        if (request.settlementDays() != null) {
            if (request.settlementDays() < 0) {
                throw new IllegalArgumentException(
                        "settlementDays must not be negative");
            }
            settlementDays = request.settlementDays();
        } else if (curve.settlementDays() != null) {
            settlementDays = curve.settlementDays();
        } else {
            settlementDays = OisCurveFactory.DEFAULT_SETTLEMENT_DAYS;
        }

        return new Normalized(
                evaluationDate,
                curve,
                issueDate,
                maturityDate,
                tenor,
                tenorPeriod,
                faceAmount,
                spread == null ? 0.0 : spread,
                solveFairSpread,
                settlementDays);
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve, LocalDate evaluationDate) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    "curve is required (attach the USD SOFR session curve from Yield Curves)");
        }
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException(
                    "curve.settlementDays must not be negative");
        }
        LocalDate curveDate = curve.evaluationDate() != null
                ? curve.evaluationDate() : evaluationDate;
        if (!curveDate.equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    "curve.evaluationDate " + curveDate
                            + " must match the FRN evaluationDate " + evaluationDate);
        }
        if (curve.currency() == null || curve.overnightIndex() == null) {
            throw new IllegalArgumentException(
                    "curve must specify currency USD and overnightIndex SOFR");
        }
        String currency = curve.currency().trim().toUpperCase();
        String overnightIndex = curve.overnightIndex().trim().toUpperCase();
        if (!USD_CURRENCY.equals(currency) || !USD_INDEX.equals(overnightIndex)) {
            throw new IllegalArgumentException(
                    "FRN requires currency USD and overnightIndex SOFR; got "
                            + currency + "/" + overnightIndex
                            + ". Bootstrap the USD SOFR session in Yield Curves.");
        }
        OisBootstrapRequest normalized = new OisBootstrapRequest(
                curveDate,
                USD_CURRENCY,
                USD_INDEX,
                curve.interpolation(),
                curve.settlementDays(),
                curve.quotes());
        OisCurveFactory.validateRequest(normalized);
        return normalized;
    }

    private static boolean resolveSolveFairSpread(FrnRequest request) {
        if (request.solveFairSpread() != null) {
            return request.solveFairSpread();
        }
        return request.spread() == null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static Calendar usdSofrCalendar() {
        return new UnitedStates(UnitedStates.Market.SOFR);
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
                "unable to roll " + date + " to a SOFR business day");
    }

    // ------------------------------------------------------------------
    // Pricing
    // ------------------------------------------------------------------

    private FrnResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        OisCurveCache.ResolvedCurve resolved =
                oisCurveCache.resolve(normalized.curve());
        if (normalized.maturityDate().isAfter(resolved.summary().curveEnd())) {
            throw new IllegalArgumentException(
                    "maturityDate " + normalized.maturityDate()
                            + " is past the USD OIS curve end "
                            + resolved.summary().curveEnd()
                            + "; use a shorter tenor or extend the quote set");
        }

        YieldTermStructure curve = resolved.curve();
        Calendar calendar = usdSofrCalendar();
        Handle<YieldTermStructure> curveHandle = new Handle<>(curve, true);
        OvernightIndex sofr =
                OisCurveFactory.indexOnCurve(USD_INDEX, curveHandle);

        Schedule schedule = buildSchedule(normalized, calendar);

        double fairSpread = solveFairSpread(
                normalized, schedule, sofr, calendar, curve, curveHandle);
        double appliedSpread = normalized.solveFairSpread()
                ? fairSpread : normalized.spread();

        PricedFrn priced = priceOnCurve(
                normalized, schedule, sofr, calendar, curve, curveHandle,
                appliedSpread);

        // Parallel IR01 with frozen applied spread.
        YieldTermStructure spreaded =
                RiskBumpHelpers.zeroSpreaded(curve, RiskBumpHelpers.BP);
        Handle<YieldTermStructure> spreadedHandle = new Handle<>(spreaded, true);
        OvernightIndex bumpedSofr =
                OisCurveFactory.indexOnCurve(USD_INDEX, spreadedHandle);
        double bumpedSettlement = priceOnCurve(
                normalized, schedule, bumpedSofr, calendar, spreaded,
                spreadedHandle, appliedSpread).npv();
        double ir01 = bumpedSettlement - priced.npv();
        if (!Double.isFinite(ir01)) {
            throw new IllegalArgumentException(
                    "IR01 bump produced a non-finite settlement value");
        }

        OvernightIndex calendarIndex = OisCurveFactory.createIndex(
                USD_CURRENCY, USD_INDEX).index();
        Date[] keyDates = RiskBumpHelpers.keyRateDates(
                curve, calendarIndex, resolved.summary().settlementDays());
        List<Ir01Bucket> bucketedIr01 =
                new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
        for (int i = 0; i < RiskBumpHelpers.KEY_RATE_TENORS.size(); i++) {
            YieldTermStructure keyCurve = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                    curve, keyDates, i, RiskBumpHelpers.BP);
            Handle<YieldTermStructure> keyHandle = new Handle<>(keyCurve, true);
            OvernightIndex keySofr =
                    OisCurveFactory.indexOnCurve(USD_INDEX, keyHandle);
            double keyNpv = priceOnCurve(
                    normalized, schedule, keySofr, calendar, keyCurve,
                    keyHandle, appliedSpread).npv();
            if (!Double.isFinite(keyNpv)) {
                throw new IllegalArgumentException(
                        "bucketed IR01 bump at "
                                + RiskBumpHelpers.KEY_RATE_TENORS.get(i)
                                + " produced a non-finite settlement value");
            }
            bucketedIr01.add(new Ir01Bucket(
                    RiskBumpHelpers.KEY_RATE_TENORS.get(i),
                    keyNpv - priced.npv()));
        }

        List<FrnResponse.CashFlowRow> cashFlows = collectCashflows(
                priced.cashFlows(), curve, evaluationDate);

        return new FrnResponse(
                normalized.evaluationDate(),
                USD_CURRENCY,
                USD_INDEX,
                normalized.issueDate(),
                normalized.maturityDate(),
                normalized.tenor(),
                normalized.faceAmount(),
                appliedSpread,
                fairSpread,
                priced.npv(),
                priced.cleanPrice(),
                priced.dirtyPrice(),
                priced.accruedAmount(),
                ENGINE,
                PAYMENT_FREQUENCY,
                DAY_COUNTER,
                CALENDAR_LABEL,
                BDC_LABEL,
                PAYMENT_LAG,
                LOOKBACK_DAYS,
                LOCKOUT_DAYS,
                OBSERVATION_SHIFT,
                AVERAGING,
                TELESCOPIC,
                provenance(resolved),
                cashFlows,
                DEMO_DISCLAIMER,
                (System.nanoTime() - startNanos) / 1_000_000.0,
                ir01,
                bucketedIr01);
    }

    private static Schedule buildSchedule(Normalized normalized, Calendar calendar) {
        return new MakeSchedule()
                .from(QuantTypeMapper.toQuantDate(normalized.issueDate()))
                .to(QuantTypeMapper.toQuantDate(normalized.maturityDate()))
                .withFrequency(Frequency.QUARTERLY)
                .withCalendar(calendar)
                .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .withTerminationDateConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .forwards()
                .toSchedule();
    }

    /**
     * Builds OvernightLeg + Bond and returns settlement / clean / dirty.
     * Rejects any overnight fixing strictly before the evaluation date.
     */
    private PricedFrn priceOnCurve(
            Normalized normalized,
            Schedule schedule,
            OvernightIndex sofr,
            Calendar calendar,
            YieldTermStructure curve,
            Handle<YieldTermStructure> curveHandle,
            double spread) {
        List<CashFlow> coupons = new OvernightLeg(schedule, sofr)
                .withNotionals(normalized.faceAmount())
                .withPaymentDayCounter(new Actual360(false))
                .withPaymentAdjustment(BusinessDayConvention.MODIFIED_FOLLOWING)
                .withPaymentCalendar(calendar)
                .withPaymentLag(PAYMENT_LAG)
                .withGearings(1.0)
                .withSpreads(spread)
                .withLookbackDays(LOOKBACK_DAYS)
                .withLockoutDays(LOCKOUT_DAYS)
                .withObservationShift(OBSERVATION_SHIFT)
                .withTelescopicValueDates(TELESCOPIC)
                .withAveragingMethod(RateAveraging.Compound)
                .withCouponPricer(new CompoundingOvernightIndexedCouponPricer())
                .build();

        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        rejectHistoricFixings(coupons, evaluationDate, normalized.evaluationDate());

        Bond bond = new Bond(
                normalized.settlementDays(),
                calendar,
                QuantTypeMapper.toQuantDate(normalized.issueDate()),
                coupons);
        bond.setPricingEngine(new DiscountingBondEngine(curveHandle));

        double settlementValue = finite(bond.settlementValue(), "settlement value");
        double cleanPrice = finite(bond.cleanPrice(), "clean price");
        double dirtyPrice = finite(bond.dirtyPrice(), "dirty price");
        double accrued = finite(bond.accruedAmount(), "accrued amount");

        return new PricedFrn(
                settlementValue,
                cleanPrice,
                dirtyPrice,
                accrued,
                bond.cashflows());
    }

    private static void rejectHistoricFixings(
            List<CashFlow> coupons,
            Date evaluationDate,
            LocalDate evaluationLocal) {
        for (CashFlow cashFlow : coupons) {
            if (!(cashFlow instanceof OvernightIndexedCoupon coupon)) {
                continue;
            }
            for (Date fixing : coupon.fixingDates()) {
                if (fixing == null || fixing.serialNumber() == 0) {
                    continue;
                }
                if (TimeUtils.less(fixing, evaluationDate)) {
                    throw new IllegalArgumentException(
                            "overnight fixing date "
                                    + QuantTypeMapper.toLocalDate(fixing)
                                    + " is strictly before the evaluationDate "
                                    + evaluationLocal
                                    + "; historic SOFR fixings are not supported "
                                    + "(the FRN must start at SOFR T+2 with lookback 2)");
                }
            }
        }
    }

    /**
     * Solves spread so dirty settlement ≈ face. On a single SOFR curve a par
     * FRN has fairSpread near 0. Always reported; used as the applied coupon
     * when solveFairSpread is true.
     */
    private double solveFairSpread(
            Normalized normalized,
            Schedule schedule,
            OvernightIndex sofr,
            Calendar calendar,
            YieldTermStructure curve,
            Handle<YieldTermStructure> curveHandle) {
        double spread = 0.0;
        for (int iter = 0; iter < FAIR_SPREAD_MAX_ITERS; iter++) {
            double base = priceOnCurve(
                    normalized, schedule, sofr, calendar, curve, curveHandle,
                    spread).npv();
            double residual = normalized.faceAmount() - base;
            if (Math.abs(residual) <= FAIR_SPREAD_TOL_MONEY) {
                return spread;
            }
            double bumped = priceOnCurve(
                    normalized, schedule, sofr, calendar, curve, curveHandle,
                    spread + SPREAD_BUMP).npv();
            double derivative = (bumped - base) / SPREAD_BUMP;
            if (!Double.isFinite(derivative) || Math.abs(derivative) < 1.0e-8) {
                throw new IllegalArgumentException(
                        "unable to solve fair spread: spread annuity is degenerate");
            }
            spread = spread + residual / derivative;
            if (!Double.isFinite(spread)) {
                throw new IllegalArgumentException(
                        "fair spread solve produced a non-finite value");
            }
        }
        double finalSettlement = priceOnCurve(
                normalized, schedule, sofr, calendar, curve, curveHandle,
                spread).npv();
        if (Math.abs(normalized.faceAmount() - finalSettlement)
                > Math.max(1.0, normalized.faceAmount() * 1.0e-6)) {
            throw new IllegalArgumentException(
                    "fair spread solve did not converge to par settlement");
        }
        return spread;
    }

    private static List<FrnResponse.CashFlowRow> collectCashflows(
            List<CashFlow> cashFlows,
            YieldTermStructure curve,
            Date evaluationDate) {
        List<FrnResponse.CashFlowRow> rows = new ArrayList<>();
        int index = 0;
        for (CashFlow cashFlow : cashFlows) {
            if (TimeUtils.leq(cashFlow.date(), evaluationDate)) {
                continue;
            }
            index++;
            String type;
            LocalDate accrualStart = null;
            LocalDate accrualEnd = null;
            Double rate = null;
            if (cashFlow instanceof Redemption) {
                type = "REDEMPTION";
            } else if (cashFlow instanceof OvernightIndexedCoupon coupon) {
                type = "OVERNIGHT";
                accrualStart = QuantTypeMapper.toLocalDate(coupon.accrualStartDate());
                accrualEnd = QuantTypeMapper.toLocalDate(coupon.accrualEndDate());
                rate = finite(coupon.rate(), "coupon rate");
            } else if (cashFlow instanceof Coupon coupon) {
                type = "COUPON";
                accrualStart = QuantTypeMapper.toLocalDate(coupon.accrualStartDate());
                accrualEnd = QuantTypeMapper.toLocalDate(coupon.accrualEndDate());
                rate = finite(coupon.rate(), "coupon rate");
            } else {
                type = "CASHFLOW";
            }
            double amount = finite(cashFlow.amount(), "cashflow amount");
            double discountFactor = finite(
                    curve.discount(cashFlow.date()), "discount factor");
            double presentValue = finite(amount * discountFactor, "cashflow PV");
            rows.add(new FrnResponse.CashFlowRow(
                    index,
                    QuantTypeMapper.toLocalDate(cashFlow.date()),
                    accrualStart,
                    accrualEnd,
                    type,
                    rate,
                    amount,
                    discountFactor,
                    presentValue));
        }
        return rows;
    }

    private static FrnResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new FrnResponse.CurveProvenance(
                summary.currency(),
                summary.overnightIndex(),
                summary.interpolation(),
                summary.interpolatorTrait(),
                summary.evaluationDate(),
                summary.referenceDate(),
                summary.curveEnd(),
                summary.settlementDays(),
                summary.curveDayCounter(),
                resolved.reused());
    }

    private static double finite(double value, String label) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " is not finite");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Presets
    // ------------------------------------------------------------------

    private static FrnPreset usdSpreadDemoPreset() {
        OisBootstrapRequest curve = demoCurve();
        // Issue date is SOFR T+2 after 2026-12-01 = 2026-12-03
        FrnRequest request = new FrnRequest(
                DEMO_EVALUATION_DATE,
                curve,
                LocalDate.of(2026, 12, 3),
                LocalDate.of(2031, 12, 3),
                DEFAULT_TENOR,
                DEFAULT_FACE,
                DEFAULT_SPREAD,
                false,
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS);
        return new FrnPreset(
                "usd-sofr-frn-5y-demo",
                "USD SOFR 5Y FRN (25 bp spread)",
                "5-year USD SOFR compounded-in-arrears FRN with a 25 bp quoted margin "
                        + "(off market versus a near-par single-curve FRN so NPV and IR01 "
                        + "are visible). Discounted and forecast on the same SOFR curve. "
                        + "The preset embeds a demo USD SOFR curve for API/Swagger clients; "
                        + "the workbench attaches the USD SOFR session from Yield Curves and "
                        + "does not copy pillars. " + DEMO_DISCLAIMER,
                USD_CURRENCY,
                USD_INDEX,
                request);
    }

    private static FrnPreset usdSolveFairSpreadPreset() {
        OisBootstrapRequest curve = demoCurve();
        FrnRequest request = new FrnRequest(
                DEMO_EVALUATION_DATE,
                curve,
                LocalDate.of(2026, 12, 3),
                LocalDate.of(2031, 12, 3),
                DEFAULT_TENOR,
                DEFAULT_FACE,
                null,
                true,
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS);
        return new FrnPreset(
                "usd-sofr-frn-5y-par",
                "USD SOFR 5Y FRN (solve fair spread)",
                "5-year USD SOFR compounded FRN with fair spread solved so dirty "
                        + "settlement ≈ face. On a single SOFR curve the fair spread is "
                        + "near zero. The preset embeds a demo USD SOFR curve for "
                        + "API/Swagger clients; the workbench attaches the USD SOFR "
                        + "session and does not copy pillars. " + DEMO_DISCLAIMER,
                USD_CURRENCY,
                USD_INDEX,
                request);
    }

    private static OisBootstrapRequest demoCurve() {
        return new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                USD_CURRENCY,
                USD_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                usdSofrDemoQuotes());
    }

    private static List<OisBootstrapRequest.Quote> usdSofrDemoQuotes() {
        // Same illustrative pillars as the OIS / CapFloor USD demo curve.
        double[] rates = {
                0.0433, 0.0430, 0.0425, 0.0410, 0.0395, 0.0382, 0.0365, 0.0355,
                0.0348, 0.0350, 0.0355, 0.0365, 0.0378, 0.0385, 0.0392, 0.0398,
                0.0396, 0.0390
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
    // Internal records
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest curve,
            LocalDate issueDate,
            LocalDate maturityDate,
            String tenor,
            Period tenorPeriod,
            double faceAmount,
            double spread,
            boolean solveFairSpread,
            int settlementDays) {
    }

    private record PricedFrn(
            double npv,
            double cleanPrice,
            double dirtyPrice,
            double accruedAmount,
            List<CashFlow> cashFlows) {
    }
}
