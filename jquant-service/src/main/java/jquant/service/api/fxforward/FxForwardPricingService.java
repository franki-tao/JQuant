package jquant.service.api.fxforward;

import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.indexes.Currencies;
import jquant.instruments.FxForward;
import jquant.pricingengines.forward.DiscountingFxForwardEngine;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.api.fxforward.dto.FxForwardPreset;
import jquant.service.api.fxforward.dto.FxForwardRequest;
import jquant.service.api.fxforward.dto.FxForwardResponse;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Outright USD/EUR FX forward pricing.
 *
 * <p>The official instrument mapping is fixed: source = EUR, target = USD.
 * Official {@code spotFx}, {@code forwardRate} and {@code fairForwardRate} are
 * therefore already USD per EUR and must not be inverted. The official
 * source-currency NPV is in EUR; the book NPV reported here is the official
 * target-currency NPV in USD.
 *
 * <p>The USD curve is locked to USD + SOFR and the EUR curve to EUR + ESTR.
 * The preset may embed a demo EUR ESTR OIS curve; the workbench attaches the EUR ESTR session. Not a cross-currency
 * implied discount curve. Both curves are read through
 * {@link OisCurveCache#resolve}; no new cache is introduced and
 * {@code resolveUncached} is never called. The spot quote is a request-local
 * {@link SimpleQuote}; no {@code ExchangeRateManager} state is read or
 * written.
 *
 * <p>The spot date is T+2 on the joint US SOFR / TARGET calendar. The value
 * date is spot + tenor, adjusted Modified Following on the same calendar.
 * Calendar normalization happens before the isolated Settings scope is
 * opened; curve-end validation and all QuantLib work happen inside
 * {@link QuantExecutionGuard#execute}.
 */
@Service
public class FxForwardPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_PRESET_ID = "usd-eur-fx-forward-demo";
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final String EUR_CURRENCY = "EUR";
    private static final String EUR_INDEX = "ESTR";
    private static final double DEFAULT_FX_SPOT = 1.10;
    private static final double DEFAULT_CONTRACTED_FORWARD = 1.10;
    private static final double DEFAULT_USD_NOTIONAL = 10_000_000.0;
    private static final String DEFAULT_TENOR = "3M";
    private static final String FX_QUOTE_CONVENTION = "DOMESTIC_PER_FOREIGN";
    private static final String BUY_EUR = "BUY_EUR";
    private static final String SELL_EUR = "SELL_EUR";
    private static final String DEMO_DISCLAIMER =
            "FX spot, contracted and fair forwards, and forward points are illustrative and "
                    + "not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public FxForwardPricingService(QuantExecutionGuard executionGuard,
                                   OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<FxForwardPreset> presets() {
        return List.of(demoPreset());
    }

    public FxForwardResponse analyze(FxForwardRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(FxForwardRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an FX forward request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest usdRequest = normalizeCurveRequest(
                request.usdCurve(), evaluationDate, "usdCurve",
                USD_CURRENCY, USD_INDEX);
        OisBootstrapRequest eurRequest = normalizeCurveRequest(
                request.eurCurve(), evaluationDate, "eurCurve",
                EUR_CURRENCY, EUR_INDEX);

        if (request.fxSpot() == null) {
            throw new IllegalArgumentException(
                    "fxSpot is required (USD per EUR)");
        }
        double fxSpot = request.fxSpot();
        if (!Double.isFinite(fxSpot) || fxSpot <= 0.0) {
            throw new IllegalArgumentException(
                    "fxSpot must be a positive finite number");
        }
        String fxQuoteConvention =
                normalizeFxQuoteConvention(request.fxQuoteConvention());
        String side = normalizeSide(request.side());

        double usdNotional = request.usdNotional() == null
                ? DEFAULT_USD_NOTIONAL : request.usdNotional();
        if (!Double.isFinite(usdNotional) || usdNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "usdNotional must be a positive finite number");
        }

        if (request.contractedForward() == null) {
            throw new IllegalArgumentException(
                    "contractedForward is required (USD per EUR)");
        }
        double contractedForward = request.contractedForward();
        if (!Double.isFinite(contractedForward) || contractedForward <= 0.0) {
            throw new IllegalArgumentException(
                    "contractedForward must be a positive finite number");
        }

        double eurNotional = request.eurNotional() == null
                ? usdNotional / contractedForward : request.eurNotional();
        if (!Double.isFinite(eurNotional) || eurNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "eurNotional must be a positive finite number");
        }

        String tenor = blankToNull(request.tenor());
        tenor = tenor == null ? DEFAULT_TENOR : tenor.toUpperCase();
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        Calendar jointCalendar = jointCalendar();
        LocalDate spotDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(evaluationDate),
                        2, TimeUnit.DAYS)),
                jointCalendar);
        LocalDate tenorValueDate = QuantTypeMapper.toLocalDate(
                jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(spotDate),
                        tenorPeriod,
                        BusinessDayConvention.MODIFIED_FOLLOWING));

        LocalDate valueDate = tenorValueDate;
        if (request.valueDate() != null) {
            LocalDate supplied = request.valueDate();
            if (supplied.isBefore(evaluationDate)) {
                throw new IllegalArgumentException(
                        "valueDate " + supplied
                                + " must not be before the evaluationDate "
                                + evaluationDate);
            }
            if (!supplied.isAfter(spotDate)) {
                throw new IllegalArgumentException(
                        "valueDate " + supplied
                                + " must be strictly after the rolled spot date "
                                + spotDate + "; ON/TN and backwards tickets are not supported");
            }
            if (!supplied.equals(tenorValueDate)) {
                throw new IllegalArgumentException(
                        "valueDate " + supplied
                                + " must match the spot + tenor value date "
                                + tenorValueDate + " implied by tenor " + tenor);
            }
            valueDate = supplied;
        }
        if (!valueDate.isAfter(spotDate)) {
            throw new IllegalArgumentException(
                    "valueDate " + valueDate
                            + " must be strictly after the rolled spot date " + spotDate);
        }

        return new Normalized(
                evaluationDate,
                usdRequest,
                eurRequest,
                fxSpot,
                fxQuoteConvention,
                side,
                usdNotional,
                eurNotional,
                contractedForward,
                spotDate,
                valueDate,
                tenor);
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
                            + " must match the FX forward evaluationDate "
                            + evaluationDate);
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
                    field + " must be " + expectedCurrency + " + "
                            + expectedOvernightIndex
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
                            + " (expected " + FX_QUOTE_CONVENTION + ", USD per EUR)");
        }
        return FX_QUOTE_CONVENTION;
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return BUY_EUR;
        }
        return switch (raw.trim().toUpperCase()) {
            case BUY_EUR -> BUY_EUR;
            case SELL_EUR -> SELL_EUR;
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected BUY_EUR or SELL_EUR; raw BUY/SELL, "
                            + "PAYER/RECEIVER and paySourceCurrency aliases are not accepted)");
        };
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

    private FxForwardResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve usd =
                    oisCurveCache.resolve(normalized.usdRequest());
            OisCurveCache.ResolvedCurve eur =
                    oisCurveCache.resolve(normalized.eurRequest());

            if (normalized.valueDate().isAfter(usd.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "valueDate " + normalized.valueDate()
                                + " is past the USD OIS curve end "
                                + usd.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }
            if (normalized.valueDate().isAfter(eur.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "valueDate " + normalized.valueDate()
                                + " is past the EUR OIS curve end "
                                + eur.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }

            Handle<YieldTermStructure> eurHandle =
                    new Handle<>(eur.curve(), true);
            Handle<YieldTermStructure> usdHandle =
                    new Handle<>(usd.curve(), true);
            Handle<Quote> spotHandle =
                    new Handle<>(new SimpleQuote(normalized.fxSpot()), true);

            Date valueDate =
                    QuantTypeMapper.toQuantDate(normalized.valueDate());
            boolean paySourceCurrency = SELL_EUR.equals(normalized.side());

            FxForward forward = new FxForward(
                    normalized.eurNotional(), Currencies.eur(),
                    normalized.usdNotional(), Currencies.usd(),
                    valueDate,
                    paySourceCurrency,
                    OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                    jointCalendar());
            forward.setPricingEngine(
                    new DiscountingFxForwardEngine(eurHandle, usdHandle, spotHandle));

            double npvUsd = finite(
                    forward.npvTargetCurrency(), "FX forward NPV in USD");
            double npvEur = finite(
                    forward.npvSourceCurrency(), "FX forward NPV in EUR");
            double fairForward = finite(
                    forward.fairForwardRate(), "fair FX forward rate");
            double contractedForward = finite(
                    forward.forwardRate(), "contracted FX forward rate");
            double forwardPoints =
                    (fairForward - normalized.fxSpot()) * 10_000.0;

            // DON-82 FX delta: freeze contracted notionals; bump request-local spot only.
            Handle<Quote> bumpedSpotHandle = new Handle<>(
                    new SimpleQuote(RiskBumpHelpers.bumpedFxSpot(normalized.fxSpot())), true);
            FxForward bumped = new FxForward(
                    normalized.eurNotional(), Currencies.eur(),
                    normalized.usdNotional(), Currencies.usd(),
                    valueDate,
                    paySourceCurrency,
                    OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                    jointCalendar());
            bumped.setPricingEngine(
                    new DiscountingFxForwardEngine(eurHandle, usdHandle, bumpedSpotHandle));
            double fxDeltaUsd = finite(
                    bumped.npvTargetCurrency(), "FX forward bumped NPV in USD") - npvUsd;

            List<FxForwardResponse.DeliveryRow> deliveries = deliveries(
                    normalized, eur.curve(), usd.curve(), valueDate);

            return new FxForwardResponse(
                    normalized.evaluationDate(),
                    normalized.side(),
                    sideLabel(normalized.side()),
                    normalized.usdNotional(),
                    normalized.eurNotional(),
                    normalized.spotDate(),
                    normalized.valueDate(),
                    normalized.tenor(),
                    normalized.fxSpot(),
                    normalized.fxQuoteConvention(),
                    contractedForward,
                    fairForward,
                    forwardPoints,
                    usd.summary().currency(),
                    eur.summary().currency(),
                    npvUsd,
                    npvEur,
                    "Discounting",
                    provenance(usd),
                    provenance(eur),
                    new FxForwardResponse.FxProvenance(
                            EUR_CURRENCY,
                            USD_CURRENCY,
                            "USD per EUR",
                            normalized.fxSpot(),
                            normalized.fxQuoteConvention(),
                            normalized.spotDate(),
                            normalized.valueDate()),
                    deliveries,
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    fxDeltaUsd);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "FX forward pricing failed: " + ex.getMessage(), ex);
        }
    }

    private static List<FxForwardResponse.DeliveryRow> deliveries(
            Normalized normalized, YieldTermStructure eurCurve,
            YieldTermStructure usdCurve, Date valueDate) {
        boolean buyEur = BUY_EUR.equals(normalized.side());
        double eurDiscount = finite(
                eurCurve.discount(valueDate), "EUR delivery discount factor");
        double usdDiscount = finite(
                usdCurve.discount(valueDate), "USD delivery discount factor");
        double eurPresentValue = normalized.eurNotional() * eurDiscount;
        double usdPresentValue = normalized.usdNotional() * usdDiscount;

        List<FxForwardResponse.DeliveryRow> rows = new ArrayList<>(2);
        rows.add(new FxForwardResponse.DeliveryRow(
                1,
                EUR_CURRENCY,
                buyEur ? "RECEIVE" : "PAY",
                normalized.eurNotional(),
                normalized.valueDate(),
                eurDiscount,
                eurPresentValue,
                eurPresentValue * normalized.fxSpot()));
        rows.add(new FxForwardResponse.DeliveryRow(
                2,
                USD_CURRENCY,
                buyEur ? "PAY" : "RECEIVE",
                normalized.usdNotional(),
                normalized.valueDate(),
                usdDiscount,
                usdPresentValue,
                usdPresentValue));
        return rows;
    }

    private static FxForwardResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new FxForwardResponse.CurveProvenance(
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

    private static String sideLabel(String side) {
        return BUY_EUR.equals(side)
                ? "Buy EUR / sell USD"
                : "Sell EUR / buy USD";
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

    private static FxForwardPreset demoPreset() {
        OisBootstrapRequest eurCurve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                EUR_CURRENCY,
                EUR_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                eurEstrDemoQuotes());
        FxForwardRequest request = new FxForwardRequest(
                DEMO_EVALUATION_DATE,
                null,
                eurCurve,
                DEFAULT_FX_SPOT,
                FX_QUOTE_CONVENTION,
                BUY_EUR,
                DEFAULT_USD_NOTIONAL,
                null,
                DEFAULT_TENOR,
                null,
                DEFAULT_CONTRACTED_FORWARD);
        return new FxForwardPreset(
                DEMO_PRESET_ID,
                "USD/EUR 3M FX forward demo",
                String.format(
                        "Demo USD/EUR outright FX forward at FX %.2f USD per EUR and "
                                + "contracted outright %.2f. The preset payload embeds a demo "
                                + "EUR ESTR OIS curve for API/Swagger clients; the workbench "
                                + "attaches the EUR ESTR session curve from Yield Curves, not "
                                + "a cross-currency implied discount curve. %s Attach the USD "
                                + "SOFR and EUR ESTR session curves before analyzing.",
                        DEFAULT_FX_SPOT,
                        DEFAULT_CONTRACTED_FORWARD,
                        DEMO_DISCLAIMER),
                USD_CURRENCY,
                USD_INDEX,
                EUR_CURRENCY,
                EUR_INDEX,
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
            OisBootstrapRequest usdRequest,
            OisBootstrapRequest eurRequest,
            double fxSpot,
            String fxQuoteConvention,
            String side,
            double usdNotional,
            double eurNotional,
            double contractedForward,
            LocalDate spotDate,
            LocalDate valueDate,
            String tenor) {
    }
}
