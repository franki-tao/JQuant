package jquant.service.api.curve;

import jquant.Compounding;
import jquant.Handle;
import jquant.Settings;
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
import jquant.service.api.curve.dto.OisBootstrapResponse;
import jquant.service.api.curve.dto.OisCurvePreset;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.OISRateHelper;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.daycounters.Actual365Fixed;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
public class CurvePricingService {

    static final String[] STANDARD_TENORS = {
            "1M", "2M", "3M", "6M", "9M", "1Y", "18M", "2Y", "3Y", "4Y",
            "5Y", "7Y", "10Y", "12Y", "15Y", "20Y", "25Y", "30Y"
    };

    /** Tight tolerance for helper repricing of well-behaved OIS quotes. */
    static final double REPRICE_TOLERANCE = 1.0e-6;

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final DayCounter CURVE_DAY_COUNTER = new Actual365Fixed();
    private static final Period FORWARD_TENOR = new Period(3, TimeUnit.MONTHS);
    private static final Compounding ZERO_COMPOUNDING = Compounding.Continuous;
    private static final Compounding FORWARD_COMPOUNDING = Compounding.Simple;
    private static final Frequency RATE_FREQUENCY = Frequency.ANNUAL;
    private static final int DEFAULT_SETTLEMENT_DAYS = 2;
    private static final String DEMO_DISCLAIMER =
            "Quotes are realistic demo levels, not live market data.";

    private final QuantExecutionGuard executionGuard;

    public CurvePricingService(QuantExecutionGuard executionGuard) {
        this.executionGuard = executionGuard;
    }

    public List<OisCurvePreset> presets() {
        return List.of(usdSofrPreset(), eurEstrPreset(), gbpSoniaPreset());
    }

    public OisBootstrapResponse bootstrapOis(OisBootstrapRequest request) {
        validateRequest(request);
        return executionGuard.execute(() -> computeBootstrap(request));
    }

    private OisBootstrapResponse computeBootstrap(OisBootstrapRequest request) {
        long startNanos = System.nanoTime();

        Date evalDate = QuantTypeMapper.toQuantDate(request.evaluationDate());
        Settings.instance.evaluationDate().equal(evalDate);

        int settlementDays = request.settlementDays() != null
                ? request.settlementDays()
                : DEFAULT_SETTLEMENT_DAYS;
        ResolvedIndex resolvedIndex = createIndex(request.currency(), request.overnightIndex());
        OvernightIndex index = resolvedIndex.index();
        InterpolationChoice interpolation = resolveInterpolation(request.interpolation());

        List<ParsedQuote> parsedQuotes = parseQuotes(request.quotes());
        List<RateHelper> helpers = new ArrayList<>(parsedQuotes.size());
        for (ParsedQuote parsed : parsedQuotes) {
            helpers.add(new OISRateHelper(
                    settlementDays,
                    parsed.tenor,
                    new Handle<>(new SimpleQuote(parsed.rate), true),
                    index));
        }

        PiecewiseYieldCurve curve;
        try {
            curve = new PiecewiseYieldCurve(
                    evalDate,
                    helpers,
                    CURVE_DAY_COUNTER,
                    interpolation.traits(),
                    interpolation.interpolator());
            // Force the iterative bootstrap before reading helpers or samples.
            curve.nodes();
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("OIS curve bootstrap failed: " + ex.getMessage(), ex);
        }

        Date referenceDate = curve.referenceDate();
        Date maxDate = curve.maxDate();
        List<OisBootstrapResponse.PillarPoint> pillars = new ArrayList<>(parsedQuotes.size());
        double maxAbsQuoteError = 0.0;

        for (int i = 0; i < parsedQuotes.size(); i++) {
            ParsedQuote parsed = parsedQuotes.get(i);
            RateHelper helper = helpers.get(i);
            double implied = helper.impliedQuote();
            double error = helper.quoteError();
            if (!Double.isFinite(implied) || !Double.isFinite(error)) {
                throw new IllegalArgumentException(
                        "OIS helper " + parsed.tenorLabel + " produced a non-finite implied quote");
            }
            maxAbsQuoteError = Math.max(maxAbsQuoteError, Math.abs(error));
            if (Math.abs(error) > REPRICE_TOLERANCE) {
                throw new IllegalArgumentException(
                        "OIS helper " + parsed.tenorLabel + " failed to reprice within "
                                + REPRICE_TOLERANCE + ": market=" + parsed.rate
                                + " implied=" + implied + " error=" + error);
            }
            Date pillarDate = helper.pillarDate();
            pillars.add(samplePillar(parsed.tenorLabel, parsed.rate, implied, error,
                    curve, referenceDate, maxDate, pillarDate));
        }

        List<OisBootstrapResponse.CurveSample> samples = denseSamples(curve, referenceDate, maxDate, pillars);

        return new OisBootstrapResponse(
                request.evaluationDate(),
                QuantTypeMapper.toLocalDate(referenceDate),
                resolvedIndex.currency(),
                resolvedIndex.overnightIndex(),
                interpolation.code(),
                interpolation.traitLabel(),
                "ACT_365F",
                "CONTINUOUS",
                "ACT_365F",
                "3M",
                "SIMPLE",
                "ACT_365F",
                settlementDays,
                maxAbsQuoteError,
                pillars,
                samples,
                (System.nanoTime() - startNanos) / 1_000_000.0);
    }

