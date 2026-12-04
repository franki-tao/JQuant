package jquant.service.api.curve;

import jquant.Handle;
import jquant.indexes.Estr;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Sofr;
import jquant.indexes.Sonia;
import jquant.math.interpolations.CubicInterpolation;
import jquant.math.interpolations.impl.ConvexMonotone;
import jquant.math.interpolations.impl.Cubic;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.LogLinear;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.common.QuantTypeMapper;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.OISRateHelper;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.daycounters.Actual365Fixed;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared OIS piecewise-curve bootstrap used by the yield-curve booth and the
 * swap workbench. Callers must set the evaluation date on the pricing thread
 * before bootstrapping; this factory does not touch {@code Settings}.
 */
public final class OisCurveFactory {

    public static final String[] STANDARD_TENORS = {
            "1M", "2M", "3M", "6M", "9M", "1Y", "18M", "2Y", "3Y", "4Y",
            "5Y", "7Y", "10Y", "12Y", "15Y", "20Y", "25Y", "30Y"
    };

    /** Tight tolerance for helper repricing of well-behaved OIS quotes. */
    public static final double REPRICE_TOLERANCE = 1.0e-6;

    public static final DayCounter CURVE_DAY_COUNTER = new Actual365Fixed();
    public static final int DEFAULT_SETTLEMENT_DAYS = 2;

    private OisCurveFactory() {
    }

    public static void validateRequest(OisBootstrapRequest request) {
        if (request.quotes() == null || request.quotes().size() < 2) {
            throw new IllegalArgumentException("at least two OIS quotes are required to bootstrap a curve");
        }
        createIndex(request.currency(), request.overnightIndex());
        resolveInterpolation(request.interpolation());
        parseQuotes(request.quotes());
    }

    public static BootstrappedOisCurve bootstrap(
            Date evalDate,
            String currency,
            String overnightIndex,
            String interpolationCode,
            Integer settlementDaysOrNull,
            List<OisBootstrapRequest.Quote> quotes) {
        int settlementDays = settlementDaysOrNull != null
                ? settlementDaysOrNull
                : DEFAULT_SETTLEMENT_DAYS;
        ResolvedOvernightIndex resolvedIndex = createIndex(currency, overnightIndex);
        InterpolationSpec interpolation = resolveInterpolation(interpolationCode);
        List<ParsedOisQuote> parsedQuotes = parseQuotes(quotes);

        List<SimpleQuote> marketQuotes = new ArrayList<>(parsedQuotes.size());
        List<RateHelper> helpers = new ArrayList<>(parsedQuotes.size());
        for (ParsedOisQuote parsed : parsedQuotes) {
            SimpleQuote quote = new SimpleQuote(parsed.rate());
            marketQuotes.add(quote);
            helpers.add(new OISRateHelper(
                    settlementDays,
                    parsed.tenor(),
                    new Handle<>(quote, true),
                    resolvedIndex.index()));
        }

        PiecewiseYieldCurve curve;
        try {
            curve = new PiecewiseYieldCurve(
                    evalDate,
                    helpers,
                    CURVE_DAY_COUNTER,
                    interpolation.traits(),
                    interpolation.interpolator());
            curve.nodes();
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("OIS curve bootstrap failed: " + ex.getMessage(), ex);
        }

        return new BootstrappedOisCurve(
                curve,
                marketQuotes,
                helpers,
                parsedQuotes,
                resolvedIndex,
                interpolation,
                settlementDays,
                evalDate,
                curve.referenceDate());
    }

