package jquant.service.api.ndf;

import jquant.Settings;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.ndf.dto.NdfPreset;
import jquant.service.api.ndf.dto.NdfRequest;
import jquant.service.api.ndf.dto.NdfResponse;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.UnitedStates;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Cash-settled USD NDF pricing for USD/CNY, USD/KRW, USD/TWD and USD/BRL.
 *
 * <p>There is no official QuantLib / JQuanlib NDF instrument. This ticket marks
 * a quoted NDF outright and discounts the USD cash settlement on the session
 * USD SOFR curve only. EUR is never required. Spot and NDF outrights are
 * request-local numbers (quote currency per USD); {@code ExchangeRateManager}
 * is never used. Curves are read through {@link OisCurveCache#resolve} only —
 * never {@code resolveUncached()}, and never mutated.
 *
 * <p>Payoff (quotation EM per USD):
 * {@code undiscountedSettlementUsd = N * (F_mkt - K) / F_mkt * s},
 * {@code NPV_USD = D_USD(T) * undiscountedSettlementUsd},
 * where {@code s = +1} for BUY_USD and {@code s = -1} for SELL_USD, and
 * {@code T} is the value / settlement date (not the fixing date).
 *
 * <p>Calendar: joint US SOFR + the pair's local calendar. Spot is T+2; value
 * is spot + tenor Modified Following; fixing is value minus
 * {@code fixingLagDays} business days (default 2). Per-pair holiday caveats
 * are returned on the response.
 */
@Service
public class NdfPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final String SETTLEMENT_CURRENCY = "USD";
    private static final String BUY_USD = "BUY_USD";
    private static final String SELL_USD = "SELL_USD";
    private static final String ENGINE = "Cash Settlement";
    private static final double DEFAULT_USD_NOTIONAL = 10_000_000.0;
    private static final String DEFAULT_TENOR = "3M";
    private static final int DEFAULT_FIXING_LAG_DAYS = 2;

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public NdfPricingService(QuantExecutionGuard executionGuard,
                             OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<NdfPreset> presets() {
        return NdfPairConventions.all().stream()
                .map(this::demoPreset)
                .collect(Collectors.toList());
    }

    public NdfResponse analyze(NdfRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation beyond calendars)
    // ------------------------------------------------------------------

    private static Normalized normalize(NdfRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("an NDF request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest usdRequest = normalizeCurveRequest(
                request.usdCurve(), evaluationDate);

        NdfPairConvention convention = NdfPairConventions.resolvePair(request.pair());
        String settlementCurrency = normalizeSettlementCurrency(request.settlementCurrency());
        String quoteConvention = normalizeQuoteConvention(
                request.quoteConvention(), convention);

        String quoteHint = convention.quoteLabel();
        if (request.fxSpot() == null) {
            throw new IllegalArgumentException(
                    "fxSpot is required (" + quoteHint + ")");
        }
        double fxSpot = request.fxSpot();
        if (!Double.isFinite(fxSpot) || fxSpot <= 0.0) {
            throw new IllegalArgumentException(
                    "fxSpot must be a positive finite number");
        }

        if (request.contractedNdf() == null) {
            throw new IllegalArgumentException(
                    "contractedNdf is required (" + quoteHint + ")");
        }
        double contractedNdf = request.contractedNdf();
        if (!Double.isFinite(contractedNdf) || contractedNdf <= 0.0) {
            throw new IllegalArgumentException(
                    "contractedNdf must be a positive finite number");
        }

        if (request.marketNdf() == null) {
            throw new IllegalArgumentException(
                    "marketNdf is required (" + quoteHint + ")");
        }
        double marketNdf = request.marketNdf();
        if (!Double.isFinite(marketNdf) || marketNdf <= 0.0) {
            throw new IllegalArgumentException(
                    "marketNdf must be a positive finite number");
        }

        String side = normalizeSide(request.side());

        double usdNotional = request.usdNotional() == null
                ? DEFAULT_USD_NOTIONAL : request.usdNotional();
        if (!Double.isFinite(usdNotional) || usdNotional <= 0.0) {
            throw new IllegalArgumentException(
                    "usdNotional must be a positive finite number");
        }

        String tenor = blankToNull(request.tenor());
        tenor = tenor == null ? DEFAULT_TENOR : tenor.toUpperCase(Locale.ROOT);
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        int fixingLagDays = request.fixingLagDays() == null
                ? DEFAULT_FIXING_LAG_DAYS : request.fixingLagDays();
        if (fixingLagDays < 0) {
            throw new IllegalArgumentException(
                    "fixingLagDays must be a non-negative integer");
        }

        Calendar jointCalendar = jointCalendar(convention);
        LocalDate spotDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(evaluationDate),
                        2, TimeUnit.DAYS)),
                jointCalendar,
                convention);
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
                                + spotDate
                                + "; ON/TN and backwards tickets are not supported");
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

        LocalDate fixingDate = QuantTypeMapper.toLocalDate(
                jointCalendar.advance(
                        QuantTypeMapper.toQuantDate(valueDate),
                        -fixingLagDays, TimeUnit.DAYS));
        if (fixingDate.isAfter(valueDate)) {
            throw new IllegalArgumentException(
                    "fixingDate " + fixingDate
                            + " must not be after the valueDate " + valueDate);
        }

        return new Normalized(
                evaluationDate,
                usdRequest,
                convention,
                settlementCurrency,
                quoteConvention,
                fxSpot,
                contractedNdf,
                marketNdf,
                side,
                usdNotional,
                spotDate,
                fixingDate,
                valueDate,
                tenor,
                fixingLagDays);
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve, LocalDate evaluationDate) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    "usdCurve is required (a single-curve OIS bootstrap request). "
                            + "Bootstrap USD SOFR on Yield Curves and attach the session.");
        }
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException(
                    "usdCurve.settlementDays must not be negative");
        }
        LocalDate curveDate = curve.evaluationDate() != null
                ? curve.evaluationDate() : evaluationDate;
        if (!curveDate.equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    "usdCurve.evaluationDate " + curveDate
                            + " must match the NDF evaluationDate "
                            + evaluationDate);
        }
        if (curve.currency() == null || curve.overnightIndex() == null) {
            throw new IllegalArgumentException(
                    "usdCurve must specify currency USD and overnightIndex SOFR");
        }
        String currency = curve.currency().trim().toUpperCase(Locale.ROOT);
        String overnightIndex = curve.overnightIndex().trim().toUpperCase(Locale.ROOT);
        if (!currency.equals(USD_CURRENCY)
                || !overnightIndex.equals(USD_INDEX)) {
            throw new IllegalArgumentException(
                    "usdCurve must be USD + SOFR (received "
                            + currency + " + " + overnightIndex + ")");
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

    private static String normalizeSettlementCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return SETTLEMENT_CURRENCY;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!SETTLEMENT_CURRENCY.equals(upper)) {
            throw new IllegalArgumentException(
                    "Unsupported settlementCurrency: " + raw + " (expected USD)");
        }
        return SETTLEMENT_CURRENCY;
    }

    private static String normalizeQuoteConvention(
            String raw, NdfPairConvention convention) {
        if (raw == null || raw.isBlank()) {
            return convention.quoteConvention();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (!convention.quoteConvention().equals(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported quoteConvention: " + raw
                            + " (expected " + convention.quoteConvention()
                            + " for pair " + convention.pair()
                            + "; supported conventions: "
                            + NdfPairConventions.supportedQuoteConventionsCsv() + ")");
        }
        return convention.quoteConvention();
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return BUY_USD;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case BUY_USD -> BUY_USD;
            case SELL_USD -> SELL_USD;
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected BUY_USD or SELL_USD; raw BUY/SELL aliases "
                            + "are not accepted)");
        };
    }

    private static Calendar jointCalendar(NdfPairConvention convention) {
        return new JointCalendar(
                new UnitedStates(UnitedStates.Market.SOFR),
                convention.createLocalCalendar());
    }

    private static LocalDate rollToGoodBusinessDay(
            LocalDate date, Calendar calendar, NdfPairConvention convention) {
        LocalDate candidate = date;
        for (int i = 0; i < 370; i++) {
            if (calendar.isBusinessDay(QuantTypeMapper.toQuantDate(candidate))) {
                return candidate;
            }
            candidate = candidate.plusDays(1);
        }
        throw new IllegalArgumentException(
                "unable to find a good " + convention.calendarName()
                        + " business day on or after " + date);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ------------------------------------------------------------------
    // Pricing on the worker
    // ------------------------------------------------------------------

    private NdfResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        NdfPairConvention convention = normalized.convention();
        try {
            OisCurveCache.ResolvedCurve usd =
                    oisCurveCache.resolve(normalized.usdRequest());

            if (normalized.valueDate().isAfter(usd.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "valueDate " + normalized.valueDate()
                                + " is past the USD OIS curve end "
                                + usd.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }

            Date valueDate =
                    QuantTypeMapper.toQuantDate(normalized.valueDate());
            double usdDiscountFactor = finite(
                    usd.curve().discount(valueDate),
                    "USD discount factor to value date");

            double sideSign = BUY_USD.equals(normalized.side()) ? 1.0 : -1.0;
            double undiscounted = finite(
                    settlementUsd(
                            normalized.usdNotional(),
                            normalized.marketNdf(),
                            normalized.contractedNdf(),
                            sideSign),
                    "undiscounted USD settlement");
            double npvUsd = finite(
                    usdDiscountFactor * undiscounted, "NDF NPV in USD");

            double bumpedMarket = RiskBumpHelpers.bumpedFxSpot(normalized.marketNdf());
            double bumpedUndiscounted = settlementUsd(
                    normalized.usdNotional(),
                    bumpedMarket,
                    normalized.contractedNdf(),
                    sideSign);
            double fxDeltaUsd = finite(
                    usdDiscountFactor * bumpedUndiscounted - npvUsd,
                    "NDF FX delta in USD");

            YieldTermStructure bumpedCurve = RiskBumpHelpers.zeroSpreaded(
                    usd.curve(), RiskBumpHelpers.BP);
            double bumpedDf = finite(
                    bumpedCurve.discount(valueDate),
                    "bumped USD discount factor");
            double ir01 = finite(
                    bumpedDf * undiscounted - npvUsd, "NDF IR01 in USD");

            double contractedPoints =
                    (normalized.contractedNdf() - normalized.fxSpot())
                            * convention.pipScale();
            double marketPoints =
                    (normalized.marketNdf() - normalized.fxSpot())
                            * convention.pipScale();

            List<NdfResponse.SettlementRow> settlements = List.of(
                    new NdfResponse.SettlementRow(
                            1,
                            normalized.fixingDate(),
                            normalized.valueDate(),
                            normalized.contractedNdf(),
                            normalized.marketNdf(),
                            undiscounted));

            String holidayCaveat = convention.holidayCaveat() == null
                    ? "" : convention.holidayCaveat();

            return new NdfResponse(
                    normalized.evaluationDate(),
                    convention.pair(),
                    normalized.settlementCurrency(),
                    normalized.quoteConvention(),
                    normalized.side(),
                    convention.sideLabel(normalized.side()),
                    normalized.usdNotional(),
                    normalized.tenor(),
                    normalized.spotDate(),
                    normalized.fixingDate(),
                    normalized.valueDate(),
                    normalized.fixingLagDays(),
                    normalized.fxSpot(),
                    normalized.contractedNdf(),
                    normalized.marketNdf(),
                    contractedPoints,
                    marketPoints,
                    npvUsd,
                    undiscounted,
                    usdDiscountFactor,
                    ENGINE,
                    provenance(usd),
                    settlements,
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    fxDeltaUsd,
                    ir01,
                    convention.pipScale(),
                    convention.calendarName(),
                    holidayCaveat);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "NDF pricing failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Undiscounted USD cash settlement:
     * {@code N * (F_mkt - K) / F_mkt * s}.
     */
    private static double settlementUsd(
            double notional, double marketNdf, double contractedNdf, double sideSign) {
        return notional * (marketNdf - contractedNdf) / marketNdf * sideSign;
    }

    private static NdfResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new NdfResponse.CurveProvenance(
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
    // Demo presets (one per in-scope pair; CNY first, bit-identical locks)
    // ------------------------------------------------------------------

    private NdfPreset demoPreset(NdfPairConvention convention) {
        OisBootstrapRequest usdCurve = new OisBootstrapRequest(
                DEMO_EVALUATION_DATE,
                USD_CURRENCY,
                USD_INDEX,
                "LOG_LINEAR_DISCOUNT",
                OisCurveFactory.DEFAULT_SETTLEMENT_DAYS,
                usdSofrDemoQuotes());
        NdfRequest request = new NdfRequest(
                DEMO_EVALUATION_DATE,
                usdCurve,
                convention.pair(),
                SETTLEMENT_CURRENCY,
                convention.quoteConvention(),
                convention.demoFxSpot(),
                convention.demoContractedNdf(),
                convention.demoMarketNdf(),
                BUY_USD,
                DEFAULT_USD_NOTIONAL,
                DEFAULT_TENOR,
                null,
                DEFAULT_FIXING_LAG_DAYS);

        String holidaySentence = convention.holidayCaveat() == null
                || convention.holidayCaveat().isBlank()
                ? ""
                : " " + convention.holidayCaveat();

        String description = String.format(
                Locale.US,
                "Demo %s cash-settled NDF at spot %s %s, "
                        + "contracted %s and market mark %s (illustrative gap). "
                        + "The preset payload embeds a demo USD SOFR OIS curve for "
                        + "API/Swagger clients; the workbench attaches the USD SOFR "
                        + "session from Yield Curves and does not copy pillars. "
                        + "FX spot and NDF outrights are illustrative and not %s or any "
                        + "live fix.%s Attach the USD SOFR session curve before analyzing; "
                        + "EUR is not required.",
                convention.pair(),
                convention.formatOutright(convention.demoFxSpot()),
                convention.quoteLabel(),
                convention.formatOutright(convention.demoContractedNdf()),
                convention.formatOutright(convention.demoMarketNdf()),
                convention.fixSourceLabel(),
                holidaySentence);

        return new NdfPreset(
                convention.demoPresetId(),
                convention.demoName(),
                description,
                USD_CURRENCY,
                USD_INDEX,
                request);
    }

    private static List<OisBootstrapRequest.Quote> usdSofrDemoQuotes() {
        // Same illustrative USD SOFR pillars as the Yield Curves usd-sofr preset.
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
    // Internal normalized shape
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest usdRequest,
            NdfPairConvention convention,
            String settlementCurrency,
            String quoteConvention,
            double fxSpot,
            double contractedNdf,
            double marketNdf,
            String side,
            double usdNotional,
            LocalDate spotDate,
            LocalDate fixingDate,
            LocalDate valueDate,
            String tenor,
            int fixingLagDays) {
    }
}
