package jquant.service.api.bond;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.Handle;
import jquant.RelinkableHandle;
import jquant.Settings;
import jquant.cashflows.Duration;
import jquant.cashflows.Redemption;
import jquant.indexes.OvernightIndex;
import jquant.instruments.Bond;
import jquant.instruments.FixedRateBond;
import jquant.instruments.QuoteBumpRevalue;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.pricingengines.bond.BondFunctions;
import jquant.quotes.SimpleQuote;
import jquant.service.api.bond.dto.FixedRateBondRequest;
import jquant.service.api.bond.dto.FixedRateBondResponse;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.risk.Ir01Bucket;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class BondPricingService {

    private static final double DV01_BUMP_BPS = 1.0;
    private static final String FLAT_DV01_METHOD =
            "central ±" + formatBump(DV01_BUMP_BPS) + "bp parallel flat discount-rate bump";
    private static final String OIS_DV01_METHOD =
            "central ±" + formatBump(DV01_BUMP_BPS) + "bp parallel OIS quote bump";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public BondPricingService(QuantExecutionGuard executionGuard, OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    private enum DiscountMode {
        FLAT,
        OIS_CURVE
    }

    public FixedRateBondResponse analyzeFixedRateBond(FixedRateBondRequest req) {
        if (!req.maturityDate().isAfter(req.issueDate())) {
            throw new IllegalArgumentException("maturityDate must be strictly after issueDate");
        }
        if (req.marketCleanPrice() != null
                && (!Double.isFinite(req.marketCleanPrice()) || req.marketCleanPrice() <= 0.0)) {
            throw new IllegalArgumentException("marketCleanPrice must be a positive finite number");
        }

        DiscountMode mode = resolveDiscountMode(req);
        OisBootstrapRequest curveRequest = null;
        if (mode == DiscountMode.FLAT) {
            if (!Double.isFinite(req.discountRate())) {
                throw new IllegalArgumentException("discountRate must be a finite number");
            }
        } else {
            curveRequest = normalizeCurveRequest(req);
            OisCurveFactory.validateRequest(curveRequest);
        }

        OisBootstrapRequest resolvedCurveRequest = curveRequest;
        return executionGuard.execute(() -> computeFixedRateBond(req, mode, resolvedCurveRequest));
    }

    public List<Map<String, Object>> presets() {
        return List.of(
                Map.of(
                        "id", "ust-5y",
                        "name", "US Treasury 5Y (4.25%)",
                        "description", "Benchmark 5-year semiannual US government bond priced on a 4.50% flat curve",
                        "request", new FixedRateBondRequest(
                                LocalDate.of(2025, 1, 15),
                                LocalDate.of(2025, 1, 15),
                                LocalDate.of(2030, 1, 15),
                                1_000_000.0,
                                0.0425,
                                0.0450,
                                1,
                                100.0,
                                "SEMIANNUAL",
                                "ACT_ACT_ISMA",
                                "US_GOV",
                                "COMPOUNDED",
                                "MODIFIED_FOLLOWING",
                                null,
                                null,
                                null
                        )
                ),
                Map.of(
                        "id", "corp-10y",
                        "name", "IG Corporate 10Y (5.50%)",
                        "description", "10-year 30/360 semiannual corporate bond priced at a 5.15% discount rate",
                        "request", new FixedRateBondRequest(
                                LocalDate.of(2025, 3, 3),
                                LocalDate.of(2024, 9, 1),
                                LocalDate.of(2034, 9, 1),
                                5_000_000.0,
                                0.0550,
                                0.0515,
                                2,
                                100.0,
                                "SEMIANNUAL",
                                "THIRTY_360_USA",
                                "US_SETTLEMENT",
                                "COMPOUNDED",
                                "MODIFIED_FOLLOWING",
                                null,
                                null,
                                null
                        )
                ),
                Map.of(
                        "id", "bund-7y",
                        "name", "EUR Bund 7Y (2.60%)",
                        "description", "Annual TARGET-calendar European sovereign bond",
                        "request", new FixedRateBondRequest(
                                LocalDate.of(2025, 2, 10),
                                LocalDate.of(2025, 2, 10),
                                LocalDate.of(2032, 2, 10),
                                2_000_000.0,
                                0.0260,
                                0.0245,
                                2,
                                100.0,
                                "ANNUAL",
                                "ACT_ACT_ISMA",
                                "TARGET",
                                "COMPOUNDED",
                                "MODIFIED_FOLLOWING",
                                null,
                                null,
                                null
                        )
                )
        );
    }

    private DiscountMode resolveDiscountMode(FixedRateBondRequest req) {
        String mode = req.discountMode();
        if (mode == null || mode.isBlank()) {
            return req.discountCurve() != null ? DiscountMode.OIS_CURVE : DiscountMode.FLAT;
        }
        return switch (mode.trim().toUpperCase(Locale.ROOT)) {
            case "FLAT" -> DiscountMode.FLAT;
            case "OIS_CURVE" -> {
                if (req.discountCurve() == null) {
                    throw new IllegalArgumentException(
                            "discountCurve is required when discountMode is OIS_CURVE");
                }
                yield DiscountMode.OIS_CURVE;
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported discountMode: " + mode + " (expected FLAT or OIS_CURVE)");
        };
    }

    /**
     * Fills a missing curve evaluation date from the bond and rejects a
     * mismatch. The OIS curve reference date is the evaluation date, so a
     * bond settling at T+n on a curve with any settlement basis still
     * discounts at a non-negative time; the curve's own settlement days are
     * left untouched.
     */
    private OisBootstrapRequest normalizeCurveRequest(FixedRateBondRequest req) {
        OisBootstrapRequest curve = req.discountCurve();
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException("discountCurve.settlementDays must be zero or positive");
        }
        LocalDate curveEvaluationDate = curve.evaluationDate();
        if (curveEvaluationDate == null) {
            curveEvaluationDate = req.evaluationDate();
        } else if (!curveEvaluationDate.equals(req.evaluationDate())) {
            throw new IllegalArgumentException(
                    "discountCurve.evaluationDate (" + curveEvaluationDate
                            + ") must match the bond evaluationDate (" + req.evaluationDate() + ")");
        }
        return new OisBootstrapRequest(
                curveEvaluationDate,
                curve.currency(),
                curve.overnightIndex(),
                curve.interpolation(),
                curve.settlementDays(),
                curve.quotes());
    }

    public static FixedRateBond fixedRateBond(Date issueDate, Date maturityDate, Frequency frequency,
                                             Calendar calendar, DayCounter dayCounter,
                                             BusinessDayConvention bdc, int settlementDays,
                                             double faceAmount, double couponRate, double redemption) {
        Schedule schedule = new Schedule(issueDate, maturityDate, new Period(frequency), calendar,
                BusinessDayConvention.UNADJUSTED, BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());
        return new FixedRateBond(settlementDays, faceAmount, schedule, new double[]{couponRate},
                dayCounter, bdc, redemption, issueDate);
    }

    private FixedRateBondResponse computeFixedRateBond(
            FixedRateBondRequest req,
            DiscountMode mode,
            OisBootstrapRequest curveRequest) {
        long startNanos = System.nanoTime();

        Date evalDate = QuantTypeMapper.toQuantDate(req.evaluationDate());
        Date issueDate = QuantTypeMapper.toQuantDate(req.issueDate());
        Date maturityDate = QuantTypeMapper.toQuantDate(req.maturityDate());

        Settings.instance.evaluationDate().equal(evalDate);

        Calendar calendar = QuantTypeMapper.toCalendar(req.calendar());
        DayCounter dayCounter = QuantTypeMapper.toDayCounter(req.dayCounter());
        Frequency frequency = QuantTypeMapper.toFrequency(req.frequency());
        Compounding compounding = QuantTypeMapper.toCompounding(req.compounding());
        BusinessDayConvention bdc = QuantTypeMapper.toBusinessDayConvention(req.businessDayConvention());

        FixedRateBond bond = fixedRateBond(issueDate, maturityDate, frequency, calendar, dayCounter,
                bdc, req.settlementDays(), req.faceAmount(), req.couponRate(), req.redemption());

        YieldTermStructure discountCurve;
        RelinkableHandle<YieldTermStructure> curveHandle;
        FixedRateBondResponse.DiscountCurveSummary curveSummary = null;
        BumpResult bump;

        if (mode == DiscountMode.FLAT) {
            SimpleQuote rateQuote = new SimpleQuote(req.discountRate());
            FlatForward flatCurve = new FlatForward(
                    evalDate,
                    new Handle<>(rateQuote, true),
                    dayCounter,
                    compounding,
                    frequency);
            discountCurve = flatCurve;
            curveHandle = new RelinkableHandle<>(flatCurve, true);
            bond.setPricingEngine(new DiscountingBondEngine(curveHandle));

            QuoteBumpRevalue.Result result =
                    QuoteBumpRevalue.centralPvChangeForRateQuotes(bond, rateQuote);
            bump = new BumpResult(result.bump(), result.basePv(), result.upPv(), result.downPv());
        } else {
            OisCurveCache.ResolvedCurve resolved = oisCurveCache.resolve(curveRequest);
            if (req.maturityDate().isAfter(resolved.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "bond maturity " + req.maturityDate()
                                + " is past the curve end " + resolved.summary().curveEnd()
                                + "; use a shorter maturity or extend the quote set");
            }
            discountCurve = resolved.curve();
            curveHandle = new RelinkableHandle<>(discountCurve, true);
            bond.setPricingEngine(new DiscountingBondEngine(curveHandle));
            curveSummary = new FixedRateBondResponse.DiscountCurveSummary(
                    resolved.summary().currency(),
                    resolved.summary().overnightIndex(),
                    resolved.summary().interpolation(),
                    resolved.summary().interpolatorTrait(),
                    resolved.summary().evaluationDate(),
                    resolved.summary().referenceDate(),
                    resolved.summary().curveEnd(),
                    resolved.summary().settlementDays(),
                    resolved.summary().curveDayCounter(),
                    resolved.reused());
            bump = quoteBumpOnOisCurve(bond, curveHandle, discountCurve, curveRequest);
        }

        Date settlementDate = bond.settlementDate();
        double cleanPrice = bond.cleanPrice();
        double dirtyPrice = bond.dirtyPrice();
        double accrued = bond.accruedAmount(settlementDate);
        double settlementValue = bond.settlementValue();
        double npv = bond.NPV();

        // DON-82 IR01: +1bp continuous zero spread on the same discount curve
        // used for settlementValue (FLAT or OIS). Dedicated Handle — does not
        // mutate the RelinkableHandle link used by quoteBump. Restore the base
        // engine in finally (DON-83 refinement).
        DiscountingBondEngine baseEngine = new DiscountingBondEngine(curveHandle);
        double ir01;
        try {
            YieldTermStructure spreadedCurve =
                    RiskBumpHelpers.zeroSpreaded(discountCurve, RiskBumpHelpers.BP);
            bond.setPricingEngine(new DiscountingBondEngine(new Handle<>(spreadedCurve, true)));
            double bumpedSettlementValue = bond.settlementValue();
            if (!Double.isFinite(bumpedSettlementValue)) {
                throw new IllegalArgumentException("IR01 bump produced a non-finite settlement value");
            }
            ir01 = bumpedSettlementValue - settlementValue;
        } finally {
            bond.setPricingEngine(baseEngine);
        }

        // DON-83 bucketed IR01: OIS only. FLAT returns null (no pillar structure).
        List<Ir01Bucket> bucketedIr01 = null;
        if (mode == DiscountMode.OIS_CURVE) {
            OvernightIndex index = null;
            int settlementDays = 0;
            if (curveSummary != null && curveSummary.overnightIndex() != null) {
                index = OisCurveFactory.createIndex(
                        curveSummary.currency(), curveSummary.overnightIndex()).index();
                settlementDays = curveSummary.settlementDays();
            }
            Date[] keyDates = RiskBumpHelpers.keyRateDates(discountCurve, index, settlementDays);
            bucketedIr01 = new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
            for (int i = 0; i < RiskBumpHelpers.KEY_RATE_TENORS.size(); i++) {
                try {
                    YieldTermStructure keyCurve = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                            discountCurve, keyDates, i, RiskBumpHelpers.BP);
                    bond.setPricingEngine(new DiscountingBondEngine(new Handle<>(keyCurve, true)));
                    double bumped = bond.settlementValue();
                    if (!Double.isFinite(bumped)) {
                        throw new IllegalArgumentException(
                                "bucketed IR01 bump at "
                                        + RiskBumpHelpers.KEY_RATE_TENORS.get(i)
                                        + " produced a non-finite settlement value");
                    }
                    bucketedIr01.add(new Ir01Bucket(
                            RiskBumpHelpers.KEY_RATE_TENORS.get(i),
                            bumped - settlementValue));
                } finally {
                    bond.setPricingEngine(baseEngine);
                }
            }
        }

        double ytm = BondFunctions.yield(
                bond,
                new Bond.Price(cleanPrice, Bond.Price.Type.CLEAN),
                dayCounter,
                compounding,
                frequency,
                settlementDate);
        double macaulayDuration = BondFunctions.duration(
                bond, ytm, dayCounter, compounding, frequency, Duration.Type.Macaulay, settlementDate);
        double modifiedDuration = BondFunctions.duration(
                bond, ytm, dayCounter, compounding, frequency, Duration.Type.Modified, settlementDate);
        double convexity = BondFunctions.convexity(
                bond, ytm, dayCounter, compounding, frequency, settlementDate);
        double bpv = BondFunctions.basisPointValue(
                bond, ytm, dayCounter, compounding, frequency, settlementDate);
        double yvbp = BondFunctions.yieldValueBasisPoint(
                bond, ytm, dayCounter, compounding, frequency, settlementDate);
        double zSpread = BondFunctions.zSpread(
                bond,
                new Bond.Price(cleanPrice, Bond.Price.Type.CLEAN),
                discountCurve,
                compounding,
                frequency,
                settlementDate);
        double parZSpread = BondFunctions.zSpread(
                bond,
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                discountCurve,
                compounding,
                frequency,
                settlementDate);
        Double marketZSpread = null;
        if (req.marketCleanPrice() != null) {
            marketZSpread = BondFunctions.zSpread(
                    bond,
                    new Bond.Price(req.marketCleanPrice(), Bond.Price.Type.CLEAN),
                    discountCurve,
                    compounding,
                    frequency,
                    settlementDate);
        }

        List<FixedRateBondResponse.CashFlowRow> cashFlowRows = new ArrayList<>();
        int idx = 1;
        for (CashFlow cf : bond.cashflows()) {
            Date cfDate = cf.date();
            if (cfDate.serialNumber() <= settlementDate.serialNumber()) {
                continue;
            }
            double df = discountCurve.discount(cfDate, false);
            double amt = cf.amount();
            String type = (cf instanceof Redemption) ? "REDEMPTION" : "COUPON";
            cashFlowRows.add(new FixedRateBondResponse.CashFlowRow(
                    idx++,
                    QuantTypeMapper.toLocalDate(cfDate),
                    type,
                    amt,
                    df,
                    amt * df));
        }

        List<FixedRateBondResponse.PriceYieldPoint> curvePoints = new ArrayList<>();
        double centerYield = ytm;
        for (int step = -8; step <= 8; step++) {
            double y = Math.max(0.0005, centerYield + step * 0.0025);
            double cp = BondFunctions.cleanPrice(bond, y, dayCounter, compounding, frequency, settlementDate);
            double dp = BondFunctions.dirtyPrice(bond, y, dayCounter, compounding, frequency, settlementDate);
            curvePoints.add(new FixedRateBondResponse.PriceYieldPoint(y * 100.0, cp, dp));
        }

        double elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0;

        return new FixedRateBondResponse(
                req.evaluationDate(),
                QuantTypeMapper.toLocalDate(settlementDate),
                QuantTypeMapper.toLocalDate(bond.maturityDate()),
                req.faceAmount(),
                cleanPrice,
                dirtyPrice,
                accrued,
                settlementValue,
                npv,
                ytm,
                macaulayDuration,
                modifiedDuration,
                convexity,
                bpv,
                yvbp,
                zSpread * 10_000.0,
                new FixedRateBondResponse.QuoteBumpSummary(
                        bump.bump() * 10_000.0,
                        bump.basePv(),
                        bump.upPv(),
                        bump.downPv(),
                        bump.centralPvChange(),
                        bump.upDelta(),
                        bump.downDelta()),
                cashFlowRows,
                curvePoints,
                elapsedMs,
                mode.name(),
                curveSummary,
                parZSpread * 10_000.0,
                req.marketCleanPrice(),
                marketZSpread == null ? null : marketZSpread * 10_000.0,
                mode == DiscountMode.FLAT ? FLAT_DV01_METHOD : OIS_DV01_METHOD,
                ir01,
                bucketedIr01);
    }

    /**
     * Central ±1bp parallel bump of every OIS quote. The base curve is the
     * cached market curve; the two shifted curves are bootstrapped
     * request-locally through {@link OisCurveCache#resolveUncached} and are
     * never inserted into the market LRU, so a DV01 calculation cannot evict
     * live curves. Neither the base snapshot nor the base local curve is
     * mutated: the bond is relinked to each bumped curve and back in a
     * {@code finally} block.
     */
    private BumpResult quoteBumpOnOisCurve(
            FixedRateBond bond,
            RelinkableHandle<YieldTermStructure> curveHandle,
            YieldTermStructure baseCurve,
            OisBootstrapRequest curveRequest) {
        double bumpSize = DV01_BUMP_BPS * 1.0e-4;
        double basePv = bond.settlementValue();

        YieldTermStructure upCurve =
                oisCurveCache.resolveUncached(shiftQuotes(curveRequest, bumpSize)).curve();
        YieldTermStructure downCurve =
                oisCurveCache.resolveUncached(shiftQuotes(curveRequest, -bumpSize)).curve();

        double upPv;
        double downPv;
        try {
            curveHandle.linkTo(upCurve, false);
            upPv = bond.settlementValue();
            curveHandle.linkTo(downCurve, false);
            downPv = bond.settlementValue();
        } finally {
            curveHandle.linkTo(baseCurve, true);
        }
        if (!Double.isFinite(upPv) || !Double.isFinite(downPv)) {
            throw new IllegalArgumentException("DV01 bump-and-revalue produced a non-finite settlement value");
        }
        return new BumpResult(bumpSize, basePv, upPv, downPv);
    }

    private static OisBootstrapRequest shiftQuotes(OisBootstrapRequest request, double delta) {
        List<OisBootstrapRequest.Quote> quotes = new ArrayList<>(request.quotes().size());
        for (OisBootstrapRequest.Quote quote : request.quotes()) {
            quotes.add(new OisBootstrapRequest.Quote(quote.tenor(), quote.rate() + delta));
        }
        return new OisBootstrapRequest(
                request.evaluationDate(),
                request.currency(),
                request.overnightIndex(),
                request.interpolation(),
                request.settlementDays(),
                List.copyOf(quotes));
    }

    private record BumpResult(double bump, double basePv, double upPv, double downPv) {
        double centralPvChange() {
            return (upPv - downPv) / 2.0;
        }

        double upDelta() {
            return upPv - basePv;
        }

        double downDelta() {
            return downPv - basePv;
        }
    }

    private static String formatBump(double bumpBps) {
        if (Math.abs(bumpBps - Math.rint(bumpBps)) < 1.0e-12) {
            return String.format(Locale.US, "%.0f", bumpBps);
        }
        return String.format(Locale.US, "%.2f", bumpBps);
    }
}
