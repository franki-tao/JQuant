package jquant.service.api.swap;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Settings;
import jquant.cashflows.Coupon;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.FloatingRateCoupon;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.indexes.Currencies;
import jquant.indexes.IborIndex;
import jquant.indexes.OvernightIndex;
import jquant.instruments.MakeOIS;
import jquant.instruments.MakeVanillaSwap;
import jquant.instruments.OvernightIndexedSwap;
import jquant.instruments.Swap;
import jquant.instruments.VanillaSwap;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.CurvePricingService;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisCurvePreset;
import jquant.service.api.swap.dto.SwapAnalyzeRequest;
import jquant.service.api.swap.dto.SwapAnalyzeResponse;
import jquant.service.api.swap.dto.SwapPreset;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class SwapPricingService {

    private static final double DEFAULT_NOTIONAL = 10_000_000.0;
    private static final double DEFAULT_DV01_BUMP_BPS = 1.0;
    private static final String DEMO_DISCLAIMER = "Quotes are realistic demo levels, not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final CurvePricingService curvePricingService;

    public SwapPricingService(QuantExecutionGuard executionGuard, CurvePricingService curvePricingService) {
        this.executionGuard = executionGuard;
        this.curvePricingService = curvePricingService;
    }

    public List<SwapPreset> presets() {
        OisCurvePreset usd = curvePreset("usd-sofr");
        OisCurvePreset eur = curvePreset("eur-estr");
        OisCurvePreset gbp = curvePreset("gbp-sonia");
        return List.of(
                oisPreset(
                        "usd-sofr-ois-5y",
                        "USD SOFR 5Y OIS",
                        "5-year USD SOFR overnight-indexed swap, discounted and forecast on the same SOFR OIS curve. "
                                + "Priced at par. " + DEMO_DISCLAIMER,
                        usd, "5Y", DEFAULT_NOTIONAL, null, true, "PAY_FIXED"),
                oisPreset(
                        "usd-sofr-ois-5y-offmarket",
                        "USD SOFR 5Y OIS (3% coupon)",
                        "5-year USD SOFR OIS with a 3.00% fixed rate, off market versus the demo par rate, "
                                + "so NPV and DV01 are visible. Discounted and forecast on the same SOFR curve. "
                                + DEMO_DISCLAIMER,
                        usd, "5Y", DEFAULT_NOTIONAL, 0.03, false, "PAY_FIXED"),
                oisPreset(
                        "eur-estr-ois-10y",
                        "EUR ESTR 10Y OIS",
                        "10-year EUR ESTR overnight-indexed swap, discounted and forecast on the same ESTR OIS curve. "
                                + "Priced at par. " + DEMO_DISCLAIMER,
                        eur, "10Y", DEFAULT_NOTIONAL, null, true, "PAY_FIXED"),
                oisPreset(
                        "gbp-sonia-ois-5y",
                        "GBP SONIA 5Y OIS",
                        "5-year GBP SONIA overnight-indexed swap, discounted and forecast on the same SONIA OIS curve. "
                                + "Priced at par. " + DEMO_DISCLAIMER,
                        gbp, "5Y", DEFAULT_NOTIONAL, null, true, "PAY_FIXED"),
                irsPreset(
                        "usd-sofr-irs-5y",
                        "USD 5Y IRS (single-curve SOFR)",
                        "5-year fixed-vs-3M vanilla IRS. Honest single-curve mode: the 3M Ibor-style floating leg "
                                + "is forecast on the same bootstrapped SOFR OIS curve used for discounting. "
                                + "This is not a dual-curve LIBOR/OIS setup. Priced at par. " + DEMO_DISCLAIMER,
                        usd, "5Y", "3M", DEFAULT_NOTIONAL),
                irsPreset(
                        "eur-estr-irs-10y",
                        "EUR 10Y IRS (single-curve ESTR)",
                        "10-year fixed-vs-6M vanilla IRS. Honest single-curve mode: the 6M Ibor-style floating leg "
                                + "is forecast on the same bootstrapped ESTR OIS curve used for discounting. "
                                + "This is not a dual-curve Euribor/OIS setup. Priced at par. " + DEMO_DISCLAIMER,
                        eur, "10Y", "6M", DEFAULT_NOTIONAL),
                irsPreset(
                        "gbp-sonia-irs-5y",
                        "GBP 5Y IRS (single-curve SONIA)",
                        "5-year fixed-vs-6M vanilla IRS. Honest single-curve mode: the 6M Ibor-style floating leg "
                                + "is forecast on the same bootstrapped SONIA OIS curve used for discounting. "
                                + "This is not a dual-curve GBP LIBOR/OIS setup. Priced at par. " + DEMO_DISCLAIMER,
                        gbp, "5Y", "6M", DEFAULT_NOTIONAL)
        );
    }

    public SwapAnalyzeResponse analyze(SwapAnalyzeRequest request) {
        validateRequest(request);
        return executionGuard.execute(() -> compute(request));
    }

    private void validateRequest(SwapAnalyzeRequest request) {
        OisCurveFactory.validateRequest(new jquant.service.api.curve.dto.OisBootstrapRequest(
                request.evaluationDate(),
                request.currency(),
                request.overnightIndex(),
                request.interpolation(),
                request.settlementDays(),
                request.quotes()));
        resolveProductType(request.productType());
        resolveSide(request.side());
        boolean hasTenor = request.tenor() != null && !request.tenor().isBlank();
        boolean hasStart = request.startDate() != null;
        boolean hasEnd = request.endDate() != null;
        if (!hasTenor && !(hasStart && hasEnd)) {
            throw new IllegalArgumentException(
                    "tenor is required (e.g. 5Y) unless both startDate and endDate are supplied");
        }
        if (hasTenor) {
            QuantTypeMapper.toPeriod(request.tenor());
        }
        if (hasStart && hasEnd && !request.endDate().isAfter(request.startDate())) {
            throw new IllegalArgumentException("endDate must be strictly after startDate");
        }
        if (request.fixedFrequency() != null && !request.fixedFrequency().isBlank()) {
            QuantTypeMapper.toFrequency(request.fixedFrequency());
        }
        if (request.floatingFrequency() != null && !request.floatingFrequency().isBlank()) {
            QuantTypeMapper.toFrequency(request.floatingFrequency());
        }
        if (request.fixedDayCounter() != null && !request.fixedDayCounter().isBlank()) {
            QuantTypeMapper.toDayCounter(request.fixedDayCounter());
        }
        if (request.calendar() != null && !request.calendar().isBlank()) {
            QuantTypeMapper.toCalendar(request.calendar());
        }
        if (request.businessDayConvention() != null && !request.businessDayConvention().isBlank()) {
            QuantTypeMapper.toBusinessDayConvention(request.businessDayConvention());
        }
        if (request.iborTenor() != null && !request.iborTenor().isBlank()) {
            QuantTypeMapper.toPeriod(request.iborTenor());
        }
        boolean solvePar = resolveSolvePar(request);
        if (!solvePar && (request.fixedRate() == null || !Double.isFinite(request.fixedRate()))) {
            throw new IllegalArgumentException("fixedRate is required when solvePar is false");
        }
        if (request.fixedRate() != null && Double.isFinite(request.fixedRate())
                && (request.fixedRate() <= -0.05 || request.fixedRate() >= 0.30)) {
            throw new IllegalArgumentException("fixedRate is outside the supported range (-5% to 30%)");
        }
    }

    private SwapAnalyzeResponse compute(SwapAnalyzeRequest request) {
        long startNanos = System.nanoTime();

        Date evalDate = QuantTypeMapper.toQuantDate(request.evaluationDate());
        Settings.instance.evaluationDate().equal(evalDate);

        OisCurveFactory.BootstrappedOisCurve bootstrapped = OisCurveFactory.bootstrap(
                evalDate,
                request.currency(),
                request.overnightIndex(),
                request.interpolation(),
                request.settlementDays(),
                request.quotes());

        Handle<YieldTermStructure> curveHandle = new Handle<>(bootstrapped.curve(), true);
        PricedSwap priced = priceOnCurve(request, bootstrapped, curveHandle, evalDate);

        if (TimeUtils.greater(priced.maturityDate(), bootstrapped.curve().maxDate())) {
            throw new IllegalArgumentException(
                    "swap maturity " + QuantTypeMapper.toLocalDate(priced.maturityDate())
                            + " is past the curve end " + QuantTypeMapper.toLocalDate(bootstrapped.curve().maxDate())
                            + "; use a shorter tenor or extend the quote set");
        }

        double bumpBps = request.dv01BumpBps() != null ? request.dv01BumpBps() : DEFAULT_DV01_BUMP_BPS;
        if (!Double.isFinite(bumpBps) || bumpBps <= 0.0) {
            throw new IllegalArgumentException("dv01BumpBps must be a positive number");
        }
        double bump = bumpBps * 1.0e-4;
        // Hold the priced fixed rate constant. Re-solving par after the bump
        // would leave NPV at zero and make DV01 vanish.
        SwapAnalyzeRequest bumpedRequest = withFrozenFixedRate(request, priced.fixedRate());
        double dv01 = centralQuoteBumpDv01(bumpedRequest, bootstrapped, curveHandle, evalDate, bump);

        List<SwapAnalyzeResponse.CashFlowRow> cashFlows = collectCashflows(
                priced.fixedLeg(), priced.floatingLeg(), priced.type(),
                bootstrapped.curve(), evalDate, priced.floatingType());

        String curveAssumption = "OIS".equals(priced.productType())
                ? "OIS is discounted and forecast on the same bootstrapped "
                + bootstrapped.resolvedIndex().currency() + " " + bootstrapped.resolvedIndex().overnightIndex()
                + " curve."
                : "Single-curve vanilla IRS: discounting and the "
                + priced.floatingIndex() + " floating leg are both on the same bootstrapped "
                + bootstrapped.resolvedIndex().currency() + " " + bootstrapped.resolvedIndex().overnightIndex()
                + " OIS curve. This is not a dual-curve LIBOR/OIS setup.";

        return new SwapAnalyzeResponse(
                request.evaluationDate(),
                QuantTypeMapper.toLocalDate(bootstrapped.referenceDate()),
                QuantTypeMapper.toLocalDate(priced.startDate()),
                QuantTypeMapper.toLocalDate(priced.maturityDate()),
                priced.productType(),
                bootstrapped.resolvedIndex().currency(),
                bootstrapped.resolvedIndex().overnightIndex(),
                priced.floatingIndex(),
                curveAssumption,
                bootstrapped.interpolation().code(),
                priced.side(),
                request.notional(),
                priced.fixedRate(),
                priced.fairRate(),
                priced.npv(),
                priced.fixedLegNpv(),
                priced.floatingLegNpv(),
                Math.abs(priced.pv01()),
                dv01,
                bumpBps,
                "central ±" + formatBump(bumpBps) + "bp parallel OIS quote bump",
                priced.fixedFrequency(),
                priced.floatingFrequency(),
                priced.fixedDayCounter(),
                priced.calendarLabel(),
                priced.businessDayConvention(),
                bootstrapped.settlementDays(),
                cashFlows,
                (System.nanoTime() - startNanos) / 1_000_000.0);
    }

    private PricedSwap priceOnCurve(
            SwapAnalyzeRequest request,
            OisCurveFactory.BootstrappedOisCurve bootstrapped,
            Handle<YieldTermStructure> curveHandle,
            Date evalDate) {
        String productType = resolveProductType(request.productType());
        try {
            if ("OIS".equals(productType)) {
                return priceOis(request, bootstrapped, curveHandle);
            }
            return priceVanillaIrs(request, bootstrapped, curveHandle);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Swap pricing failed: " + ex.getMessage(), ex);
        }
    }

    private PricedSwap priceOis(
            SwapAnalyzeRequest request,
            OisCurveFactory.BootstrappedOisCurve bootstrapped,
            Handle<YieldTermStructure> curveHandle) {
        OvernightIndex index = OisCurveFactory.indexOnCurve(
                bootstrapped.resolvedIndex().overnightIndex(), curveHandle);
        Period tenor = resolveTenor(request);
        MakeOIS builder = new MakeOIS(tenor, index)
                .withNominal(request.notional())
                .withType(toSwapType(resolveSide(request.side())))
                .withDiscountingTermStructure(curveHandle)
                .withTelescopicValueDates(true);

        applyCommonDates(builder, request, bootstrapped.settlementDays());
        if (request.calendar() != null && !request.calendar().isBlank()) {
            builder.withCalendar(QuantTypeMapper.toCalendar(request.calendar()));
        }
        if (request.businessDayConvention() != null && !request.businessDayConvention().isBlank()) {
            builder.withConvention(QuantTypeMapper.toBusinessDayConvention(request.businessDayConvention()));
        }
        if (request.fixedFrequency() != null && !request.fixedFrequency().isBlank()) {
            builder.withFixedLegPaymentFrequency(QuantTypeMapper.toFrequency(request.fixedFrequency()));
        }
        if (request.floatingFrequency() != null && !request.floatingFrequency().isBlank()) {
            builder.withOvernightLegPaymentFrequency(QuantTypeMapper.toFrequency(request.floatingFrequency()));
        }
        if (request.fixedDayCounter() != null && !request.fixedDayCounter().isBlank()) {
            builder.withFixedLegDayCount(QuantTypeMapper.toDayCounter(request.fixedDayCounter()));
        }
        if (!resolveSolvePar(request)) {
            builder.withFixedRate(request.fixedRate());
        }

        OvernightIndexedSwap swap = builder.makeSwap();
        swap.setPricingEngine(new DiscountingSwapEngine(curveHandle));
        return new PricedSwap(
                "OIS",
                resolveSide(request.side()),
                swap.swapType(),
                swap.startDate(),
                swap.maturityDate(),
                swap.fixedRate(),
                swap.fairRate(),
                swap.NPV(),
                swap.fixedLegNPV(),
                swap.overnightLegNPV(),
                swap.fixedLegBPS(),
                index.name(),
                "OVERNIGHT",
                frequencyOf(swap.fixedLeg()),
                frequencyOf(swap.overnightLeg()),
                dayCounterOf(swap.fixedLeg()),
                calendarLabel(request, bootstrapped.resolvedIndex().overnightIndex()),
                conventionLabel(request),
                swap.fixedLeg(),
                swap.overnightLeg());
    }

    private PricedSwap priceVanillaIrs(
            SwapAnalyzeRequest request,
            OisCurveFactory.BootstrappedOisCurve bootstrapped,
            Handle<YieldTermStructure> curveHandle) {
        String currency = bootstrapped.resolvedIndex().currency();
        Period iborTenor = (request.iborTenor() != null && !request.iborTenor().isBlank())
                ? QuantTypeMapper.toPeriod(request.iborTenor())
                : defaultIborTenor(currency);
        IborIndex ibor = singleCurveIbor(currency, iborTenor, curveHandle);
        Period tenor = resolveTenor(request);
        MakeVanillaSwap builder = new MakeVanillaSwap(tenor, ibor)
                .withNominal(request.notional())
                .withType(toSwapType(resolveSide(request.side())))
                .withDiscountingTermStructure(curveHandle);

        if (request.startDate() != null) {
            builder.withEffectiveDate(QuantTypeMapper.toQuantDate(request.startDate()));
        } else {
            builder.withSettlementDays(bootstrapped.settlementDays());
        }
        if (request.endDate() != null) {
            builder.withTerminationDate(QuantTypeMapper.toQuantDate(request.endDate()));
        }
        if (request.calendar() != null && !request.calendar().isBlank()) {
            Calendar cal = QuantTypeMapper.toCalendar(request.calendar());
            builder.withFixedLegCalendar(cal).withFloatingLegCalendar(cal);
        }
        if (request.businessDayConvention() != null && !request.businessDayConvention().isBlank()) {
            BusinessDayConvention bdc = QuantTypeMapper.toBusinessDayConvention(request.businessDayConvention());
            builder.withFixedLegConvention(bdc).withFloatingLegConvention(bdc);
        }
        if (request.fixedFrequency() != null && !request.fixedFrequency().isBlank()) {
            builder.withFixedLegTenor(new Period(QuantTypeMapper.toFrequency(request.fixedFrequency())));
        }
        if (request.floatingFrequency() != null && !request.floatingFrequency().isBlank()) {
            builder.withFloatingLegTenor(new Period(QuantTypeMapper.toFrequency(request.floatingFrequency())));
        }
        if (request.fixedDayCounter() != null && !request.fixedDayCounter().isBlank()) {
            builder.withFixedLegDayCount(QuantTypeMapper.toDayCounter(request.fixedDayCounter()));
        }
        if (!resolveSolvePar(request)) {
            builder.withFixedRate(request.fixedRate());
        }

        VanillaSwap swap = builder.makeSwap();
        swap.setPricingEngine(new DiscountingSwapEngine(curveHandle));
        String floatingIndex = ibor.tenor() + " Ibor-style index, forecast on "
                + bootstrapped.resolvedIndex().overnightIndex() + " (single-curve)";
        return new PricedSwap(
                "VANILLA_IRS",
                resolveSide(request.side()),
                swap.swapType(),
                swap.startDate(),
                swap.maturityDate(),
                swap.fixedRate(),
                swap.fairRate(),
                swap.NPV(),
                swap.fixedLegNPV(),
                swap.floatingLegNPV(),
                swap.fixedLegBPS(),
                floatingIndex,
                "FLOATING",
                frequencyOf(swap.fixedLeg()),
                frequencyOf(swap.floatingLeg()),
                dayCounterOf(swap.fixedLeg()),
                calendarLabel(request, bootstrapped.resolvedIndex().overnightIndex()),
                conventionLabel(request),
                swap.fixedLeg(),
                swap.floatingLeg());
    }

    private void applyCommonDates(MakeOIS builder, SwapAnalyzeRequest request, int settlementDays) {
        if (request.startDate() != null) {
            builder.withEffectiveDate(QuantTypeMapper.toQuantDate(request.startDate()));
        } else {
            builder.withSettlementDays(settlementDays);
        }
        if (request.endDate() != null) {
            builder.withTerminationDate(QuantTypeMapper.toQuantDate(request.endDate()));
        }
    }

    private double centralQuoteBumpDv01(
            SwapAnalyzeRequest request,
            OisCurveFactory.BootstrappedOisCurve bootstrapped,
            Handle<YieldTermStructure> curveHandle,
            Date evalDate,
            double bump) {
        List<SimpleQuote> quotes = bootstrapped.marketQuotes();
        PiecewiseYieldCurve curve = bootstrapped.curve();
        try {
            shiftQuotes(quotes, bump);
            curve.nodes();
            double upNpv = priceOnCurve(request, bootstrapped, curveHandle, evalDate).npv();
            shiftQuotes(quotes, -2.0 * bump);
            curve.nodes();
            double downNpv = priceOnCurve(request, bootstrapped, curveHandle, evalDate).npv();
            if (!Double.isFinite(upNpv) || !Double.isFinite(downNpv)) {
                throw new IllegalArgumentException("DV01 bump-and-revalue produced a non-finite NPV");
            }
            return (upNpv - downNpv) / 2.0;
        } finally {
            for (int i = 0; i < quotes.size(); i++) {
                quotes.get(i).setValue(bootstrapped.parsedQuotes().get(i).rate());
            }
            try {
                curve.nodes();
            } catch (RuntimeException ignored) {
                // restore is best-effort; the request is finished with the base results
            }
        }
    }


    private static SwapAnalyzeRequest withFrozenFixedRate(SwapAnalyzeRequest request, double fixedRate) {
        return new SwapAnalyzeRequest(
                request.evaluationDate(),
                request.productType(),
                request.currency(),
                request.overnightIndex(),
                request.interpolation(),
                request.settlementDays(),
                request.quotes(),
                request.tenor(),
                request.startDate(),
                request.endDate(),
                request.notional(),
                fixedRate,
                false,
                request.side(),
                request.fixedFrequency(),
                request.floatingFrequency(),
                request.fixedDayCounter(),
                request.calendar(),
                request.businessDayConvention(),
                request.iborTenor(),
                request.dv01BumpBps());
    }

    private static void shiftQuotes(List<SimpleQuote> quotes, double delta) {
        for (SimpleQuote quote : quotes) {
            quote.setValue(quote.value() + delta);
        }
    }

    private List<SwapAnalyzeResponse.CashFlowRow> collectCashflows(
            List<CashFlow> fixedLeg,
            List<CashFlow> floatingLeg,
            Swap.Type type,
            PiecewiseYieldCurve curve,
            Date evalDate,
            String floatingType) {
        List<SwapAnalyzeResponse.CashFlowRow> rows = new ArrayList<>();
        int fixedSign = type == Swap.Type.Payer ? -1 : 1;
        appendLeg(rows, fixedLeg, "FIXED", fixedSign, curve, evalDate);
        appendLeg(rows, floatingLeg, floatingType, -fixedSign, curve, evalDate);
        rows.sort((a, b) -> {
            int byDate = a.paymentDate().compareTo(b.paymentDate());
            if (byDate != 0) {
                return byDate;
            }
            return a.type().compareTo(b.type());
        });
        List<SwapAnalyzeResponse.CashFlowRow> numbered = new ArrayList<>(rows.size());
        int idx = 1;
        for (SwapAnalyzeResponse.CashFlowRow row : rows) {
            numbered.add(new SwapAnalyzeResponse.CashFlowRow(
                    idx++, row.paymentDate(), row.accrualStart(), row.accrualEnd(),
                    row.type(), row.rate(), row.amount(), row.discountFactor(), row.presentValue()));
        }
        return numbered;
    }

    private void appendLeg(
            List<SwapAnalyzeResponse.CashFlowRow> rows,
            List<CashFlow> leg,
            String type,
            int sign,
            PiecewiseYieldCurve curve,
            Date evalDate) {
        Date maxDate = curve.maxDate();
        for (CashFlow cf : leg) {
            if (cf.hasOccurred(evalDate, Optional.empty())) {
                continue;
            }
            Date cfDate = cf.date();
            boolean extrapolate = TimeUtils.greater(cfDate, maxDate);
            double df = curve.discount(cfDate, extrapolate);
            double amount = sign * cf.amount();
            LocalDate accrualStart = null;
            LocalDate accrualEnd = null;
            Double rate = null;
            if (cf instanceof Coupon coupon) {
                accrualStart = QuantTypeMapper.toLocalDate(coupon.accrualStartDate());
                accrualEnd = QuantTypeMapper.toLocalDate(coupon.accrualEndDate());
                try {
                    if (Double.isFinite(coupon.rate())) {
                        rate = coupon.rate();
                    }
                } catch (RuntimeException ignored) {
                    // forecast/fixing may be unavailable for an odd coupon; leave rate blank
                }
            }
            rows.add(new SwapAnalyzeResponse.CashFlowRow(
                    0,
                    QuantTypeMapper.toLocalDate(cfDate),
                    accrualStart,
                    accrualEnd,
                    type,
                    rate,
                    amount,
                    df,
                    amount * df));
        }
    }

    private IborIndex singleCurveIbor(String currency, Period tenor, Handle<YieldTermStructure> curve) {
        return switch (currency) {
            case "USD" -> new IborIndex(
                    "USD-RFR", tenor, 2, Currencies.usd(),
                    new UnitedStates(UnitedStates.Market.Settlement),
                    BusinessDayConvention.MODIFIED_FOLLOWING, false,
                    new Actual360(), curve);
            case "EUR" -> new IborIndex(
                    "EUR-RFR", tenor, 2, Currencies.eur(),
                    new Target(),
                    BusinessDayConvention.MODIFIED_FOLLOWING, false,
                    new Actual360(), curve);
            case "GBP" -> new IborIndex(
                    "GBP-RFR", tenor, 0, Currencies.gbp(),
                    new UnitedKingdom(UnitedKingdom.Market.Settlement),
                    BusinessDayConvention.MODIFIED_FOLLOWING, false,
                    new Actual365Fixed(), curve);
            default -> throw new IllegalArgumentException("Unsupported currency for vanilla IRS: " + currency);
        };
    }

    private static Period defaultIborTenor(String currency) {
        return switch (currency) {
            case "USD" -> new Period(3, TimeUnit.MONTHS);
            case "EUR", "GBP" -> new Period(6, TimeUnit.MONTHS);
            default -> new Period(3, TimeUnit.MONTHS);
        };
    }

    private static Period resolveTenor(SwapAnalyzeRequest request) {
        if (request.tenor() != null && !request.tenor().isBlank()) {
            return QuantTypeMapper.toPeriod(request.tenor());
        }
        return new Period();
    }

    private static boolean resolveSolvePar(SwapAnalyzeRequest request) {
        if (request.solvePar() != null) {
            return request.solvePar();
        }
        return request.fixedRate() == null;
    }

    private static String resolveProductType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("productType is required (OIS or VANILLA_IRS)");
        }
        String value = raw.trim().toUpperCase();
        return switch (value) {
            case "OIS" -> "OIS";
            case "VANILLA_IRS", "IRS", "VANILLA" -> "VANILLA_IRS";
            default -> throw new IllegalArgumentException(
                    "Unsupported productType: " + raw + " (expected OIS or VANILLA_IRS)");
        };
    }

    private static String resolveSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return "PAY_FIXED";
        }
        String value = raw.trim().toUpperCase();
        return switch (value) {
            case "PAY_FIXED", "PAYER", "PAY" -> "PAY_FIXED";
            case "RECEIVE_FIXED", "RECEIVER", "RECEIVE" -> "RECEIVE_FIXED";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw + " (expected PAY_FIXED or RECEIVE_FIXED)");
        };
    }

    private static Swap.Type toSwapType(String side) {
        return "RECEIVE_FIXED".equals(side) ? Swap.Type.Receiver : Swap.Type.Payer;
    }

    private static String frequencyOf(List<CashFlow> leg) {
        Date previous = null;
        Integer months = null;
        for (CashFlow cf : leg) {
            if (!(cf instanceof Coupon coupon)) {
                continue;
            }
            Date start = coupon.accrualStartDate();
            if (previous != null) {
                int delta = Math.max(1, (int) Math.round(TimeUtils.substract(start, previous) * 12.0 / 365.0));
                months = months == null ? delta : months;
            }
            previous = start;
        }
        if (months == null) {
            if (leg.stream().filter(cf -> cf instanceof Coupon).count() <= 1) {
                return "ANNUAL";
            }
            return "UNKNOWN";
        }
        return switch (months) {
            case 1 -> "MONTHLY";
            case 3 -> "QUARTERLY";
            case 6 -> "SEMIANNUAL";
            case 12 -> "ANNUAL";
            default -> months + "M";
        };
    }

    private static String dayCounterOf(List<CashFlow> leg) {
        for (CashFlow cf : leg) {
            if (cf instanceof Coupon coupon) {
                DayCounter dc = coupon.dayCounter();
                if (dc != null && dc.name() != null && !dc.name().isBlank()) {
                    return dc.name();
                }
            }
        }
        return "";
    }

    private static String calendarLabel(SwapAnalyzeRequest request, String overnightIndex) {
        if (request.calendar() != null && !request.calendar().isBlank()) {
            return request.calendar().trim().toUpperCase();
        }
        return switch (overnightIndex) {
            case "SOFR" -> "US_SETTLEMENT";
            case "ESTR" -> "TARGET";
            case "SONIA" -> "UK";
            default -> "INDEX";
        };
    }

    private static String conventionLabel(SwapAnalyzeRequest request) {
        if (request.businessDayConvention() != null && !request.businessDayConvention().isBlank()) {
            return request.businessDayConvention().trim().toUpperCase();
        }
        return "MODIFIED_FOLLOWING";
    }

    private static String formatBump(double bumpBps) {
        if (Math.abs(bumpBps - Math.rint(bumpBps)) < 1.0e-12) {
            return String.format(java.util.Locale.US, "%.0f", bumpBps);
        }
        return String.format(java.util.Locale.US, "%.2f", bumpBps);
    }

    private OisCurvePreset curvePreset(String id) {
        return curvePricingService.presets().stream()
                .filter(preset -> id.equals(preset.id()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing curve preset " + id));
    }

    private SwapPreset oisPreset(
            String id,
            String name,
            String description,
            OisCurvePreset curve,
            String tenor,
            double notional,
            Double fixedRate,
            boolean solvePar,
            String side) {
        var curveReq = curve.request();
        SwapAnalyzeRequest request = new SwapAnalyzeRequest(
                curveReq.evaluationDate(),
                "OIS",
                curve.currency(),
                curve.overnightIndex(),
                curveReq.interpolation(),
                curveReq.settlementDays(),
                curveReq.quotes(),
                tenor,
                null,
                null,
                notional,
                fixedRate,
                solvePar,
                side,
                null,
                null,
                null,
                null,
                null,
                null,
                DEFAULT_DV01_BUMP_BPS);
        return new SwapPreset(id, name, description, curve.currency(), curve.overnightIndex(), "OIS", request);
    }

    private SwapPreset irsPreset(
            String id,
            String name,
            String description,
            OisCurvePreset curve,
            String tenor,
            String iborTenor,
            double notional) {
        var curveReq = curve.request();
        SwapAnalyzeRequest request = new SwapAnalyzeRequest(
                curveReq.evaluationDate(),
                "VANILLA_IRS",
                curve.currency(),
                curve.overnightIndex(),
                curveReq.interpolation(),
                curveReq.settlementDays(),
                curveReq.quotes(),
                tenor,
                null,
                null,
                notional,
                null,
                true,
                "PAY_FIXED",
                null,
                null,
                null,
                null,
                null,
                iborTenor,
                DEFAULT_DV01_BUMP_BPS);
        return new SwapPreset(id, name, description, curve.currency(), curve.overnightIndex(), "VANILLA_IRS", request);
    }

    private record PricedSwap(
            String productType,
            String side,
            Swap.Type type,
            Date startDate,
            Date maturityDate,
            double fixedRate,
            double fairRate,
            double npv,
            double fixedLegNpv,
            double floatingLegNpv,
            double pv01,
            String floatingIndex,
            String floatingType,
            String fixedFrequency,
            String floatingFrequency,
            String fixedDayCounter,
            String calendarLabel,
            String businessDayConvention,
            List<CashFlow> fixedLeg,
            List<CashFlow> floatingLeg) {
    }
}