    public static ResolvedOvernightIndex createIndex(String currency, String overnightIndex) {
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency is required (USD, EUR, or GBP)");
        }
        if (overnightIndex == null || overnightIndex.isBlank()) {
            throw new IllegalArgumentException("overnightIndex is required (SOFR, ESTR, or SONIA)");
        }
        String ccy = currency.trim().toUpperCase();
        String indexName = overnightIndex.trim().toUpperCase();
        return switch (indexName) {
            case "SOFR" -> requireCurrency(ccy, "USD", "SOFR", new Sofr());
            case "ESTR" -> requireCurrency(ccy, "EUR", "ESTR", new Estr());
            case "SONIA" -> requireCurrency(ccy, "GBP", "SONIA", new Sonia());
            default -> throw new IllegalArgumentException(
                    "Unsupported overnightIndex: " + overnightIndex + " (expected SOFR, ESTR, or SONIA)");
        };
    }

    public static OvernightIndex indexOnCurve(String overnightIndex, Handle<jquant.termstructures.YieldTermStructure> curve) {
        String indexName = overnightIndex.trim().toUpperCase();
        return switch (indexName) {
            case "SOFR" -> new Sofr(curve);
            case "ESTR" -> new Estr(curve);
            case "SONIA" -> new Sonia(curve);
            default -> throw new IllegalArgumentException(
                    "Unsupported overnightIndex: " + overnightIndex + " (expected SOFR, ESTR, or SONIA)");
        };
    }

    public static List<ParsedOisQuote> parseQuotes(List<OisBootstrapRequest.Quote> quotes) {
        Map<String, ParsedOisQuote> unique = new LinkedHashMap<>();
        for (OisBootstrapRequest.Quote quote : quotes) {
            if (quote == null || quote.tenor() == null || quote.tenor().isBlank()) {
                throw new IllegalArgumentException("each quote must include a tenor such as 1M or 30Y");
            }
            if (!Double.isFinite(quote.rate())) {
                throw new IllegalArgumentException("quote rate for " + quote.tenor() + " must be a finite number");
            }
            if (quote.rate() <= -0.05 || quote.rate() >= 0.30) {
                throw new IllegalArgumentException(
                        "quote rate for " + quote.tenor() + " is outside the supported range (-5% to 30%)");
            }
            Period tenor = QuantTypeMapper.toPeriod(quote.tenor());
            String label = quote.tenor().trim().toUpperCase();
            if (unique.containsKey(label)) {
                throw new IllegalArgumentException("duplicate tenor: " + label);
            }
            unique.put(label, new ParsedOisQuote(label, tenor, quote.rate()));
        }
        return new ArrayList<>(unique.values());
    }

    public static InterpolationSpec resolveInterpolation(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException(
                    "interpolation is required (LOG_LINEAR_DISCOUNT, CUBIC_SPLINE, or CONVEX_MONOTONE)");
        }
        return switch (code.trim().toUpperCase()) {
            case "LOG_LINEAR_DISCOUNT" -> new InterpolationSpec(
                    "LOG_LINEAR_DISCOUNT",
                    "PiecewiseYieldCurve<Discount, LogLinear>",
                    BootstrapTraits.Discount,
                    new LogLinear());
            case "CUBIC_SPLINE" -> new InterpolationSpec(
                    "CUBIC_SPLINE",
                    "PiecewiseYieldCurve<ZeroYield, Cubic(Spline, Hyman monotonic, natural boundaries)>",
                    BootstrapTraits.ZeroYield,
                    naturalCubicSpline());
            case "CONVEX_MONOTONE" -> new InterpolationSpec(
                    "CONVEX_MONOTONE",
                    "PiecewiseYieldCurve<ForwardRate, ConvexMonotone>",
                    BootstrapTraits.ForwardRate,
                    new ConvexMonotone());
            default -> throw new IllegalArgumentException(
                    "Unsupported interpolation: " + code
                            + " (expected LOG_LINEAR_DISCOUNT, CUBIC_SPLINE, or CONVEX_MONOTONE)");
        };
    }

    private static Cubic naturalCubicSpline() {
        return new Cubic(CubicInterpolation.DerivativeApprox.Spline, true,
                CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0,
                CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0);
    }

    private static ResolvedOvernightIndex requireCurrency(
            String currency, String expected, String indexName, OvernightIndex index) {
        if (!expected.equals(currency)) {
            throw new IllegalArgumentException(indexName + " requires currency " + expected + ", not " + currency);
        }
        return new ResolvedOvernightIndex(expected, indexName, index);
    }

    public record ResolvedOvernightIndex(String currency, String overnightIndex, OvernightIndex index) {
    }

    public record ParsedOisQuote(String tenorLabel, Period tenor, double rate) {
    }

    public record InterpolationSpec(
            String code, String traitLabel, BootstrapTraits traits, Interpolator interpolator) {
    }

    public record BootstrappedOisCurve(
            PiecewiseYieldCurve curve,
            List<SimpleQuote> marketQuotes,
            List<RateHelper> helpers,
            List<ParsedOisQuote> parsedQuotes,
            ResolvedOvernightIndex resolvedIndex,
            InterpolationSpec interpolation,
            int settlementDays,
            Date evaluationDate,
            Date referenceDate) {
    }
}
