package jquant.service.api.cbond;

import jquant.AmericanExercise;
import jquant.Compounding;
import jquant.EuropeanExercise;
import jquant.Exercise;
import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.experimental.callablebonds.CallableFixedRateBond;
import jquant.experimental.callablebonds.TreeCallableFixedRateBondEngine;
import jquant.instruments.Bond;
import jquant.instruments.Callability;
import jquant.instruments.ConvertibleFixedCouponBond;
import jquant.instruments.FixedRateBond;
import jquant.models.shortrate.onefactormodels.HullWhite;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.pricingengines.bond.BinomialConvertibleEngine;
import jquant.processes.BlackScholesMertonProcess;
import jquant.quotes.SimpleQuote;
import jquant.service.api.cbond.dto.CallabilitySpec;
import jquant.service.api.cbond.dto.CallableAnalyzeRequest;
import jquant.service.api.cbond.dto.CallableAnalyzeResponse;
import jquant.service.api.cbond.dto.ConvertibleAnalyzeRequest;
import jquant.service.api.cbond.dto.ConvertibleAnalyzeResponse;
import jquant.service.api.cbond.dto.HybridBondPreset;
import jquant.service.api.cbond.dto.HybridBondPresets;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.equityfx.BlackConstantVol;
import jquant.termstructures.volatility.equityfx.BlackVolTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.ForwardSpreadedTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class ConvertibleBondPricingService {

    static final String PARITY_CONVENTION =
            "conversionRatio × spot, per 100 face (ConvertibleFixedCouponBond notional is fixed at 100)";

    private static final int DEFAULT_CONVERTIBLE_SETTLEMENT_DAYS = 3;
    private static final int DEFAULT_CONVERTIBLE_STEPS = 121;
    private static final int DEFAULT_CONVERTIBLE_POINTS = 25;
    private static final int DEFAULT_CALLABLE_SETTLEMENT_DAYS = 3;
    private static final int DEFAULT_CALLABLE_STEPS = 120;
    private static final int DEFAULT_CALLABLE_POINTS = 17;
    private static final double DEFAULT_HW_A = 0.1;
    private static final double DEFAULT_HW_SIGMA = 0.01;
    private static final double DEFAULT_DURATION_BUMP = 0.001;
    private static final double DEFAULT_REDEMPTION = 100.0;
    private static final int MAX_STEPS = 401;
    private static final int MAX_POINTS = 41;
    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final LocalDate CACHED_EVALUATION_DATE = LocalDate.of(2004, 6, 3);
    private static final LocalDate OAS_EVALUATION_DATE = LocalDate.of(2020, 1, 10);

    private final QuantExecutionGuard executionGuard;

    public ConvertibleBondPricingService(QuantExecutionGuard executionGuard) {
        this.executionGuard = executionGuard;
    }

    public HybridBondPresets presets() {
        return new HybridBondPresets(convertiblePresets(), callablePresets());
    }

    public ConvertibleAnalyzeResponse analyzeConvertible(ConvertibleAnalyzeRequest request) {
        validateConvertible(request);
        return executionGuard.execute(() -> computeConvertible(request));
    }

    public CallableAnalyzeResponse analyzeCallable(CallableAnalyzeRequest request) {
        validateCallable(request);
        return executionGuard.execute(() -> computeCallable(request));
    }

    private List<HybridBondPreset<ConvertibleAnalyzeRequest>> convertiblePresets() {
        Calendar calendar = new Target();
        Date today = QuantTypeMapper.toQuantDate(DEMO_EVALUATION_DATE);
        Date issueDate = calendar.advance(today, 2, TimeUnit.DAYS);
        Date maturityDate = calendar.advance(issueDate, 10, TimeUnit.YEARS);
        issueDate = calendar.advance(maturityDate, -10, TimeUnit.YEARS);
        LocalDate issue = QuantTypeMapper.toLocalDate(issueDate);
        LocalDate maturity = QuantTypeMapper.toLocalDate(maturityDate);

        ConvertibleAnalyzeRequest official = new ConvertibleAnalyzeRequest(
                DEMO_EVALUATION_DATE,
                issue,
                maturity,
                50.0,
                2.0,
                0.05,
                0.05,
                0.02,
                0.15,
                0.005,
                3,
                100.0,
                "ANNUAL",
                "ACT_360",
                "TARGET",
                "AMERICAN",
                "COX_ROSS_RUBINSTEIN",
                DEFAULT_CONVERTIBLE_STEPS,
                DEFAULT_CONVERTIBLE_POINTS,
                10.0,
                120.0);

        ConvertibleAnalyzeRequest european = new ConvertibleAnalyzeRequest(
                DEMO_EVALUATION_DATE,
                issue,
                maturity,
                50.0,
                2.0,
                0.05,
                0.05,
                0.02,
                0.15,
                0.005,
                3,
                100.0,
                "ANNUAL",
                "ACT_360",
                "TARGET",
                "EUROPEAN",
                "COX_ROSS_RUBINSTEIN",
                DEFAULT_CONVERTIBLE_STEPS,
                DEFAULT_CONVERTIBLE_POINTS,
                10.0,
                120.0);

        return List.of(
                new HybridBondPreset<>(
                        "official-10y-american",
                        "Official 10Y American 5%",
                        "ConvertibleBondTest CommonVars: TARGET, Actual/360, 10Y 5% annual coupon, "
                                + "spot 50, conversion ratio 2 (= 100/50), r=5%, q=2%, vol=15%, credit spread 50bp, "
                                + "American conversion, Cox-Ross-Rubinstein binomial engine. No issuer calls.",
                        official),
                new HybridBondPreset<>(
                        "official-10y-european",
                        "Official 10Y European 5%",
                        "Same official CommonVars terms with European conversion only at maturity.",
                        european)
        );
    }

    private List<HybridBondPreset<CallableAnalyzeRequest>> callablePresets() {
        Calendar calendar = new Target();

        Date cachedToday = QuantTypeMapper.toQuantDate(CACHED_EVALUATION_DATE);
        Date cachedIssue = calendar.adjust(cachedToday.substract(100));
        Date cachedMaturity = calendar.advance(cachedIssue, 10, TimeUnit.YEARS);
        List<CallabilitySpec> cachedCalls = new ArrayList<>();
        for (int i = 2; i < 10; i += 2) {
            Date callDate = calendar.advance(cachedIssue, i, TimeUnit.YEARS);
            cachedCalls.add(new CallabilitySpec(
                    QuantTypeMapper.toLocalDate(callDate), "CALL", 110.0, "CLEAN"));
        }

        CallableAnalyzeRequest cached = new CallableAnalyzeRequest(
                CACHED_EVALUATION_DATE,
                QuantTypeMapper.toLocalDate(cachedIssue),
                QuantTypeMapper.toLocalDate(cachedMaturity),
                0.05,
                0.032,
                DEFAULT_HW_A,
                DEFAULT_HW_SIGMA,
                3,
                100.0,
                100.0,
                "SEMIANNUAL",
                "THIRTY_360_BOND",
                "ACT_365F",
                "TARGET",
                "MODIFIED_FOLLOWING",
                "COMPOUNDED",
                "SEMIANNUAL",
                110.60975477,
                DEFAULT_DURATION_BUMP,
                DEFAULT_CALLABLE_STEPS,
                DEFAULT_CALLABLE_POINTS,
                0.005,
                0.08,
                cachedCalls);

        Date oasToday = QuantTypeMapper.toQuantDate(OAS_EVALUATION_DATE);
        Date oasIssue = calendar.adjust(oasToday.substract(100));
        Date oasMaturity = calendar.advance(oasIssue, 10, TimeUnit.YEARS);
        Schedule oasSchedule = new MakeSchedule()
                .from(oasIssue)
                .to(oasMaturity)
                .withCalendar(calendar)
                .withFrequency(Frequency.SEMIANNUAL)
                .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .withRule(DateGenerationRule.BACKWARD)
                .toSchedule();
        Date firstCallDate = oasSchedule.at(oasSchedule.size() - 5);
        Date lastCallDate = oasSchedule.at(oasSchedule.size() - 2);
        Schedule callDates = oasSchedule.after(firstCallDate).until(lastCallDate);
        List<CallabilitySpec> parCalls = new ArrayList<>();
        for (Date callDate : callDates.dates()) {
            parCalls.add(new CallabilitySpec(
                    QuantTypeMapper.toLocalDate(callDate), "CALL", 100.0, "CLEAN"));
        }

        CallableAnalyzeRequest parCall = new CallableAnalyzeRequest(
                OAS_EVALUATION_DATE,
                QuantTypeMapper.toLocalDate(oasIssue),
                QuantTypeMapper.toLocalDate(oasMaturity),
                0.055,
                0.03,
                DEFAULT_HW_A,
                DEFAULT_HW_SIGMA,
                2,
                100.0,
                100.0,
                "SEMIANNUAL",
                "ACT_365F",
                "ACT_365F",
                "TARGET",
                "MODIFIED_FOLLOWING",
                "COMPOUNDED",
                "SEMIANNUAL",
                96.0,
                DEFAULT_DURATION_BUMP,
                DEFAULT_CALLABLE_STEPS,
                DEFAULT_CALLABLE_POINTS,
                0.005,
                0.08,
                parCalls);

        return List.of(
                new HybridBondPreset<>(
                        "official-cached-call-110",
                        "Official 10Y 5% call 110",
                        "CallableBondTest.testCached: 3 June 2004, TARGET, 10Y 5% semiannual 30/360 Bond Basis, "
                                + "flat 3.2% curve, Hull-White a=0.1 σ=1%, calls at clean 110 on even years. "
                                + "Market clean price is the official cached model value 110.60975477, so OAS is near 0.",
                        cached),
                new HybridBondPreset<>(
                        "official-par-call-oas",
                        "Official 10Y 5.5% par-call",
                        "CallableBondTest OAS setup: 10 January 2020, 10Y 5.5% semiannual Actual/365F, "
                                + "flat 3% curve, par calls near the back of the schedule, market clean price 96. "
                                + "The yield-profile chart shows the call cap and negative convexity.",
                        parCall)
        );
    }

    private void validateConvertible(ConvertibleAnalyzeRequest req) {
        requireFinite("spot", req.spot());
        requireFinite("conversionRatio", req.conversionRatio());
        requireFinite("couponRate", req.couponRate());
        requireFinite("riskFreeRate", req.riskFreeRate());
        requireFinite("dividendYield", req.dividendYield());
        requireFinite("volatility", req.volatility());
        requireFinite("creditSpread", req.creditSpread());
        if (!req.maturityDate().isAfter(req.issueDate())) {
            throw new IllegalArgumentException("maturityDate must be strictly after issueDate");
        }
        if (!req.maturityDate().isAfter(req.evaluationDate())) {
            throw new IllegalArgumentException("maturityDate must be strictly after evaluationDate");
        }
        int steps = valueOr(req.timeSteps(), DEFAULT_CONVERTIBLE_STEPS);
        int points = valueOr(req.spotPoints(), DEFAULT_CONVERTIBLE_POINTS);
        requireRange("timeSteps", steps, 20, MAX_STEPS);
        requireRange("spotPoints", points, 5, MAX_POINTS);
        if (req.spotMin() != null && req.spotMax() != null && req.spotMin() >= req.spotMax()) {
            throw new IllegalArgumentException("spotMin must be strictly less than spotMax");
        }
    }

    private void validateCallable(CallableAnalyzeRequest req) {
        requireFinite("couponRate", req.couponRate());
        requireFinite("discountRate", req.discountRate());
        if (req.hullWhiteMeanReversion() != null) {
            requireFinite("hullWhiteMeanReversion", req.hullWhiteMeanReversion());
        }
        if (req.hullWhiteVolatility() != null) {
            requireFinite("hullWhiteVolatility", req.hullWhiteVolatility());
        }
        if (!req.maturityDate().isAfter(req.issueDate())) {
            throw new IllegalArgumentException("maturityDate must be strictly after issueDate");
        }
        if (!req.maturityDate().isAfter(req.evaluationDate())) {
            throw new IllegalArgumentException("maturityDate must be strictly after evaluationDate");
        }
        int steps = valueOr(req.timeSteps(), DEFAULT_CALLABLE_STEPS);
        int points = valueOr(req.yieldPoints(), DEFAULT_CALLABLE_POINTS);
        requireRange("timeSteps", steps, 20, MAX_STEPS);
        requireRange("yieldPoints", points, 3, MAX_POINTS);
        if (req.yieldMin() != null && req.yieldMax() != null && req.yieldMin() >= req.yieldMax()) {
            throw new IllegalArgumentException("yieldMin must be strictly less than yieldMax");
        }
        if (req.durationBump() != null && req.durationBump() <= 0.0) {
            throw new IllegalArgumentException("durationBump must be positive");
        }
    }

    private ConvertibleAnalyzeResponse computeConvertible(ConvertibleAnalyzeRequest req) {
        long startNanos = System.nanoTime();

        Date evalDate = QuantTypeMapper.toQuantDate(req.evaluationDate());
        Date issueDate = QuantTypeMapper.toQuantDate(req.issueDate());
        Date maturityDate = QuantTypeMapper.toQuantDate(req.maturityDate());
        Settings.instance.evaluationDate().equal(evalDate);

        Calendar calendar = QuantTypeMapper.toCalendar(blankTo(req.calendar(), "TARGET"));
        DayCounter dayCounter = QuantTypeMapper.toDayCounter(blankTo(req.dayCounter(), "ACT_360"));
        Frequency frequency = QuantTypeMapper.toFrequency(blankTo(req.frequency(), "ANNUAL"));
        int settlementDays = valueOr(req.settlementDays(), DEFAULT_CONVERTIBLE_SETTLEMENT_DAYS);
        double redemption = valueOr(req.redemption(), DEFAULT_REDEMPTION);
        int timeSteps = valueOr(req.timeSteps(), DEFAULT_CONVERTIBLE_STEPS);
        int spotPoints = valueOr(req.spotPoints(), DEFAULT_CONVERTIBLE_POINTS);
        String style = blankTo(req.exerciseStyle(), "AMERICAN").toUpperCase();
        BinomialConvertibleEngine.TreeType treeType = resolveTreeType(req.treeType());

        Schedule schedule = new MakeSchedule()
                .from(issueDate)
                .to(maturityDate)
                .withFrequency(frequency)
                .withCalendar(calendar)
                .backwards()
                .toSchedule();

        Exercise exercise = switch (style) {
            case "AMERICAN" -> new AmericanExercise(issueDate, maturityDate);
            case "EUROPEAN" -> new EuropeanExercise(maturityDate);
            default -> throw new IllegalArgumentException(
                    "Unsupported exerciseStyle: " + req.exerciseStyle() + " (use AMERICAN or EUROPEAN)");
        };

        SimpleQuote spotQuote = new SimpleQuote(req.spot());
        Handle<Quote> underlying = new Handle<>(spotQuote, true);
        Handle<YieldTermStructure> dividendYield = new Handle<>(
                new FlatForward(evalDate, req.dividendYield(), dayCounter), true);
        Handle<YieldTermStructure> riskFreeRate = new Handle<>(
                new FlatForward(evalDate, req.riskFreeRate(), dayCounter), true);
        Handle<BlackVolTermStructure> volatility = new Handle<>(
                new BlackConstantVol(evalDate, new NullCalendar(), req.volatility(), dayCounter), true);
        BlackScholesMertonProcess process = new BlackScholesMertonProcess(
                underlying, dividendYield, riskFreeRate, volatility);

        SimpleQuote creditQuote = new SimpleQuote(req.creditSpread());
        Handle<Quote> creditSpread = new Handle<>(creditQuote, true);
        BinomialConvertibleEngine engine = new BinomialConvertibleEngine(
                process, timeSteps, creditSpread, treeType);

        ConvertibleFixedCouponBond convertible = new ConvertibleFixedCouponBond(
                exercise,
                req.conversionRatio(),
                List.of(),
                issueDate,
                settlementDays,
                new double[]{req.couponRate()},
                dayCounter,
                schedule,
                redemption);
        convertible.setPricingEngine(engine);

        Handle<YieldTermStructure> riskyDiscount = new Handle<>(
                new ForwardSpreadedTermStructure(riskFreeRate, creditSpread), true);
        FixedRateBond vanilla = new FixedRateBond(
                settlementDays,
                100.0,
                schedule,
                new double[]{req.couponRate()},
                dayCounter,
                BusinessDayConvention.FOLLOWING,
                redemption,
                issueDate);
        vanilla.setPricingEngine(new DiscountingBondEngine(riskyDiscount));

        double bondFloor = vanilla.settlementValue();
        double bondFloorClean = vanilla.cleanPrice();
        if (!Double.isFinite(bondFloor) || !Double.isFinite(bondFloorClean)) {
            throw new IllegalArgumentException("Bond floor is not finite; check rates and dates");
        }

        double convertibleNpv = convertible.NPV();
        double convertibleClean = convertible.cleanPrice();
        if (!Double.isFinite(convertibleNpv) || !Double.isFinite(convertibleClean)) {
            throw new IllegalArgumentException("Convertible NPV is not finite; check inputs");
        }

        double parity = req.conversionRatio() * req.spot();
        Date settlementDate = convertible.settlementDate();

        double minSpot = req.spotMin() != null ? req.spotMin() : req.spot() * 0.20;
        double maxSpot = req.spotMax() != null ? req.spotMax() : req.spot() * 2.40;
        if (minSpot <= 0.0 || maxSpot <= minSpot) {
            throw new IllegalArgumentException("spot grid bounds must satisfy 0 < spotMin < spotMax");
        }

        List<Double> spots = linspace(minSpot, maxSpot, spotPoints);
        snapClosest(spots, req.spot());

        List<ConvertibleAnalyzeResponse.SpotPoint> profile = new ArrayList<>(spots.size());
        for (double gridSpot : spots) {
            spotQuote.setValue(gridSpot);
            double price = convertible.NPV();
            if (!Double.isFinite(price)) {
                throw new IllegalArgumentException("Non-finite convertible price at spot " + gridSpot);
            }
            profile.add(new ConvertibleAnalyzeResponse.SpotPoint(
                    gridSpot,
                    price,
                    bondFloor,
                    req.conversionRatio() * gridSpot));
        }

        // Restore the requested spot after the grid walk so later inspectors stay consistent.
        spotQuote.setValue(req.spot());

        double elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0;
        return new ConvertibleAnalyzeResponse(
                req.evaluationDate(),
                QuantTypeMapper.toLocalDate(settlementDate),
                QuantTypeMapper.toLocalDate(convertible.maturityDate()),
                req.spot(),
                req.conversionRatio(),
                parity,
                PARITY_CONVENTION,
                convertibleNpv,
                convertibleClean,
                bondFloor,
                bondFloorClean,
                convertibleNpv - parity,
                convertibleNpv - bondFloor,
                "BinomialConvertibleEngine (Tsiveriotis-Fernandes)",
                treeType.name(),
                style,
                timeSteps,
                profile,
                elapsedMs);
    }

    private CallableAnalyzeResponse computeCallable(CallableAnalyzeRequest req) {
        long startNanos = System.nanoTime();

        Date evalDate = QuantTypeMapper.toQuantDate(req.evaluationDate());
        Date issueDate = QuantTypeMapper.toQuantDate(req.issueDate());
        Date maturityDate = QuantTypeMapper.toQuantDate(req.maturityDate());
        Settings.instance.evaluationDate().equal(evalDate);

        Calendar calendar = QuantTypeMapper.toCalendar(blankTo(req.calendar(), "TARGET"));
        DayCounter dayCounter = QuantTypeMapper.toDayCounter(blankTo(req.dayCounter(), "THIRTY_360_BOND"));
        DayCounter curveDayCounter = QuantTypeMapper.toDayCounter(blankTo(req.curveDayCounter(), "ACT_365F"));
        Frequency frequency = QuantTypeMapper.toFrequency(blankTo(req.frequency(), "SEMIANNUAL"));
        Compounding compounding = QuantTypeMapper.toCompounding(blankTo(req.compounding(), "COMPOUNDED"));
        Frequency oasFrequency = QuantTypeMapper.toFrequency(
                blankTo(req.oasFrequency(), blankTo(req.frequency(), "SEMIANNUAL")));
        BusinessDayConvention bdc = QuantTypeMapper.toBusinessDayConvention(
                blankTo(req.businessDayConvention(), "MODIFIED_FOLLOWING"));
        int settlementDays = valueOr(req.settlementDays(), DEFAULT_CALLABLE_SETTLEMENT_DAYS);
        double faceAmount = valueOr(req.faceAmount(), 100.0);
        double redemption = valueOr(req.redemption(), DEFAULT_REDEMPTION);
        int timeSteps = valueOr(req.timeSteps(), DEFAULT_CALLABLE_STEPS);
        int yieldPoints = valueOr(req.yieldPoints(), DEFAULT_CALLABLE_POINTS);
        double a = valueOr(req.hullWhiteMeanReversion(), DEFAULT_HW_A);
        double sigma = valueOr(req.hullWhiteVolatility(), DEFAULT_HW_SIGMA);
        double bump = valueOr(req.durationBump(), DEFAULT_DURATION_BUMP);
        if (sigma <= 0.0) {
            throw new IllegalArgumentException("hullWhiteVolatility must be positive");
        }

        Schedule schedule = new MakeSchedule()
                .from(issueDate)
                .to(maturityDate)
                .withCalendar(calendar)
                .withFrequency(frequency)
                .withConvention(bdc)
                .withRule(DateGenerationRule.BACKWARD)
                .toSchedule();

        List<Callability> putCallSchedule = toCallability(req.callSchedule());
        Double callPriceLevel = minCallPrice(putCallSchedule);

        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(settlementDays, calendar, req.discountRate(), curveDayCounter), true);
        HullWhite model = new HullWhite(curve, a, sigma);

        CallableFixedRateBond callable = new CallableFixedRateBond(
                settlementDays,
                faceAmount,
                schedule,
                new double[]{req.couponRate()},
                dayCounter,
                bdc,
                redemption,
                issueDate,
                putCallSchedule);
        callable.setPricingEngine(new TreeCallableFixedRateBondEngine(model, timeSteps, curve));

        FixedRateBond bullet = new FixedRateBond(
                settlementDays,
                faceAmount,
                schedule,
                new double[]{req.couponRate()},
                dayCounter,
                bdc,
                redemption,
                issueDate);
        bullet.setPricingEngine(new DiscountingBondEngine(curve));

        double modelClean = callable.cleanPrice();
        double modelDirty = callable.dirtyPrice();
        Date settlementDate = callable.settlementDate();
        double accrued = callable.accruedAmount(settlementDate);
        double optionFreeClean = bullet.cleanPrice();
        if (!Double.isFinite(modelClean) || !Double.isFinite(optionFreeClean)) {
            throw new IllegalArgumentException("Callable or option-free price is not finite; check inputs");
        }

        double marketClean = req.marketCleanPrice() != null ? req.marketCleanPrice() : modelClean;
        requireFinite("marketCleanPrice", marketClean);

        double oas = callable.OAS(marketClean, curve, curveDayCounter, compounding, oasFrequency, settlementDate);
        double effectiveDuration = callable.effectiveDuration(
                oas, curve, curveDayCounter, compounding, oasFrequency, bump);
        double effectiveConvexity = callable.effectiveConvexity(
                oas, curve, curveDayCounter, compounding, oasFrequency, bump);
        if (!Double.isFinite(oas) || !Double.isFinite(effectiveDuration) || !Double.isFinite(effectiveConvexity)) {
            throw new IllegalArgumentException("OAS or effective risk measures are not finite");
        }

        double minYield = req.yieldMin() != null
                ? req.yieldMin()
                : Math.max(0.001, req.discountRate() - 0.035);
        double maxYield = req.yieldMax() != null
                ? req.yieldMax()
                : Math.max(req.discountRate() + 0.035, minYield + 0.01);
        if (maxYield <= minYield) {
            throw new IllegalArgumentException("yield grid bounds must satisfy yieldMin < yieldMax");
        }

        List<Double> yields = linspace(minYield, maxYield, yieldPoints);
        snapClosest(yields, req.discountRate());

        List<CallableAnalyzeResponse.YieldPoint> profile = new ArrayList<>(yields.size());
        for (double yield : yields) {
            Handle<YieldTermStructure> bumped = new Handle<>(
                    new FlatForward(settlementDays, calendar, yield, curveDayCounter), true);
            HullWhite bumpedModel = new HullWhite(bumped, a, sigma);
            callable.setPricingEngine(new TreeCallableFixedRateBondEngine(bumpedModel, timeSteps, bumped));
            bullet.setPricingEngine(new DiscountingBondEngine(bumped));
            double callablePx = callable.cleanPrice();
            double bulletPx = bullet.cleanPrice();
            if (!Double.isFinite(callablePx) || !Double.isFinite(bulletPx)) {
                throw new IllegalArgumentException("Non-finite price on the yield grid at yield " + yield);
            }
            profile.add(new CallableAnalyzeResponse.YieldPoint(yield, callablePx, bulletPx));
        }

        double elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0;
        return new CallableAnalyzeResponse(
                req.evaluationDate(),
                QuantTypeMapper.toLocalDate(settlementDate),
                QuantTypeMapper.toLocalDate(callable.maturityDate()),
                modelClean,
                modelDirty,
                accrued,
                optionFreeClean,
                optionFreeClean - modelClean,
                marketClean,
                oas,
                oas * 10_000.0,
                effectiveDuration,
                effectiveConvexity,
                bump,
                a,
                sigma,
                req.discountRate(),
                callPriceLevel,
                "TreeCallableFixedRateBondEngine",
                "HullWhite",
                compounding.name().toUpperCase(),
                oasFrequency.name(),
                timeSteps,
                profile,
                elapsedMs);
    }

    private static List<Callability> toCallability(List<CallabilitySpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return List.of();
        }
        List<Callability> schedule = new ArrayList<>(specs.size());
        List<CallabilitySpec> ordered = new ArrayList<>(specs);
        ordered.sort(Comparator.comparing(CallabilitySpec::date));
        for (CallabilitySpec spec : ordered) {
            requireFinite("callSchedule.price", spec.price());
            Callability.Type type = switch (spec.type().trim().toUpperCase()) {
                case "CALL" -> Callability.Type.Call;
                case "PUT" -> Callability.Type.Put;
                default -> throw new IllegalArgumentException(
                        "Unsupported callability type: " + spec.type() + " (use CALL or PUT)");
            };
            Bond.Price.Type priceType = switch (blankTo(spec.priceType(), "CLEAN").toUpperCase()) {
                case "CLEAN" -> Bond.Price.Type.CLEAN;
                case "DIRTY" -> Bond.Price.Type.DIRTY;
                default -> throw new IllegalArgumentException(
                        "Unsupported priceType: " + spec.priceType() + " (use CLEAN or DIRTY)");
            };
            schedule.add(new Callability(
                    new Bond.Price(spec.price(), priceType),
                    type,
                    QuantTypeMapper.toQuantDate(spec.date())));
        }
        return schedule;
    }

    private static Double minCallPrice(List<Callability> schedule) {
        return schedule.stream()
                .filter(c -> c.type() == Callability.Type.Call)
                .map(c -> c.price().amount())
                .min(Double::compare)
                .orElse(null);
    }

    private static BinomialConvertibleEngine.TreeType resolveTreeType(String code) {
        if (code == null || code.isBlank()) {
            return BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN;
        }
        String normalized = code.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        return switch (normalized) {
            case "COX_ROSS_RUBINSTEIN", "CRR" -> BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN;
            case "JARROW_RUDD", "JR" -> BinomialConvertibleEngine.TreeType.JARROW_RUDD;
            case "ADDITIVE_EQP", "EQP" -> BinomialConvertibleEngine.TreeType.ADDITIVE_EQP;
            case "TRIGEORGIS" -> BinomialConvertibleEngine.TreeType.TRIGEORGIS;
            case "TIAN" -> BinomialConvertibleEngine.TreeType.TIAN;
            case "LEISEN_REIMER", "LR" -> BinomialConvertibleEngine.TreeType.LEISEN_REIMER;
            case "JOSHI" -> BinomialConvertibleEngine.TreeType.JOSHI;
            default -> throw new IllegalArgumentException(
                    "Unsupported treeType: " + code
                            + " (use COX_ROSS_RUBINSTEIN, JARROW_RUDD, TRIGEORGIS, TIAN, ADDITIVE_EQP, "
                            + "LEISEN_REIMER or JOSHI)");
        };
    }

    private static List<Double> linspace(double min, double max, int points) {
        List<Double> values = new ArrayList<>(points);
        if (points == 1) {
            values.add(min);
            return values;
        }
        for (int i = 0; i < points; i++) {
            values.add(min + (max - min) * i / (points - 1.0));
        }
        return values;
    }

    private static void snapClosest(List<Double> values, double target) {
        int best = 0;
        double bestAbs = Double.POSITIVE_INFINITY;
        for (int i = 0; i < values.size(); i++) {
            double abs = Math.abs(values.get(i) - target);
            if (abs < bestAbs) {
                bestAbs = abs;
                best = i;
            }
        }
        values.set(best, target);
    }

    private static void requireFinite(String name, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
    }

    private static void requireRange(String name, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
    }

    private static int valueOr(Integer value, int fallback) {
        return value != null ? value : fallback;
    }

    private static double valueOr(Double value, double fallback) {
        return value != null ? value : fallback;
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