    private OisBootstrapResponse.PillarPoint samplePillar(
            String tenor,
            double marketRate,
            double impliedRate,
            double quoteError,
            PiecewiseYieldCurve curve,
            Date referenceDate,
            Date maxDate,
            Date pillarDate) {
        MarketPoint point = sampleAt(curve, referenceDate, maxDate, pillarDate);
        return new OisBootstrapResponse.PillarPoint(
                tenor,
                QuantTypeMapper.toLocalDate(pillarDate),
                point.yearFraction(),
                marketRate,
                impliedRate,
                quoteError,
                point.zeroRate(),
                point.forwardRate(),
                point.discountFactor());
    }

    private List<OisBootstrapResponse.CurveSample> denseSamples(
            PiecewiseYieldCurve curve,
            Date referenceDate,
            Date maxDate,
            List<OisBootstrapResponse.PillarPoint> pillars) {
        TreeMap<Integer, Date> dates = new TreeMap<>();
        dates.put(referenceDate.serialNumber(), referenceDate);
        for (int months = 1; months <= 360; months++) {
            Date d = referenceDate.add(new Period(months, TimeUnit.MONTHS));
            if (TimeUtils.greater(d, maxDate)) {
                break;
            }
            dates.put(d.serialNumber(), d);
        }
        dates.put(maxDate.serialNumber(), maxDate);
        for (OisBootstrapResponse.PillarPoint pillar : pillars) {
            Date d = QuantTypeMapper.toQuantDate(pillar.pillarDate());
            if (TimeUtils.geq(d, referenceDate) && TimeUtils.leq(d, maxDate)) {
                dates.put(d.serialNumber(), d);
            }
        }

        List<OisBootstrapResponse.CurveSample> samples = new ArrayList<>(dates.size());
        for (Date date : dates.values()) {
            MarketPoint point = sampleAt(curve, referenceDate, maxDate, date);
            samples.add(new OisBootstrapResponse.CurveSample(
                    QuantTypeMapper.toLocalDate(date),
                    point.yearFraction(),
                    point.zeroRate(),
                    point.forwardRate(),
                    point.discountFactor()));
        }
        return samples;
    }

    private MarketPoint sampleAt(PiecewiseYieldCurve curve, Date referenceDate, Date maxDate, Date date) {
        double yearFraction = CURVE_DAY_COUNTER.yearFraction(referenceDate, date);
        boolean onCurve = TimeUtils.leq(date, maxDate);
        double discountFactor = curve.discount(date, !onCurve);
        double zeroRate = curve.zeroRate(date, CURVE_DAY_COUNTER, ZERO_COMPOUNDING, RATE_FREQUENCY, !onCurve).rate();
        Date forwardEnd = date.add(FORWARD_TENOR);
        boolean extrapolateForward = TimeUtils.greater(forwardEnd, maxDate);
        double forwardRate = curve.forwardRate(
                date, FORWARD_TENOR, CURVE_DAY_COUNTER, FORWARD_COMPOUNDING, RATE_FREQUENCY, extrapolateForward)
                .rate();
        if (!Double.isFinite(discountFactor) || !Double.isFinite(zeroRate) || !Double.isFinite(forwardRate)) {
            throw new IllegalArgumentException(
                    "Non-finite curve value at " + QuantTypeMapper.toLocalDate(date));
        }
        return new MarketPoint(yearFraction, zeroRate, forwardRate, discountFactor);
    }

    private void validateRequest(OisBootstrapRequest request) {
        if (request.quotes() == null || request.quotes().size() < 2) {
            throw new IllegalArgumentException("at least two OIS quotes are required to bootstrap a curve");
        }
        // Resolve currency/index and interpolation early so 400s are clear before the guard runs.
        createIndex(request.currency(), request.overnightIndex());
        resolveInterpolation(request.interpolation());
        parseQuotes(request.quotes());
    }

