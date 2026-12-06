package jquant.service.api.ois;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Settings;
import jquant.cashflows.Coupon;
import jquant.indexes.OvernightIndex;
import jquant.instruments.MakeOIS;
import jquant.instruments.OvernightIndexedSwap;
import jquant.instruments.Swap;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.ois.dto.OisPreset;
import jquant.service.api.ois.dto.OisRequest;
import jquant.service.api.ois.dto.OisResponse;
import jquant.service.api.risk.Ir01Bucket;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Session-curve overnight-indexed swap pricing for the Rates OIS workbench.
 *
 * <p>Product is official {@link MakeOIS} / {@link OvernightIndexedSwap} /
 * {@link DiscountingSwapEngine} only. USD tickets require the USD SOFR session
 * curve; EUR tickets require EUR ESTR. Curves are read through
 * {@link OisCurveCache#resolve} only — never {@code resolveUncached()}, and
 * never mutated. The quote-bootstrap {@code /api/v1/swaps} API is unchanged.
 */
@Service
public class OisPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final double DEFAULT_NOTIONAL = 10_000_000.0;
    private static final String DEFAULT_SIDE = "PAY_FIXED";
    private static final String DEFAULT_TENOR = "5Y";
    private static final String ENGINE = "Discounting";
    private static final String DEMO_DISCLAIMER =
            "Demo fixed rates and curve pillars are illustrative, not live market data. "
                    + "Attach the matching USD SOFR or EUR ESTR session curve before analyzing "
                    + "on the workbench; the workbench does not copy preset pillars.";
    private static final Set<String> CLOSED_TENORS = Set.of(
            "1Y", "2Y", "3Y", "5Y", "7Y", "10Y", "15Y", "20Y", "30Y");

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public OisPricingService(QuantExecutionGuard executionGuard,
                             OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<OisPreset> presets() {
        return List.of(usdDemoPreset(), eurDemoPreset());
    }

    public OisResponse analyze(OisRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization
    // ------------------------------------------------------------------

    private static Normalized normalize(OisRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an OIS request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        String currency = requireCurrency(request.currency());
        String expectedIndex = expectedIndex(currency);
        OisBootstrapRequest curveRequest = normalizeCurveRequest(
                request.curve(), evaluationDate, currency, expectedIndex);

        String side = normalizeSide(request.side());

        double notional = request.notional() == null
                ? DEFAULT_NOTIONAL : request.notional();
        if (!Double.isFinite(notional) || notional <= 0.0) {
            throw new IllegalArgumentException(
                    "notional must be a positive finite number");
        }

        String tenor = blankToNull(request.tenor());
        tenor = tenor == null ? DEFAULT_TENOR : tenor.trim().toUpperCase();
        if (!CLOSED_TENORS.contains(tenor)) {
            throw new IllegalArgumentException(
                    "Unsupported tenor: " + request.tenor()
                            + " (expected one of 1Y, 2Y, 3Y, 5Y, 7Y, 10Y, 15Y, 20Y, 30Y)");
        }
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        boolean solvePar = resolveSolvePar(request);
        Double fixedRate = request.fixedRate();
        if (!solvePar) {
            if (fixedRate == null || !Double.isFinite(fixedRate)) {
                throw new IllegalArgumentException(
                        "fixedRate is required when solvePar is false");
            }
            if (fixedRate <= -0.05 || fixedRate >= 0.30) {
                throw new IllegalArgumentException(
                        "fixedRate is outside the supported range (-5% to 30%)");
            }
        } else if (fixedRate != null && Double.isFinite(fixedRate)
                && (fixedRate <= -0.05 || fixedRate >= 0.30)) {
            throw new IllegalArgumentException(
                    "fixedRate is outside the supported range (-5% to 30%)");
        }

        return new Normalized(
                evaluationDate,
                curveRequest,
                currency,
                expectedIndex,
                side,
                notional,
                tenor,
                tenorPeriod,
                fixedRate,
                solvePar);
    }

    private static String requireCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("currency is required (USD or EUR)");
        }
        String currency = raw.trim().toUpperCase();
        if (!currency.equals("USD") && !currency.equals("EUR")) {
            throw new IllegalArgumentException(
                    "Unsupported currency: " + raw
                            + " (OIS workbench supports USD and EUR only; GBP/SONIA is out of scope)");
        }
        return currency;
    }

    private static String expectedIndex(String currency) {
        return switch (currency) {
            case "USD" -> "SOFR";
            case "EUR" -> "ESTR";
            default -> throw new IllegalArgumentException(
                    "Unsupported currency: " + currency);
        };
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve,
            LocalDate evaluationDate,
            String expectedCurrency,
            String expectedOvernightIndex) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    "curve is required (attach the " + expectedCurrency + " "
                            + expectedOvernightIndex
                            + " session curve from Yield Curves)");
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
                            + " must match the OIS evaluationDate " + evaluationDate);
        }
        if (curve.currency() == null || curve.overnightIndex() == null) {
            throw new IllegalArgumentException(
                    "curve must specify currency " + expectedCurrency
                            + " and overnightIndex " + expectedOvernightIndex);
        }
        String currency = curve.currency().trim().toUpperCase();
        String overnightIndex = curve.overnightIndex().trim().toUpperCase();
        if (!currency.equals(expectedCurrency)
                || !overnightIndex.equals(expectedOvernightIndex)) {
            throw new IllegalArgumentException(
                    "curve must be " + expectedCurrency + " + "
                            + expectedOvernightIndex
                            + " (received " + currency + " + " + overnightIndex
                            + "); bootstrap the matching preset in Yield Curves");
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
            return DEFAULT_SIDE;
        }
        return switch (raw.trim().toUpperCase()) {
            case "PAY_FIXED", "PAYER", "PAY" -> "PAY_FIXED";
            case "RECEIVE_FIXED", "RECEIVER", "RECEIVE" -> "RECEIVE_FIXED";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected PAY_FIXED or RECEIVE_FIXED)");
        };
    }

    private static boolean resolveSolvePar(OisRequest request) {
        if (request.solvePar() != null) {
            return request.solvePar();
        }
        return request.fixedRate() == null;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Compute
    // ------------------------------------------------------------------

    private OisResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evalDate = QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evalDate);

        OisCurveCache.ResolvedCurve resolved = oisCurveCache.resolve(normalized.curve());
        YieldTermStructure curve = resolved.curve();
        Handle<YieldTermStructure> curveHandle = new Handle<>(curve, true);

        PricedOis priced = priceOnCurve(normalized, curve, curveHandle, null);

        if (TimeUtils.greater(priced.maturityDate(), curve.maxDate())) {
            throw new IllegalArgumentException(
                    "swap maturity " + QuantTypeMapper.toLocalDate(priced.maturityDate())
                            + " is past the curve end "
                            + QuantTypeMapper.toLocalDate(curve.maxDate())
                            + "; use a shorter tenor or extend the session curve");
        }

        // Parallel IR01 with frozen fixed rate on a request-local zero-spreaded curve.
        YieldTermStructure spreaded =
                RiskBumpHelpers.zeroSpreaded(curve, RiskBumpHelpers.BP);
        Handle<YieldTermStructure> spreadedHandle = new Handle<>(spreaded, true);
        double bumpedNpv = priceOnCurve(
                normalized, spreaded, spreadedHandle, priced.fixedRate()).npv();
        double ir01 = bumpedNpv - priced.npv();
        if (!Double.isFinite(ir01)) {
            throw new IllegalArgumentException("IR01 bump produced a non-finite NPV");
        }

        OvernightIndex calendarIndex = OisCurveFactory.createIndex(
                normalized.currency(), normalized.overnightIndex()).index();
        Date[] keyDates = RiskBumpHelpers.keyRateDates(
                curve, calendarIndex, resolved.summary().settlementDays());
        List<Ir01Bucket> bucketedIr01 =
                new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
        for (int i = 0; i < RiskBumpHelpers.KEY_RATE_TENORS.size(); i++) {
            YieldTermStructure keyCurve = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                    curve, keyDates, i, RiskBumpHelpers.BP);
            Handle<YieldTermStructure> keyHandle = new Handle<>(keyCurve, true);
            double keyNpv = priceOnCurve(
                    normalized, keyCurve, keyHandle, priced.fixedRate()).npv();
            if (!Double.isFinite(keyNpv)) {
                throw new IllegalArgumentException(
                        "bucketed IR01 bump at "
                                + RiskBumpHelpers.KEY_RATE_TENORS.get(i)
                                + " produced a non-finite NPV");
            }
            bucketedIr01.add(new Ir01Bucket(
                    RiskBumpHelpers.KEY_RATE_TENORS.get(i),
                    keyNpv - priced.npv()));
        }

        List<OisResponse.CashFlowRow> cashFlows = collectCashflows(
                priced.fixedLeg(),
                priced.floatingLeg(),
                priced.type(),
                curve,
                evalDate);

        return new OisResponse(
                normalized.evaluationDate(),
                normalized.currency(),
                normalized.overnightIndex(),
                priced.side(),
                sideLabel(priced.side()),
                normalized.notional(),
                normalized.tenor(),
                QuantTypeMapper.toLocalDate(priced.startDate()),
                QuantTypeMapper.toLocalDate(priced.maturityDate()),
                priced.fixedRate(),
                priced.fairRate(),
                priced.npv(),
                priced.fixedLegNpv(),
                priced.floatingLegNpv(),
                ENGINE,
                provenance(resolved),
                priced.fixedFrequency(),
                priced.floatingFrequency(),
                priced.fixedDayCounter(),
                calendarLabel(normalized.overnightIndex()),
                "MODIFIED_FOLLOWING",
                cashFlows,
                DEMO_DISCLAIMER,
                (System.nanoTime() - startNanos) / 1_000_000.0,
                ir01,
                bucketedIr01);
    }

    /**
     * Prices an OIS on {@code curve}. When {@code frozenFixedRate} is non-null,
     * that coupon is forced (for IR01 bumps). Otherwise the request's solvePar /
     * fixedRate rules apply.
     */
    private PricedOis priceOnCurve(
            Normalized normalized,
            YieldTermStructure curve,
            Handle<YieldTermStructure> curveHandle,
            Double frozenFixedRate) {
        try {
            OvernightIndex index = OisCurveFactory.indexOnCurve(
                    normalized.overnightIndex(), curveHandle);
            MakeOIS builder = new MakeOIS(normalized.tenorPeriod(), index)
                    .withNominal(normalized.notional())
                    .withType(toSwapType(normalized.side()))
                    .withDiscountingTermStructure(curveHandle)
                    .withTelescopicValueDates(true)
                    .withSettlementDays(settlementDays(normalized.curve()));

            if (frozenFixedRate != null) {
                builder.withFixedRate(frozenFixedRate);
            } else if (!normalized.solvePar()) {
                builder.withFixedRate(normalized.fixedRate());
            }

            OvernightIndexedSwap swap = builder.makeSwap();
            swap.setPricingEngine(new DiscountingSwapEngine(curveHandle));

            double npv = finite(swap.NPV(), "OIS NPV");
            double fairRate = finite(swap.fairRate(), "OIS fair rate");
            double fixedRate = finite(swap.fixedRate(), "OIS fixed rate");
            double fixedLegNpv = finite(swap.fixedLegNPV(), "fixed leg NPV");
            double floatingLegNpv = finite(swap.overnightLegNPV(), "overnight leg NPV");

            return new PricedOis(
                    normalized.side(),
                    swap.swapType(),
                    swap.startDate(),
                    swap.maturityDate(),
                    fixedRate,
                    fairRate,
                    npv,
                    fixedLegNpv,
                    floatingLegNpv,
                    frequencyOf(swap.fixedLeg()),
                    frequencyOf(swap.overnightLeg()),
                    dayCounterOf(swap.fixedLeg()),
                    swap.fixedLeg(),
                    swap.overnightLeg());
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "OIS pricing failed: " + ex.getMessage(), ex);
        }
    }

    private static int settlementDays(OisBootstrapRequest curve) {
        return curve.settlementDays() != null
                ? curve.settlementDays()
                : OisCurveFactory.DEFAULT_SETTLEMENT_DAYS;
    }

    private static Swap.Type toSwapType(String side) {
        return "RECEIVE_FIXED".equals(side) ? Swap.Type.Receiver : Swap.Type.Payer;
    }

    private static String sideLabel(String side) {
        return "RECEIVE_FIXED".equals(side) ? "Receive fixed" : "Pay fixed";
    }

    private static String calendarLabel(String overnightIndex) {
        return switch (overnightIndex) {
            case "SOFR" -> "US_SOFR";
            case "ESTR" -> "TARGET";
            default -> "INDEX";
        };
    }

    private static OisResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new OisResponse.CurveProvenance(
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
    // Cashflows
    // ------------------------------------------------------------------

    private List<OisResponse.CashFlowRow> collectCashflows(
            List<CashFlow> fixedLeg,
            List<CashFlow> floatingLeg,
            Swap.Type type,
            YieldTermStructure curve,
            Date evalDate) {
        List<OisResponse.CashFlowRow> rows = new ArrayList<>();
        int fixedSign = type == Swap.Type.Payer ? -1 : 1;
        appendLeg(rows, fixedLeg, "FIXED", fixedSign, curve, evalDate);
        appendLeg(rows, floatingLeg, "OVERNIGHT", -fixedSign, curve, evalDate);
        rows.sort((a, b) -> {
            int byDate = a.paymentDate().compareTo(b.paymentDate());
            if (byDate != 0) {
                return byDate;
            }
            return a.type().compareTo(b.type());
        });
        List<OisResponse.CashFlowRow> numbered = new ArrayList<>(rows.size());
        int idx = 1;
        for (OisResponse.CashFlowRow row : rows) {
            numbered.add(new OisResponse.CashFlowRow(
                    idx++,
                    row.paymentDate(),
                    row.accrualStart(),
                    row.accrualEnd(),
                    row.type(),
                    row.rate(),
                    row.amount(),
                    row.discountFactor(),
                    row.presentValue()));
        }
        return numbered;
    }

    private void appendLeg(
            List<OisResponse.CashFlowRow> rows,
            List<CashFlow> leg,
            String type,
            int sign,
            YieldTermStructure curve,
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
                    // forecast/fixing may be unavailable; leave rate blank
                }
            }
            rows.add(new OisResponse.CashFlowRow(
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

    private static String frequencyOf(List<CashFlow> leg) {
        Date previous = null;
        Integer months = null;
        for (CashFlow cf : leg) {
            if (!(cf instanceof Coupon coupon)) {
                continue;
            }
            Date start = coupon.accrualStartDate();
            if (previous != null) {
                int delta = Math.max(1, (int) Math.round(
                        TimeUtils.substract(start, previous) * 12.0 / 365.0));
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

    // ------------------------------------------------------------------
    // Presets
    // ------------------------------------------------------------------

    private static OisPreset usdDemoPreset() {
        OisBootstrapRequest curve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                "USD",
                "SOFR",
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                usdSofrDemoQuotes());
        OisRequest request = new OisRequest(
                DEMO_EVALUATION_DATE,
                curve,
                "USD",
                "PAY_FIXED",
                DEFAULT_NOTIONAL,
                "5Y",
                0.03,
                false);
        return new OisPreset(
                "usd-sofr-ois-5y-demo",
                "USD SOFR 5Y OIS (3% coupon)",
                "5-year USD SOFR overnight-indexed swap with a 3.00% fixed rate "
                        + "(off market versus the demo par rate so NPV and IR01 are visible). "
                        + "Discounted and forecast on the same SOFR curve. "
                        + "The preset embeds a demo USD SOFR curve for API/Swagger clients; "
                        + "the workbench attaches the USD SOFR session from Yield Curves and "
                        + "does not copy pillars. " + DEMO_DISCLAIMER,
                "USD",
                "SOFR",
                request);
    }

    private static OisPreset eurDemoPreset() {
        OisBootstrapRequest curve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                "EUR",
                "ESTR",
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                eurEstrDemoQuotes());
        OisRequest request = new OisRequest(
                DEMO_EVALUATION_DATE,
                curve,
                "EUR",
                "PAY_FIXED",
                DEFAULT_NOTIONAL,
                "10Y",
                null,
                true);
        return new OisPreset(
                "eur-estr-ois-10y-demo",
                "EUR ESTR 10Y OIS",
                "10-year EUR ESTR overnight-indexed swap priced at par on the same ESTR "
                        + "curve. The preset embeds a demo EUR ESTR curve for API/Swagger "
                        + "clients; the workbench attaches the EUR ESTR session from Yield "
                        + "Curves and does not copy pillars. " + DEMO_DISCLAIMER,
                "EUR",
                "ESTR",
                request);
    }

    private static List<OisBootstrapRequest.Quote> usdSofrDemoQuotes() {
        double[] rates = {
                0.0433, 0.0430, 0.0425, 0.0410, 0.0395, 0.0382, 0.0365, 0.0355,
                0.0348, 0.0350, 0.0355, 0.0365, 0.0378, 0.0385, 0.0392, 0.0398,
                0.0396, 0.0390
        };
        return quotesFrom(rates);
    }

    private static List<OisBootstrapRequest.Quote> eurEstrDemoQuotes() {
        double[] rates = {
                0.0205, 0.0204, 0.0202, 0.0198, 0.0195, 0.0194, 0.0196, 0.0199,
                0.0208, 0.0216, 0.0223, 0.0235, 0.0248, 0.0255, 0.0262, 0.0268,
                0.0266, 0.0262
        };
        return quotesFrom(rates);
    }

    private static List<OisBootstrapRequest.Quote> quotesFrom(double[] rates) {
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
            String currency,
            String overnightIndex,
            String side,
            double notional,
            String tenor,
            Period tenorPeriod,
            Double fixedRate,
            boolean solvePar) {
    }

    private record PricedOis(
            String side,
            Swap.Type type,
            Date startDate,
            Date maturityDate,
            double fixedRate,
            double fairRate,
            double npv,
            double fixedLegNpv,
            double floatingLegNpv,
            String fixedFrequency,
            String floatingFrequency,
            String fixedDayCounter,
            List<CashFlow> fixedLeg,
            List<CashFlow> floatingLeg) {
    }
}
