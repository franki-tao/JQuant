package jquant.service.api.fxswap;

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
import jquant.service.api.fxswap.dto.FxSwapPreset;
import jquant.service.api.fxswap.dto.FxSwapRequest;
import jquant.service.api.fxswap.dto.FxSwapResponse;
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
 * Spot-starting USD/EUR FX swap pricing.
 *
 * <p>The ticket is two official {@link FxForward} instruments: a near leg at
 * the rolled T+2 spot date and a far leg at spot + far tenor, with opposite
 * sides and the same EUR source notional. Each leg is priced with the official
 * {@link DiscountingFxForwardEngine}; the book NPV is the sum of the two legs'
 * official target-currency (USD) NPVs. {@code FxSwapRateHelper} is not used as
 * the ticket pricer.
 *
 * <p>The official instrument mapping is fixed: source = EUR, target = USD.
 * Official spot, outright and fair rates are therefore already USD per EUR and
 * must not be inverted. The official source-currency NPV is in EUR.
 *
 * <p>The USD curve is locked to USD + SOFR and the EUR curve to EUR + ESTR.
 * The preset may embed a demo EUR ESTR OIS curve; the workbench attaches the EUR ESTR session. Not a cross-currency
 * implied discount curve. Both curves are read through
 * {@link OisCurveCache#resolve}; no new cache is introduced and
 * {@code resolveUncached} is never called. The spot quote is a request-local
 * {@link SimpleQuote}; no {@code ExchangeRateManager} state is read or written.
 *
 * <p>The spot date is T+2 on the joint US SOFR / TARGET calendar. Near = spot.
 * Far = spot + far tenor, adjusted Modified Following on the same calendar.
 * Calendar normalization happens before the isolated Settings scope is opened;
 * curve-end validation and all QuantLib work happen inside
 * {@link QuantExecutionGuard#execute}.
 */
@Service
public class FxSwapPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_PRESET_ID = "usd-eur-fx-swap-demo";
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final String EUR_CURRENCY = "EUR";
    private static final String EUR_INDEX = "ESTR";
    private static final double DEFAULT_FX_SPOT = 1.10;
    private static final double DEFAULT_NEAR_OUTRIGHT = 1.10;
    private static final double DEFAULT_FAR_POINTS = 0.0;
    private static final double DEFAULT_EUR_NOTIONAL = 10_000_000.0;
    private static final String DEFAULT_FAR_TENOR = "3M";
    private static final List<String> FAR_TENORS =
            List.of("1W", "1M", "2M", "3M", "6M", "9M", "1Y", "2Y");
    private static final String FX_QUOTE_CONVENTION = "DOMESTIC_PER_FOREIGN";
    private static final String BUY_NEAR_SELL_FAR = "BUY_EUR_NEAR_SELL_EUR_FAR";
    private static final String SELL_NEAR_BUY_FAR = "SELL_EUR_NEAR_BUY_EUR_FAR";
    private static final String ENGINE = "Discounting " + (char) 0x00D7 + " 2";
    private static final String DEMO_DISCLAIMER =
            "Demo pricing only: FX spot, swap points and outrights are illustrative and not live "
                    + "market data. The preset payload embeds a demo EUR ESTR OIS curve for "
                    + "API/Swagger clients; the workbench attaches the EUR ESTR session curve "
                    + "from Yield Curves, not a cross-currency implied discount curve. This "
                    + "ticket is priced as two official FxForward instruments (near + far), not "
                    + "FxSwapRateHelper.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public FxSwapPricingService(QuantExecutionGuard executionGuard,
                                OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<FxSwapPreset> presets() {
        return List.of(demoPreset());
    }

    public FxSwapResponse analyze(FxSwapRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(FxSwapRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an FX swap request is required");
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

        double eurNotional = request.eurNotional() == null
                ? DEFAULT_EUR_NOTIONAL : request.eurNotional();
        if (!Double.isFinite(eurNotional) || eurNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "eurNotional must be a positive finite number");
        }

        if (request.nearOutright() == null) {
            throw new IllegalArgumentException(
                    "nearOutright is required (USD per EUR)");
        }
        double nearOutright = request.nearOutright();
        if (!Double.isFinite(nearOutright) || nearOutright <= 0.0) {
            throw new IllegalArgumentException(
                    "nearOutright must be a positive finite number");
        }

        String farTenor = blankToNull(request.farTenor());
        farTenor = farTenor == null
                ? DEFAULT_FAR_TENOR : farTenor.trim().toUpperCase();
        if (!FAR_TENORS.contains(farTenor)) {
            throw new IllegalArgumentException(
                    "Unsupported farTenor: " + request.farTenor()
                            + " (expected one of " + String.join(", ", FAR_TENORS)
                            + "; ON/TN/SN and forward-starting near tickets are not supported)");
        }
        Period farPeriod = QuantTypeMapper.toPeriod(farTenor);

        double farOutright;
        double farPoints;
        if (request.farOutright() != null) {
            farOutright = request.farOutright();
            if (!Double.isFinite(farOutright) || farOutright <= 0.0) {
                throw new IllegalArgumentException(
                        "farOutright must be a positive finite number");
            }
            farPoints = (farOutright - nearOutright) * 10_000.0;
        } else {
            farPoints = request.farPoints() == null
                    ? DEFAULT_FAR_POINTS : request.farPoints();
            if (!Double.isFinite(farPoints)) {
                throw new IllegalArgumentException(
                        "farPoints must be a finite number");
            }
            farOutright = nearOutright + farPoints / 10_000.0;
            if (!Double.isFinite(farOutright) || farOutright <= 0.0) {
                throw new IllegalArgumentException(
                        "farPoints " + farPoints
                                + " imply a non-positive far outright "
                                + farOutright + "; provide positive far points or an "
                                + "explicit positive farOutright");
            }
        }

        Calendar jointCalendar = jointCalendar();
        LocalDate spotDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(evaluationDate),
                        2, TimeUnit.DAYS)),
                jointCalendar);
        LocalDate nearDate = spotDate;
        LocalDate farDate = QuantTypeMapper.toLocalDate(
                jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(spotDate),
                        farPeriod,
                        BusinessDayConvention.MODIFIED_FOLLOWING));
        if (!farDate.isAfter(nearDate)) {
            throw new IllegalArgumentException(
                    "farDate " + farDate + " must be strictly after the near date "
                            + nearDate + " for a spot-starting FX swap");
        }

        return new Normalized(
                evaluationDate,
                usdRequest,
                eurRequest,
                fxSpot,
                fxQuoteConvention,
                side,
                eurNotional,
                nearOutright,
                farOutright,
                spotDate,
                nearDate,
                farDate,
                farTenor);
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
                            + " must match the FX swap evaluationDate "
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
            return BUY_NEAR_SELL_FAR;
        }
        return switch (raw.trim().toUpperCase()) {
            case BUY_NEAR_SELL_FAR -> BUY_NEAR_SELL_FAR;
            case SELL_NEAR_BUY_FAR -> SELL_NEAR_BUY_FAR;
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected " + BUY_NEAR_SELL_FAR + " or "
                            + SELL_NEAR_BUY_FAR + "; raw BUY/SELL, PAYER/RECEIVER and "
                            + "paySourceCurrency aliases are not accepted)");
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

    private FxSwapResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve usd =
                    oisCurveCache.resolve(normalized.usdRequest());
            OisCurveCache.ResolvedCurve eur =
                    oisCurveCache.resolve(normalized.eurRequest());

            validateNotPastCurveEnd(
                    normalized.nearDate(), usd.summary().curveEnd(), "nearDate", "USD");
            validateNotPastCurveEnd(
                    normalized.nearDate(), eur.summary().curveEnd(), "nearDate", "EUR");
            validateNotPastCurveEnd(
                    normalized.farDate(), usd.summary().curveEnd(), "farDate", "USD");
            validateNotPastCurveEnd(
                    normalized.farDate(), eur.summary().curveEnd(), "farDate", "EUR");

            Handle<YieldTermStructure> eurHandle =
                    new Handle<>(eur.curve(), true);
            Handle<YieldTermStructure> usdHandle =
                    new Handle<>(usd.curve(), true);
            Handle<Quote> spotHandle =
                    new Handle<>(new SimpleQuote(normalized.fxSpot()), true);

            Date nearDate =
                    QuantTypeMapper.toQuantDate(normalized.nearDate());
            Date farDate =
                    QuantTypeMapper.toQuantDate(normalized.farDate());
            boolean paySourceNear = SELL_NEAR_BUY_FAR.equals(normalized.side());
            boolean paySourceFar = !paySourceNear;

            double nearUsdNotional =
                    normalized.eurNotional() * normalized.nearOutright();
            double farUsdNotional =
                    normalized.eurNotional() * normalized.farOutright();

            FxForward nearLeg = fxForward(
                    normalized.eurNotional(), nearUsdNotional, nearDate,
                    paySourceNear, eurHandle, usdHandle, spotHandle);
            FxForward farLeg = fxForward(
                    normalized.eurNotional(), farUsdNotional, farDate,
                    paySourceFar, eurHandle, usdHandle, spotHandle);

            double nearPvUsd = finite(
                    nearLeg.npvTargetCurrency(), "near leg NPV in USD");
            double farPvUsd = finite(
                    farLeg.npvTargetCurrency(), "far leg NPV in USD");
            double nearPvEur = finite(
                    nearLeg.npvSourceCurrency(), "near leg NPV in EUR");
            double farPvEur = finite(
                    farLeg.npvSourceCurrency(), "far leg NPV in EUR");
            double npvUsd = nearPvUsd + farPvUsd;
            double npvEur = nearPvEur + farPvEur;
            finite(npvUsd, "FX swap NPV in USD");
            finite(npvEur, "FX swap NPV in EUR");

            // DON-82 FX delta: freeze contracted outrights/notionals; bump spot only.
            Handle<Quote> bumpedSpotHandle = new Handle<>(
                    new SimpleQuote(RiskBumpHelpers.bumpedFxSpot(normalized.fxSpot())), true);
            FxForward bumpedNear = fxForward(
                    normalized.eurNotional(), nearUsdNotional, nearDate,
                    paySourceNear, eurHandle, usdHandle, bumpedSpotHandle);
            FxForward bumpedFar = fxForward(
                    normalized.eurNotional(), farUsdNotional, farDate,
                    paySourceFar, eurHandle, usdHandle, bumpedSpotHandle);
            double bumpedNpvUsd = finite(
                    bumpedNear.npvTargetCurrency(), "bumped near NPV USD")
                    + finite(bumpedFar.npvTargetCurrency(), "bumped far NPV USD");
            double fxDeltaUsd = bumpedNpvUsd - npvUsd;

            double contractedNearOutright = finite(
                    nearLeg.forwardRate(), "contracted near outright");
            double contractedFarOutright = finite(
                    farLeg.forwardRate(), "contracted far outright");
            double contractedSwapPoints =
                    (contractedFarOutright - contractedNearOutright) * 10_000.0;

            double fairNearOutright = finite(
                    nearLeg.fairForwardRate(), "fair near outright");
            double fairFarOutright = finite(
                    farLeg.fairForwardRate(), "fair far outright");
            double fairSwapPoints =
                    (fairFarOutright - fairNearOutright) * 10_000.0;

            List<FxSwapResponse.DeliveryRow> deliveries = deliveries(
                    normalized, nearDate, farDate, nearUsdNotional,
                    farUsdNotional, paySourceNear, eur.curve(), usd.curve());

            return new FxSwapResponse(
                    normalized.evaluationDate(),
                    normalized.side(),
                    sideLabel(normalized.side()),
                    normalized.eurNotional(),
                    nearUsdNotional,
                    farUsdNotional,
                    normalized.spotDate(),
                    normalized.nearDate(),
                    normalized.farDate(),
                    normalized.farTenor(),
                    normalized.fxSpot(),
                    normalized.fxQuoteConvention(),
                    contractedNearOutright,
                    contractedFarOutright,
                    contractedSwapPoints,
                    fairNearOutright,
                    fairFarOutright,
                    fairSwapPoints,
                    usd.summary().currency(),
                    eur.summary().currency(),
                    npvUsd,
                    npvEur,
                    nearPvUsd,
                    farPvUsd,
                    nearPvEur,
                    farPvEur,
                    ENGINE,
                    provenance(usd),
                    provenance(eur),
                    new FxSwapResponse.FxProvenance(
                            EUR_CURRENCY,
                            USD_CURRENCY,
                            "USD per EUR",
                            normalized.fxSpot(),
                            normalized.fxQuoteConvention(),
                            normalized.spotDate(),
                            normalized.nearDate(),
                            normalized.farDate()),
                    deliveries,
                    DEMO_DISCLAIMER,
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    fxDeltaUsd);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "FX swap pricing failed: " + ex.getMessage(), ex);
        }
    }

    private static FxForward fxForward(
            double eurNotional, double usdNotional, Date maturityDate,
            boolean paySourceCurrency, Handle<YieldTermStructure> eurHandle,
            Handle<YieldTermStructure> usdHandle, Handle<Quote> spotHandle) {
        FxForward forward = new FxForward(
                eurNotional, Currencies.eur(),
                usdNotional, Currencies.usd(),
                maturityDate,
                paySourceCurrency,
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                jointCalendar());
        forward.setPricingEngine(
                new DiscountingFxForwardEngine(eurHandle, usdHandle, spotHandle));
        return forward;
    }

    private static void validateNotPastCurveEnd(
            LocalDate date, LocalDate curveEnd, String dateLabel, String curveLabel) {
        if (date.isAfter(curveEnd)) {
            throw new IllegalArgumentException(
                    dateLabel + " " + date + " is past the " + curveLabel
                            + " OIS curve end " + curveEnd
                            + "; use a shorter far tenor or extend the quote set");
        }
    }

    private static List<FxSwapResponse.DeliveryRow> deliveries(
            Normalized normalized, Date nearDate, Date farDate,
            double nearUsdNotional, double farUsdNotional,
            boolean paySourceNear, YieldTermStructure eurCurve,
            YieldTermStructure usdCurve) {
        double nearEurDiscount = finite(
                eurCurve.discount(nearDate), "near EUR delivery discount factor");
        double nearUsdDiscount = finite(
                usdCurve.discount(nearDate), "near USD delivery discount factor");
        double farEurDiscount = finite(
                eurCurve.discount(farDate), "far EUR delivery discount factor");
        double farUsdDiscount = finite(
                usdCurve.discount(farDate), "far USD delivery discount factor");

        double nearEurPv = normalized.eurNotional() * nearEurDiscount;
        double nearUsdPv = nearUsdNotional * nearUsdDiscount;
        double farEurPv = normalized.eurNotional() * farEurDiscount;
        double farUsdPv = farUsdNotional * farUsdDiscount;

        List<FxSwapResponse.DeliveryRow> rows = new ArrayList<>(4);
        rows.add(new FxSwapResponse.DeliveryRow(
                1,
                "NEAR",
                EUR_CURRENCY,
                paySourceNear ? "PAY" : "RECEIVE",
                normalized.eurNotional(),
                normalized.nearDate(),
                nearEurDiscount,
                nearEurPv,
                nearEurPv * normalized.fxSpot()));
        rows.add(new FxSwapResponse.DeliveryRow(
                2,
                "NEAR",
                USD_CURRENCY,
                paySourceNear ? "RECEIVE" : "PAY",
                nearUsdNotional,
                normalized.nearDate(),
                nearUsdDiscount,
                nearUsdPv,
                nearUsdPv));
        rows.add(new FxSwapResponse.DeliveryRow(
                3,
                "FAR",
                EUR_CURRENCY,
                paySourceNear ? "RECEIVE" : "PAY",
                normalized.eurNotional(),
                normalized.farDate(),
                farEurDiscount,
                farEurPv,
                farEurPv * normalized.fxSpot()));
        rows.add(new FxSwapResponse.DeliveryRow(
                4,
                "FAR",
                USD_CURRENCY,
                paySourceNear ? "PAY" : "RECEIVE",
                farUsdNotional,
                normalized.farDate(),
                farUsdDiscount,
                farUsdPv,
                farUsdPv));
        return rows;
    }

    private static FxSwapResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new FxSwapResponse.CurveProvenance(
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
        return BUY_NEAR_SELL_FAR.equals(side)
                ? "Buy EUR near / Sell EUR far"
                : "Sell EUR near / Buy EUR far";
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

    private static FxSwapPreset demoPreset() {
        OisBootstrapRequest eurCurve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                EUR_CURRENCY,
                EUR_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                eurEstrDemoQuotes());
        FxSwapRequest request = new FxSwapRequest(
                DEMO_EVALUATION_DATE,
                null,
                eurCurve,
                DEFAULT_FX_SPOT,
                FX_QUOTE_CONVENTION,
                BUY_NEAR_SELL_FAR,
                DEFAULT_EUR_NOTIONAL,
                DEFAULT_NEAR_OUTRIGHT,
                DEFAULT_FAR_POINTS,
                null,
                DEFAULT_FAR_TENOR);
        return new FxSwapPreset(
                DEMO_PRESET_ID,
                "USD/EUR 3M FX swap demo",
                String.format(
                        "Demo spot-starting USD/EUR 3M FX swap at FX %.2f USD per EUR with "
                                + "near outright %.2f and far swap points %.0f pips "
                                + "(far outright %.2f). The ticket is two official FxForward "
                                + "instruments (near + far), not FxSwapRateHelper. The preset "
                                + "payload embeds a demo EUR ESTR OIS curve for API/Swagger "
                                + "clients; the workbench attaches the EUR ESTR session curve "
                                + "from Yield Curves, not a cross-currency implied discount "
                                + "curve. %s Attach the USD SOFR and EUR ESTR session curves "
                                + "before analyzing.",
                        DEFAULT_FX_SPOT,
                        DEFAULT_NEAR_OUTRIGHT,
                        DEFAULT_FAR_POINTS,
                        DEFAULT_NEAR_OUTRIGHT + DEFAULT_FAR_POINTS / 10_000.0,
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
            double eurNotional,
            double nearOutright,
            double farOutright,
            LocalDate spotDate,
            LocalDate nearDate,
            LocalDate farDate,
            String farTenor) {
    }
}