    private List<ParsedQuote> parseQuotes(List<OisBootstrapRequest.Quote> quotes) {
        Map<String, ParsedQuote> unique = new LinkedHashMap<>();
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
            unique.put(label, new ParsedQuote(label, tenor, quote.rate()));
        }
        return new ArrayList<>(unique.values());
    }

    private ResolvedIndex createIndex(String currency, String overnightIndex) {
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

    private ResolvedIndex requireCurrency(String currency, String expected, String indexName, OvernightIndex index) {
        if (!expected.equals(currency)) {
            throw new IllegalArgumentException(indexName + " requires currency " + expected + ", not " + currency);
        }
        return new ResolvedIndex(expected, indexName, index);
    }

    private InterpolationChoice resolveInterpolation(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException(
                    "interpolation is required (LOG_LINEAR_DISCOUNT, CUBIC_SPLINE, or CONVEX_MONOTONE)");
        }
        return switch (code.trim().toUpperCase()) {
            case "LOG_LINEAR_DISCOUNT" -> new InterpolationChoice(
                    "LOG_LINEAR_DISCOUNT",
                    "PiecewiseYieldCurve<Discount, LogLinear>",
                    BootstrapTraits.Discount,
                    new LogLinear());
            case "CUBIC_SPLINE" -> new InterpolationChoice(
                    "CUBIC_SPLINE",
                    "PiecewiseYieldCurve<ZeroYield, Cubic(Spline, Hyman monotonic, natural boundaries)>",
                    BootstrapTraits.ZeroYield,
                    naturalCubicSpline());
            case "CONVEX_MONOTONE" -> new InterpolationChoice(
                    "CONVEX_MONOTONE",
                    "PiecewiseYieldCurve<ForwardRate, ConvexMonotone>",
                    BootstrapTraits.ForwardRate,
                    new ConvexMonotone());
            default -> throw new IllegalArgumentException(
                    "Unsupported interpolation: " + code
                            + " (expected LOG_LINEAR_DISCOUNT, CUBIC_SPLINE, or CONVEX_MONOTONE)");
        };
    }

    /**
     * Official interpolator of {@code SplineZeroConsistencyTest}: non-local spline,
     * Hyman monotonicity filter on, natural (second-derivative = 0) boundaries.
     */
    private static Cubic naturalCubicSpline() {
        return new Cubic(CubicInterpolation.DerivativeApprox.Spline, true,
                CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0,
                CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0);
    }

    private OisCurvePreset usdSofrPreset() {
        return preset(
                "usd-sofr",
                "USD SOFR OIS",
                "USD SOFR overnight index swap curve, 1M–30Y. " + DEMO_DISCLAIMER,
                "USD",
                "SOFR",
                new double[]{
                        0.0433, 0.0430, 0.0425, 0.0410, 0.0395, 0.0382, 0.0365, 0.0355,
                        0.0348, 0.0350, 0.0355, 0.0365, 0.0378, 0.0385, 0.0392, 0.0398,
                        0.0396, 0.0390
                });
    }

    private OisCurvePreset eurEstrPreset() {
        return preset(
                "eur-estr",
                "EUR ESTR OIS",
                "EUR ESTR overnight index swap curve, 1M–30Y. " + DEMO_DISCLAIMER,
                "EUR",
                "ESTR",
                new double[]{
                        0.0205, 0.0204, 0.0202, 0.0198, 0.0195, 0.0194, 0.0196, 0.0199,
                        0.0208, 0.0216, 0.0223, 0.0235, 0.0248, 0.0255, 0.0262, 0.0268,
                        0.0266, 0.0262
                });
    }

    private OisCurvePreset gbpSoniaPreset() {
        return preset(
                "gbp-sonia",
                "GBP SONIA OIS",
                "GBP SONIA overnight index swap curve, 1M–30Y. " + DEMO_DISCLAIMER,
                "GBP",
                "SONIA",
                new double[]{
                        0.0372, 0.0370, 0.0366, 0.0355, 0.0345, 0.0338, 0.0330, 0.0328,
                        0.0332, 0.0338, 0.0345, 0.0358, 0.0372, 0.0380, 0.0388, 0.0395,
                        0.0393, 0.0388
                });
    }

    private OisCurvePreset preset(
            String id,
            String name,
            String description,
            String currency,
            String overnightIndex,
            double[] rates) {
        if (rates.length != STANDARD_TENORS.length) {
            throw new IllegalStateException("preset " + id + " has the wrong number of tenors");
        }
        List<OisBootstrapRequest.Quote> quotes = new ArrayList<>(rates.length);
        for (int i = 0; i < rates.length; i++) {
            quotes.add(new OisBootstrapRequest.Quote(STANDARD_TENORS[i], rates[i]));
        }
        OisBootstrapRequest request = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                currency,
                overnightIndex,
                "LOG_LINEAR_DISCOUNT",
                DEFAULT_SETTLEMENT_DAYS,
                quotes);
        return new OisCurvePreset(id, name, description, currency, overnightIndex, request);
    }

    private record ResolvedIndex(String currency, String overnightIndex, OvernightIndex index) {
    }

    private record ParsedQuote(String tenorLabel, Period tenor, double rate) {
    }

    private record InterpolationChoice(
            String code, String traitLabel, BootstrapTraits traits, Interpolator interpolator) {
    }

    private record MarketPoint(double yearFraction, double zeroRate, double forwardRate, double discountFactor) {
    }
}
