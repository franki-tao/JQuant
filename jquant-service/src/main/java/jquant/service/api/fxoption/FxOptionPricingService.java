package jquant.service.api.fxoption;

import jquant.EuropeanExercise;
import jquant.EuropeanOption;
import jquant.Handle;
import jquant.Option;
import jquant.Quote;
import jquant.Settings;
import jquant.pricingengines.PlainVanillaPayoff;
import jquant.pricingengines.vanilla.AnalyticEuropeanEngine;
import jquant.processes.EulerDiscretization;
import jquant.processes.GarmanKohlagenProcess;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.fxoption.dto.FxOptionPreset;
import jquant.service.api.fxoption.dto.FxOptionRequest;
import jquant.service.api.fxoption.dto.FxOptionResponse;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.equityfx.BlackConstantVol;
import jquant.termstructures.volatility.equityfx.BlackVolTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual365Fixed;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * USD/EUR European FX option pricing via Garman–Kohlhagen.
 *
 * <p>Official process spelling is {@code GarmanKohlagenProcess} (one {@code h});
 * the product engine label is {@code GarmanKohlhagen}. Domestic TS = USD SOFR
 * session; foreign TS = EUR ESTR session. Spot and constant Black vol are
 * request-local {@link SimpleQuote}s — never {@code ExchangeRateManager}, never
 * {@link OisCurveCache#resolveUncached}.
 *
 * <p>Delivery date matches the FX Forward value date (spot T+2 + tenor,
 * Modified Following on the joint US SOFR / TARGET calendar). Expiry is two
 * business days before delivery on that calendar. Fair forward is the
 * cash-and-carry forward to delivery. The engine prices a European exercise
 * on expiry only; premium-settlement cashflows are out of scope for v1.
 *
 * <p>All QuantLib work runs inside {@link QuantExecutionGuard#execute}.
 */
@Service
public class FxOptionPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_PRESET_ID = "usd-eur-fx-option-3m-atm-call-demo";
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final String EUR_CURRENCY = "EUR";
    private static final String EUR_INDEX = "ESTR";
    private static final double DEFAULT_FX_SPOT = 1.10;
    private static final double DEFAULT_STRIKE = 1.10;
    private static final double DEFAULT_VOLATILITY = 0.10;
    private static final double DEFAULT_EUR_NOTIONAL = 1_000_000.0;
    private static final String DEFAULT_TENOR = "3M";
    private static final String FX_QUOTE_CONVENTION = "USD per EUR";
    private static final String BUY = "BUY";
    private static final String SELL = "SELL";
    private static final String CALL = "CALL";
    private static final String PUT = "PUT";
    private static final String ENGINE = "GarmanKohlhagen";
    private static final Set<String> CLOSED_TENORS =
            Set.of("1M", "2M", "3M", "6M", "9M", "1Y", "2Y");
    private static final String DEMO_DISCLAIMER =
            "FX spot, strike and implied vol are illustrative and not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public FxOptionPricingService(QuantExecutionGuard executionGuard,
                                  OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<FxOptionPreset> presets() {
        return List.of(atmSpotCallDemoPreset());
    }

    public FxOptionResponse analyze(FxOptionRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(FxOptionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an FX option request is required");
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

        String optionType = normalizeOptionType(request.optionType());
        String side = normalizeSide(request.side());

        if (request.fxSpot() == null) {
            throw new IllegalArgumentException("fxSpot is required (USD per EUR)");
        }
        double fxSpot = request.fxSpot();
        if (!Double.isFinite(fxSpot) || fxSpot <= 0.0) {
            throw new IllegalArgumentException(
                    "fxSpot must be a positive finite number");
        }

        if (request.strike() == null) {
            throw new IllegalArgumentException("strike is required (USD per EUR)");
        }
        double strike = request.strike();
        if (!Double.isFinite(strike) || strike <= 0.0) {
            throw new IllegalArgumentException(
                    "strike must be a positive finite number");
        }

        if (request.volatility() == null) {
            throw new IllegalArgumentException(
                    "volatility is required (absolute Black vol, e.g. 0.10)");
        }
        double volatility = request.volatility();
        if (!Double.isFinite(volatility) || volatility <= 0.0) {
            throw new IllegalArgumentException(
                    "volatility must be a positive finite number");
        }

        double eurNotional = request.eurNotional() == null
                ? DEFAULT_EUR_NOTIONAL : request.eurNotional();
        if (!Double.isFinite(eurNotional) || eurNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "eurNotional must be a positive finite number");
        }

        String fxQuoteConvention =
                normalizeFxQuoteConvention(request.fxQuoteConvention());

        String tenor = blankToNull(request.tenor());
        tenor = tenor == null ? DEFAULT_TENOR : tenor.toUpperCase();
        if (!CLOSED_TENORS.contains(tenor)) {
            throw new IllegalArgumentException(
                    "Unsupported tenor: " + tenor
                            + " (expected one of 1M, 2M, 3M, 6M, 9M, 1Y, 2Y)");
        }
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        Calendar jointCalendar = jointCalendar();
        LocalDate spotDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(evaluationDate),
                        2, TimeUnit.DAYS)),
                jointCalendar);
        LocalDate derivedDelivery = QuantTypeMapper.toLocalDate(
                jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(spotDate),
                        tenorPeriod,
                        BusinessDayConvention.MODIFIED_FOLLOWING));
        LocalDate derivedExpiry = QuantTypeMapper.toLocalDate(
                jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(derivedDelivery),
                        -2, TimeUnit.DAYS,
                        BusinessDayConvention.PRECEDING));

        LocalDate deliveryDate = derivedDelivery;
        if (request.deliveryDate() != null) {
            LocalDate supplied = request.deliveryDate();
            if (!supplied.equals(derivedDelivery)) {
                throw new IllegalArgumentException(
                        "deliveryDate " + supplied
                                + " must match the spot + tenor delivery date "
                                + derivedDelivery + " implied by tenor " + tenor);
            }
            deliveryDate = supplied;
        }

        LocalDate expiryDate = derivedExpiry;
        if (request.expiryDate() != null) {
            LocalDate supplied = request.expiryDate();
            if (!supplied.equals(derivedExpiry)) {
                throw new IllegalArgumentException(
                        "expiryDate " + supplied
                                + " must match the derived expiry date "
                                + derivedExpiry
                                + " (two business days before delivery "
                                + deliveryDate + ")");
            }
            expiryDate = supplied;
        }

        if (!expiryDate.isAfter(evaluationDate)) {
            throw new IllegalArgumentException(
                    "expiryDate " + expiryDate
                            + " must be strictly after the evaluationDate "
                            + evaluationDate);
        }
        if (!deliveryDate.isAfter(expiryDate)) {
            throw new IllegalArgumentException(
                    "deliveryDate " + deliveryDate
                            + " must be strictly after the expiryDate " + expiryDate);
        }

        return new Normalized(
                evaluationDate,
                usdRequest,
                eurRequest,
                optionType,
                side,
                tenor,
                spotDate,
                expiryDate,
                deliveryDate,
                eurNotional,
                fxSpot,
                strike,
                volatility,
                fxQuoteConvention);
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
                            + " must match the FX option evaluationDate "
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
        String convention = raw.trim();
        if (!FX_QUOTE_CONVENTION.equalsIgnoreCase(convention)
                && !"DOMESTIC_PER_FOREIGN".equalsIgnoreCase(
                        convention.replace('-', '_'))) {
            throw new IllegalArgumentException(
                    "Unsupported fxQuoteConvention: " + raw
                            + " (expected " + FX_QUOTE_CONVENTION + ")");
        }
        return FX_QUOTE_CONVENTION;
    }

    private static String normalizeOptionType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(
                    "optionType is required (CALL or PUT)");
        }
        return switch (raw.trim().toUpperCase()) {
            case CALL -> CALL;
            case PUT -> PUT;
            default -> throw new IllegalArgumentException(
                    "Unsupported optionType: " + raw + " (expected CALL or PUT)");
        };
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return BUY;
        }
        return switch (raw.trim().toUpperCase()) {
            case BUY -> BUY;
            case SELL -> SELL;
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected BUY or SELL of the option; "
                            + "BUY_EUR / SELL_EUR are not accepted)");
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

    private FxOptionResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve usd =
                    oisCurveCache.resolve(normalized.usdRequest());
            OisCurveCache.ResolvedCurve eur =
                    oisCurveCache.resolve(normalized.eurRequest());

            if (normalized.deliveryDate().isAfter(usd.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "deliveryDate " + normalized.deliveryDate()
                                + " is past the USD OIS curve end "
                                + usd.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }
            if (normalized.deliveryDate().isAfter(eur.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "deliveryDate " + normalized.deliveryDate()
                                + " is past the EUR OIS curve end "
                                + eur.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }
            if (normalized.expiryDate().isAfter(usd.summary().curveEnd())
                    || normalized.expiryDate().isAfter(eur.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "expiryDate " + normalized.expiryDate()
                                + " is past a discount curve end");
            }

            Date expiryDate =
                    QuantTypeMapper.toQuantDate(normalized.expiryDate());
            Date deliveryDate =
                    QuantTypeMapper.toQuantDate(normalized.deliveryDate());

            double sideSign = SELL.equals(normalized.side()) ? -1.0 : 1.0;
            double scale = sideSign * normalized.eurNotional();

            Priced base = priceOnce(
                    evaluationDate,
                    expiryDate,
                    deliveryDate,
                    usd.curve(),
                    eur.curve(),
                    normalized.fxSpot(),
                    normalized.volatility(),
                    normalized.strike(),
                    normalized.optionType(),
                    scale);

            // FX delta: freeze strike / vol / curves / notional / side; bump spot only.
            Priced bumpedSpot = priceOnce(
                    evaluationDate,
                    expiryDate,
                    deliveryDate,
                    usd.curve(),
                    eur.curve(),
                    RiskBumpHelpers.bumpedFxSpot(normalized.fxSpot()),
                    normalized.volatility(),
                    normalized.strike(),
                    normalized.optionType(),
                    scale);
            double fxDeltaUsd = bumpedSpot.npvUsd() - base.npvUsd();

            // IR01 USD / EUR: freeze spot, vol, strike, dates, notional, side.
            YieldTermStructure usdBumped =
                    RiskBumpHelpers.zeroSpreaded(usd.curve(), RiskBumpHelpers.BP);
            Priced bumpedUsd = priceOnce(
                    evaluationDate,
                    expiryDate,
                    deliveryDate,
                    usdBumped,
                    eur.curve(),
                    normalized.fxSpot(),
                    normalized.volatility(),
                    normalized.strike(),
                    normalized.optionType(),
                    scale);
            double ir01Usd = bumpedUsd.npvUsd() - base.npvUsd();

            YieldTermStructure eurBumped =
                    RiskBumpHelpers.zeroSpreaded(eur.curve(), RiskBumpHelpers.BP);
            Priced bumpedEur = priceOnce(
                    evaluationDate,
                    expiryDate,
                    deliveryDate,
                    usd.curve(),
                    eurBumped,
                    normalized.fxSpot(),
                    normalized.volatility(),
                    normalized.strike(),
                    normalized.optionType(),
                    scale);
            double ir01Eur = bumpedEur.npvUsd() - base.npvUsd();

            double moneyness = base.fairForward() / normalized.strike();

            return new FxOptionResponse(
                    normalized.evaluationDate(),
                    normalized.optionType(),
                    normalized.side(),
                    sideLabel(normalized.side(), normalized.optionType()),
                    normalized.eurNotional(),
                    normalized.eurNotional() * normalized.fxSpot(),
                    normalized.spotDate(),
                    normalized.expiryDate(),
                    normalized.deliveryDate(),
                    normalized.tenor(),
                    normalized.fxSpot(),
                    normalized.strike(),
                    normalized.volatility(),
                    normalized.fxQuoteConvention(),
                    base.fairForward(),
                    moneyness,
                    base.npvUsd(),
                    base.unitPremiumUsd(),
                    base.delta(),
                    base.unitDelta(),
                    base.gamma(),
                    base.vega(),
                    base.theta(),
                    base.rhoUsd(),
                    base.rhoEur(),
                    fxDeltaUsd,
                    ir01Usd,
                    ir01Eur,
                    ENGINE,
                    provenance(usd),
                    provenance(eur),
                    new FxOptionResponse.FxProvenance(
                            "USD/EUR",
                            "USD per EUR",
                            normalized.fxSpot(),
                            normalized.fxQuoteConvention(),
                            normalized.spotDate(),
                            normalized.expiryDate(),
                            normalized.deliveryDate()),
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    DEMO_DISCLAIMER);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "FX option pricing failed: " + ex.getMessage(), ex);
        }
    }

    /** Shared with the portfolio pricer. The option exercises on expiry. */
    public static EuropeanOption europeanOption(Date evaluationDate, Date expiryDate,
                                                YieldTermStructure usdCurve, YieldTermStructure eurCurve,
                                                double fxSpot, double volatility, double strike, Option.Type type) {
        SimpleQuote spotQuote = new SimpleQuote(fxSpot);
        SimpleQuote volQuote = new SimpleQuote(volatility);
        BlackVolTermStructure volTS = new BlackConstantVol(
                evaluationDate,
                new NullCalendar(),
                new Handle<>(volQuote, true),
                new Actual365Fixed());

        GarmanKohlagenProcess process = new GarmanKohlagenProcess(
                new Handle<>(spotQuote, true),
                new Handle<>(eurCurve, true),
                new Handle<>(usdCurve, true),
                new Handle<>(volTS, true),
                new EulerDiscretization(),
                false);

        PlainVanillaPayoff payoff = new PlainVanillaPayoff(type, strike);
        EuropeanExercise exercise = new EuropeanExercise(expiryDate);
        EuropeanOption option = new EuropeanOption(payoff, exercise);
        option.setPricingEngine(new AnalyticEuropeanEngine(process));
        return option;
    }

    private static Priced priceOnce(
            Date evaluationDate,
            Date expiryDate,
            Date deliveryDate,
            YieldTermStructure usdCurve,
            YieldTermStructure eurCurve,
            double fxSpot,
            double volatility,
            double strike,
            String optionType,
            double scale) {
        EuropeanOption option = europeanOption(evaluationDate, expiryDate, usdCurve, eurCurve,
                fxSpot, volatility, strike, CALL.equals(optionType) ? Option.Type.Call : Option.Type.Put);
        double unitNpv = finite(option.NPV(), "FX option unit NPV");
        double unitDelta = finite(option.delta(), "FX option unit delta");
        double unitGamma = finite(option.gamma(), "FX option unit gamma");
        double unitVega = finite(option.vega(), "FX option unit vega");
        double unitTheta = finite(option.theta(), "FX option unit theta");
        double unitRhoUsd = finite(option.rho(), "FX option unit rhoUsd");
        double unitRhoEur = finite(option.dividendRho(), "FX option unit rhoEur");

        double dfEur = finite(
                eurCurve.discount(deliveryDate), "EUR delivery discount factor");
        double dfUsd = finite(
                usdCurve.discount(deliveryDate), "USD delivery discount factor");
        double fairForward = finite(
                fxSpot * dfEur / dfUsd, "fair FX forward to delivery");

        return new Priced(
                scale * unitNpv,
                unitNpv,
                scale * unitDelta,
                unitDelta,
                scale * unitGamma,
                scale * unitVega,
                scale * unitTheta,
                scale * unitRhoUsd,
                scale * unitRhoEur,
                fairForward);
    }

    private static FxOptionResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new FxOptionResponse.CurveProvenance(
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

    private static String sideLabel(String side, String optionType) {
        String verb = BUY.equals(side) ? "Buy" : "Sell";
        String kind = CALL.equals(optionType) ? "call" : "put";
        return verb + " " + kind;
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

    private static FxOptionPreset atmSpotCallDemoPreset() {
        OisBootstrapRequest usdCurve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                USD_CURRENCY,
                USD_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                usdSofrDemoQuotes());
        OisBootstrapRequest eurCurve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                EUR_CURRENCY,
                EUR_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                eurEstrDemoQuotes());
        FxOptionRequest request = new FxOptionRequest(
                DEMO_EVALUATION_DATE,
                usdCurve,
                eurCurve,
                CALL,
                BUY,
                DEFAULT_TENOR,
                null,
                null,
                DEFAULT_EUR_NOTIONAL,
                DEFAULT_FX_SPOT,
                DEFAULT_STRIKE,
                DEFAULT_VOLATILITY,
                FX_QUOTE_CONVENTION);
        return new FxOptionPreset(
                DEMO_PRESET_ID,
                "USD/EUR 3M ATM-spot call demo",
                String.format(
                        "Demo USD/EUR European call at ATM-spot FX %.2f USD per EUR "
                                + "(strike = spot), vol %.0f%%, EUR notional %,.0f. "
                                + "The preset payload embeds demo USD SOFR and EUR ESTR "
                                + "OIS curves for API/Swagger clients; the workbench "
                                + "attaches both session curves from Yield Curves and "
                                + "never pastes preset pillars. %s Attach the USD SOFR "
                                + "and EUR ESTR session curves before analyzing.",
                        DEFAULT_FX_SPOT,
                        DEFAULT_VOLATILITY * 100.0,
                        DEFAULT_EUR_NOTIONAL,
                        DEMO_DISCLAIMER),
                USD_CURRENCY,
                USD_INDEX,
                EUR_CURRENCY,
                EUR_INDEX,
                request);
    }

    private static List<OisBootstrapRequest.Quote> usdSofrDemoQuotes() {
        double[] rates = {
                0.0433, 0.0430, 0.0425, 0.0410, 0.0395, 0.0382, 0.0365, 0.0355,
                0.0348, 0.0350, 0.0355, 0.0365, 0.0378, 0.0385, 0.0392, 0.0398,
                0.0396, 0.0390
        };
        return quotesFromRates(rates);
    }

    private static List<OisBootstrapRequest.Quote> eurEstrDemoQuotes() {
        double[] rates = {
                0.0205, 0.0204, 0.0202, 0.0198, 0.0195, 0.0194, 0.0196, 0.0199,
                0.0208, 0.0216, 0.0223, 0.0235, 0.0248, 0.0255, 0.0262, 0.0268,
                0.0266, 0.0262
        };
        return quotesFromRates(rates);
    }

    private static List<OisBootstrapRequest.Quote> quotesFromRates(double[] rates) {
        List<OisBootstrapRequest.Quote> quotes =
                new ArrayList<>(OisCurveFactory.STANDARD_TENORS.length);
        for (int i = 0; i < rates.length; i++) {
            quotes.add(new OisBootstrapRequest.Quote(
                    OisCurveFactory.STANDARD_TENORS[i], rates[i]));
        }
        return quotes;
    }

    // ------------------------------------------------------------------
    // Internal shapes
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest usdRequest,
            OisBootstrapRequest eurRequest,
            String optionType,
            String side,
            String tenor,
            LocalDate spotDate,
            LocalDate expiryDate,
            LocalDate deliveryDate,
            double eurNotional,
            double fxSpot,
            double strike,
            double volatility,
            String fxQuoteConvention) {
    }

    private record Priced(
            double npvUsd,
            double unitPremiumUsd,
            double delta,
            double unitDelta,
            double gamma,
            double vega,
            double theta,
            double rhoUsd,
            double rhoEur,
            double fairForward) {
    }
}
