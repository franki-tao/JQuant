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
import jquant.time.calendars.China;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.UnitedStates;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Cash-settled USD/CNY non-deliverable forward pricing.
 *
 * <p>There is no official QuantLib / JQuanlib NDF instrument. This ticket marks
 * a quoted NDF outright and discounts the USD cash settlement on the session
 * USD SOFR curve only. EUR is never required. Spot and NDF outrights are
 * request-local numbers (CNY per USD); {@code ExchangeRateManager} is never
 * used. Curves are read through {@link OisCurveCache#resolve} only — never
 * {@code resolveUncached()}, and never mutated.
 *
 * <p>Payoff (quotation CNY per USD):
 * {@code undiscountedSettlementUsd = N * (F_mkt - K) / F_mkt * s},
 * {@code NPV_USD = D_USD(T) * undiscountedSettlementUsd},
 * where {@code s = +1} for BUY_USD and {@code s = -1} for SELL_USD, and
 * {@code T} is the value / settlement date (not the fixing date).
 *
 * <p>Calendar: joint US SOFR + China IB. Spot is T+2; value is spot + tenor
 * Modified Following; fixing is value minus {@code fixingLagDays} business
 * days (default 2). China holiday tables in the library currently end in 2025.
 */
@Service
public class NdfPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_PRESET_ID = "usd-cny-ndf-demo";
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final String PAIR = "USD/CNY";
    private static final String SETTLEMENT_CURRENCY = "USD";
    private static final String QUOTE_CONVENTION = "CNY_PER_USD";
    private static final String BUY_USD = "BUY_USD";
    private static final String SELL_USD = "SELL_USD";
    private static final String ENGINE = "Cash Settlement";
    private static final double DEFAULT_FX_SPOT = 7.2500;
    private static final double DEFAULT_CONTRACTED_NDF = 7.2500;
    private static final double DEFAULT_MARKET_NDF = 7.2600;
    private static final double DEFAULT_USD_NOTIONAL = 10_000_000.0;
    private static final String DEFAULT_TENOR = "3M";
    private static final int DEFAULT_FIXING_LAG_DAYS = 2;
    private static final String DEMO_DISCLAIMER =
            "FX spot and NDF outrights are illustrative and not CFETS or any live fix. "
                    + "China SSE/IB holiday tables in the library currently end in 2025, so "
                    + "2026–2027 variable holidays (including Spring Festival) may be incomplete.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public NdfPricingService(QuantExecutionGuard executionGuard,
                             OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<NdfPreset> presets() {
        return List.of(demoPreset());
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

        String pair = normalizePair(request.pair());
        String settlementCurrency = normalizeSettlementCurrency(request.settlementCurrency());
        String quoteConvention = normalizeQuoteConvention(request.quoteConvention());

        if (request.fxSpot() == null) {
            throw new IllegalArgumentException(
                    "fxSpot is required (CNY per USD)");
        }
        double fxSpot = request.fxSpot();
        if (!Double.isFinite(fxSpot) || fxSpot <= 0.0) {
            throw new IllegalArgumentException(
                    "fxSpot must be a positive finite number");
        }

        if (request.contractedNdf() == null) {
            throw new IllegalArgumentException(
                    "contractedNdf is required (CNY per USD)");
        }
        double contractedNdf = request.contractedNdf();
        if (!Double.isFinite(contractedNdf) || contractedNdf <= 0.0) {
            throw new IllegalArgumentException(
                    "contractedNdf must be a positive finite number");
        }

        if (request.marketNdf() == null) {
            throw new IllegalArgumentException(
                    "marketNdf is required (CNY per USD)");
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
        tenor = tenor == null ? DEFAULT_TENOR : tenor.toUpperCase();
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        int fixingLagDays = request.fixingLagDays() == null
                ? DEFAULT_FIXING_LAG_DAYS : request.fixingLagDays();
        if (fixingLagDays < 0) {
            throw new IllegalArgumentException(
                    "fixingLagDays must be a non-negative integer");
        }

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
                pair,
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
        String currency = curve.currency().trim().toUpperCase();
        String overnightIndex = curve.overnightIndex().trim().toUpperCase();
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

    private static String normalizePair(String raw) {
        if (raw == null || raw.isBlank()) {
            return PAIR;
        }
        String upper = raw.trim().toUpperCase();
        if (!PAIR.equals(upper)) {
            throw new IllegalArgumentException(
                    "Unsupported pair: " + raw + " (expected USD/CNY)");
        }
        return PAIR;
    }

    private static String normalizeSettlementCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return SETTLEMENT_CURRENCY;
        }
        String upper = raw.trim().toUpperCase();
        if (!SETTLEMENT_CURRENCY.equals(upper)) {
            throw new IllegalArgumentException(
                    "Unsupported settlementCurrency: " + raw + " (expected USD)");
        }
        return SETTLEMENT_CURRENCY;
    }

    private static String normalizeQuoteConvention(String raw) {
        if (raw == null || raw.isBlank()) {
            return QUOTE_CONVENTION;
        }
        String convention = raw.trim().toUpperCase().replace('-', '_');
        if (!QUOTE_CONVENTION.equals(convention)) {
            throw new IllegalArgumentException(
                    "Unsupported quoteConvention: " + raw
                            + " (expected CNY_PER_USD)");
        }
        return QUOTE_CONVENTION;
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return BUY_USD;
        }
        return switch (raw.trim().toUpperCase()) {
            case BUY_USD -> BUY_USD;
            case SELL_USD -> SELL_USD;
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected BUY_USD or SELL_USD; raw BUY/SELL aliases "
                            + "are not accepted)");
        };
    }

    private static Calendar jointCalendar() {
        return new JointCalendar(
                new UnitedStates(UnitedStates.Market.SOFR),
                new China(China.Market.IB));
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
                "unable to find a good US SOFR / China IB business day on or after " + date);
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
                    (normalized.contractedNdf() - normalized.fxSpot()) * 10_000.0;
            double marketPoints =
                    (normalized.marketNdf() - normalized.fxSpot()) * 10_000.0;

            List<NdfResponse.SettlementRow> settlements = List.of(
                    new NdfResponse.SettlementRow(
                            1,
                            normalized.fixingDate(),
                            normalized.valueDate(),
                            normalized.contractedNdf(),
                            normalized.marketNdf(),
                            undiscounted));

            return new NdfResponse(
                    normalized.evaluationDate(),
                    normalized.pair(),
                    normalized.settlementCurrency(),
                    normalized.quoteConvention(),
                    normalized.side(),
                    sideLabel(normalized.side()),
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
                    ir01);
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

    private static String sideLabel(String side) {
        return BUY_USD.equals(side)
                ? "Buy USD / sell CNY"
                : "Sell USD / buy CNY";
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

    private static NdfPreset demoPreset() {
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
                PAIR,
                SETTLEMENT_CURRENCY,
                QUOTE_CONVENTION,
                DEFAULT_FX_SPOT,
                DEFAULT_CONTRACTED_NDF,
                DEFAULT_MARKET_NDF,
                BUY_USD,
                DEFAULT_USD_NOTIONAL,
                DEFAULT_TENOR,
                null,
                DEFAULT_FIXING_LAG_DAYS);
        return new NdfPreset(
                DEMO_PRESET_ID,
                "USD/CNY 3M NDF demo",
                String.format(
                        "Demo USD/CNY cash-settled NDF at spot %.4f CNY per USD, "
                                + "contracted %.4f and market mark %.4f (illustrative gap). "
                                + "The preset payload embeds a demo USD SOFR OIS curve for "
                                + "API/Swagger clients; the workbench attaches the USD SOFR "
                                + "session from Yield Curves and does not copy pillars. "
                                + "%s Attach the USD SOFR session curve before analyzing; "
                                + "EUR is not required.",
                        DEFAULT_FX_SPOT,
                        DEFAULT_CONTRACTED_NDF,
                        DEFAULT_MARKET_NDF,
                        DEMO_DISCLAIMER),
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
            String pair,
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
