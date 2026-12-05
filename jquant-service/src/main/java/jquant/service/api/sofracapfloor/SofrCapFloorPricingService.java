package jquant.service.api.sofracapfloor;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.cashflows.BlackCompoundingOvernightIndexedCouponPricer;
import jquant.cashflows.CappedFlooredOvernightIndexedCoupon;
import jquant.cashflows.CashFlows;
import jquant.cashflows.CompoundingOvernightIndexedCouponPricer;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.indexes.OvernightIndex;
import jquant.quotes.SimpleQuote;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.risk.Ir01Bucket;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorPreset;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorRequest;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorResponse;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.Sarb;
import jquant.termstructures.volatility.optionlet.ConstantOptionletVolatility;
import jquant.termstructures.volatility.optionlet.OptionletVolatilityStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Spot-starting USD SOFR compounded Cap/Floor workbench.
 *
 * <p>The product is built from the official overnight building blocks: an
 * uncapped {@link OvernightLeg} is priced with the plain compounding pricer to
 * obtain the ATM rate, then every coupon is wrapped in a naked
 * {@link CappedFlooredOvernightIndexedCoupon} and priced with one shared
 * {@link BlackCompoundingOvernightIndexedCouponPricer}. This is not a classic
 * Ibor CapFloor: no {@code CapFloor}, {@code MakeCapFloor} or
 * {@code BlackCapFloorEngine} is used.
 *
 * <p>The USD SOFR curve is the required session curve and is read through
 * {@link OisCurveCache#resolve}; {@code resolveUncached} is never called and
 * there is no flat-discount fallback. The flat Black optionlet volatility is a
 * request-local {@link SimpleQuote} wrapped in a fixed-reference
 * {@link ConstantOptionletVolatility}; no {@code IndexManager} state or
 * historic fixings are read or written. All QuantLib work runs inside
 * {@link QuantExecutionGuard#execute}.
 *
 * <p>The start date is as-of + 2 US SOFR business days (holiday-rolled) and
 * the end date is start + tenor, Modified Following. When the request omits
 * the strike, the service applies ATM + 100 bp for a Cap or ATM - 100 bp for a
 * Floor, rounded to 1 bp.
 */
@Service
public class SofrCapFloorPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final String DEMO_PRESET_ID = "usd-sofr-compounded-cap-demo";
    private static final String USD_CURRENCY = "USD";
    private static final String USD_INDEX = "SOFR";
    private static final double DEFAULT_NOTIONAL = 10_000_000.0;
    private static final double DEFAULT_FLAT_VOL = 0.50;
    private static final String DEFAULT_TENOR = "5Y";
    private static final String DEFAULT_TYPE = "CAP";
    private static final String DEFAULT_SIDE = "BUY";
    private static final Set<String> CLOSED_TENORS =
            Set.of("1Y", "2Y", "3Y", "5Y", "7Y", "10Y");
    private static final double STRIKE_OFFSET = 0.01;
    private static final double BASIS_POINT = 0.0001;
    private static final String ENGINE = "Black compounding overnight (experimental)";
    private static final String CONVENTIONS =
            "Quarterly, Modified Following, Actual/360, payment lag 0, no lookback, no "
                    + "lockout, no observation shift, telescopic value dates false, averaging "
                    + "Compound; start = as-of + 2 US SOFR business days (holiday-rolled), "
                    + "end = start + tenor";
    private static final String EXPERIMENTAL_DISCLAIMER =
            "The official Black compounding overnight pricer is highly experimental and "
                    + "ad-hoc. The flat Black optionlet vol and the applied strike are not "
                    + "live market data. This is a compounded SOFR Cap/Floor, not a classic "
                    + "Ibor CapFloor; attach the USD SOFR session curve before analyzing.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;

    public SofrCapFloorPricingService(QuantExecutionGuard executionGuard,
                                      OisCurveCache oisCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
    }

    public List<SofrCapFloorPreset> presets() {
        return List.of(demoPreset());
    }

    public SofrCapFloorResponse analyze(SofrCapFloorRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(SofrCapFloorRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("a SOFR Cap/Floor request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest usdRequest = normalizeCurveRequest(
                request.usdCurve(), evaluationDate, "usdCurve",
                USD_CURRENCY, USD_INDEX);
        String type = normalizeType(request.type());
        String side = normalizeSide(request.side());

        double notional = request.notional() == null
                ? DEFAULT_NOTIONAL : request.notional();
        if (!Double.isFinite(notional) || notional <= 0.0) {
            throw new IllegalArgumentException(
                    "notional must be a positive finite number");
        }

        String tenor = blankToNull(request.tenor());
        tenor = tenor == null ? DEFAULT_TENOR : tenor.toUpperCase();
        if (!CLOSED_TENORS.contains(tenor)) {
            throw new IllegalArgumentException(
                    "Unsupported tenor: " + request.tenor()
                            + " (expected one of 1Y, 2Y, 3Y, 5Y, 7Y, 10Y)");
        }
        Period tenorPeriod = QuantTypeMapper.toPeriod(tenor);

        if (request.flatVol() == null) {
            throw new IllegalArgumentException(
                    "flatVol is required (flat Black optionlet volatility)");
        }
        double flatVol = request.flatVol();
        if (!Double.isFinite(flatVol) || flatVol < 0.0) {
            throw new IllegalArgumentException(
                    "flatVol must be a non-negative finite number");
        }

        Double strike = request.strike();
        if (strike != null && (!Double.isFinite(strike) || strike <= 0.0)) {
            throw new IllegalArgumentException(
                    "strike must be a positive finite number when supplied");
        }

        Calendar calendar = usdSofrCalendar();
        LocalDate startDate = rollToGoodBusinessDay(
                QuantTypeMapper.toLocalDate(
                        calendar.advance(QuantTypeMapper.toQuantDate(evaluationDate),
                                2, TimeUnit.DAYS)),
                calendar);
        LocalDate endDate = QuantTypeMapper.toLocalDate(
                calendar.advance(QuantTypeMapper.toQuantDate(startDate),
                        tenorPeriod, BusinessDayConvention.MODIFIED_FOLLOWING));
        if (!endDate.isAfter(startDate)) {
            throw new IllegalArgumentException(
                    "endDate " + endDate + " must be after the start date " + startDate);
        }

        return new Normalized(
                evaluationDate,
                usdRequest,
                type,
                side,
                notional,
                tenor,
                strike,
                flatVol,
                startDate,
                endDate);
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve, LocalDate evaluationDate, String field,
            String expectedCurrency, String expectedOvernightIndex) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    field + " is required (a single-curve OIS bootstrap request; attach "
                            + "the USD SOFR session curve)");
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
                            + " must match the SOFR Cap/Floor evaluationDate "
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

    private static String normalizeType(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_TYPE;
        }
        return switch (raw.trim().toUpperCase()) {
            case "CAP" -> "CAP";
            case "FLOOR" -> "FLOOR";
            default -> throw new IllegalArgumentException(
                    "Unsupported type: " + raw + " (expected CAP or FLOOR)");
        };
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_SIDE;
        }
        return switch (raw.trim().toUpperCase()) {
            case "BUY" -> "BUY";
            case "SELL" -> "SELL";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw + " (expected BUY or SELL)");
        };
    }

    private static Calendar usdSofrCalendar() {
        return new UnitedStates(UnitedStates.Market.SOFR);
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
                "unable to find a good US SOFR business day on or after " + date);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ------------------------------------------------------------------
    // Pricing on the worker
    // ------------------------------------------------------------------

    private SofrCapFloorResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate =
                QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve usd =
                    oisCurveCache.resolve(normalized.usdRequest());
            if (normalized.endDate().isAfter(usd.summary().curveEnd())) {
                throw new IllegalArgumentException(
                        "endDate " + normalized.endDate()
                                + " is past the USD OIS curve end "
                                + usd.summary().curveEnd()
                                + "; use a shorter tenor or extend the quote set");
            }

            YieldTermStructure curve = usd.curve();
            Calendar calendar = usdSofrCalendar();
            OvernightIndex sofr =
                    OisCurveFactory.indexOnCurve(USD_INDEX, new Handle<>(curve, true));

            Schedule schedule = new MakeSchedule()
                    .from(QuantTypeMapper.toQuantDate(normalized.startDate()))
                    .to(QuantTypeMapper.toQuantDate(normalized.endDate()))
                    .withFrequency(Frequency.QUARTERLY)
                    .withCalendar(calendar)
                    .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .withTerminationDateConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .forwards()
                    .toSchedule();

            // The uncapped leg supplies the ATM rate. It carries a plain
            // compounding pricer; the experimental Black pricer is attached
            // only to the naked optionlet coupons below.
            List<CashFlow> uncapped = new OvernightLeg(schedule, sofr)
                    .withNotionals(normalized.notional())
                    .withPaymentDayCounter(new Actual360(false))
                    .withPaymentAdjustment(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .withPaymentCalendar(calendar)
                    .withPaymentLag(0)
                    .withGearings(1.0)
                    .withSpreads(0.0)
                    .withTelescopicValueDates(false)
                    .withAveragingMethod(RateAveraging.Compound)
                    .withCouponPricer(new CompoundingOvernightIndexedCouponPricer())
                    .build();

            for (CashFlow cashFlow : uncapped) {
                OvernightIndexedCoupon coupon = (OvernightIndexedCoupon) cashFlow;
                if (TimeUtils.leq(coupon.fixingDate(), evaluationDate)) {
                    throw new IllegalArgumentException(
                            "coupon fixing date " + QuantTypeMapper.toLocalDate(
                                    coupon.fixingDate())
                                    + " is on or before the evaluationDate "
                                    + normalized.evaluationDate()
                                    + "; historic SOFR fixings are not supported "
                                    + "(the ticket must start at T+2)");
                }
            }

            double atmRate = finite(
                    CashFlows.atmRate(uncapped, curve), "ATM rate");
            StrikeChoice strike = chooseStrike(
                    normalized.type(), normalized.strike(), atmRate);

            Handle<Quote> volQuote =
                    new Handle<>(new SimpleQuote(normalized.flatVol()), true);
            OptionletVolatilityStructure flatVol =
                    new ConstantOptionletVolatility(
                            evaluationDate,
                            calendar,
                            BusinessDayConvention.MODIFIED_FOLLOWING,
                            volQuote,
                            new Actual360(false),
                            Sarb.VolatilityType.ShiftedLognormal,
                            0.0);
            Handle<OptionletVolatilityStructure> volHandle =
                    new Handle<>(flatVol, true);
            BlackCompoundingOvernightIndexedCouponPricer blackPricer =
                    new BlackCompoundingOvernightIndexedCouponPricer(volHandle);

            boolean cap = "CAP".equals(normalized.type());
            List<CappedFlooredOvernightIndexedCoupon> nakedCoupons =
                    new ArrayList<>(uncapped.size());
            List<CashFlow> nakedLeg = new ArrayList<>(uncapped.size());
            for (CashFlow cashFlow : uncapped) {
                OvernightIndexedCoupon coupon = (OvernightIndexedCoupon) cashFlow;
                CappedFlooredOvernightIndexedCoupon naked =
                        new CappedFlooredOvernightIndexedCoupon(
                                coupon,
                                cap ? strike.rate() : Double.NaN,
                                cap ? Double.NaN : strike.rate(),
                                true,
                                false);
                naked.setPricer(blackPricer);
                nakedCoupons.add(naked);
                nakedLeg.add(naked);
            }

            double legNpv = finite(
                    CashFlows.npv(nakedLeg, curve), "naked optionlet leg NPV");
            double signedNpv = "SELL".equals(normalized.side()) ? -legNpv : legNpv;
            double premiumBp = signedNpv / normalized.notional() * 10_000.0;

            // DON-82 IR01 on the signed headline NPV. Freeze base strike and vol;
            // do not recompute ATM. Rebuild forecast/discount on +1bp zero spread.
            double ir01 = signedNpvOnCurve(
                    normalized, schedule, calendar, cap, strike.rate(), blackPricer,
                    RiskBumpHelpers.zeroSpreaded(curve, RiskBumpHelpers.BP)) - signedNpv;

            // DON-83 bucketed IR01 on the same signed headline measure.
            OvernightIndex calendarIndex = OisCurveFactory.createIndex(
                    USD_CURRENCY, USD_INDEX).index();
            Date[] keyDates = RiskBumpHelpers.keyRateDates(
                    curve, calendarIndex, usd.summary().settlementDays());
            List<Ir01Bucket> bucketedIr01 = new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
            for (int i = 0; i < RiskBumpHelpers.KEY_RATE_TENORS.size(); i++) {
                YieldTermStructure keyCurve = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                        curve, keyDates, i, RiskBumpHelpers.BP);
                double bumpedSigned = signedNpvOnCurve(
                        normalized, schedule, calendar, cap, strike.rate(), blackPricer, keyCurve);
                bucketedIr01.add(new Ir01Bucket(
                        RiskBumpHelpers.KEY_RATE_TENORS.get(i), bumpedSigned - signedNpv));
            }

            List<SofrCapFloorResponse.OptionletCashFlowRow> rows =
                    new ArrayList<>(nakedCoupons.size());
            for (int i = 0; i < nakedCoupons.size(); i++) {
                CappedFlooredOvernightIndexedCoupon naked = nakedCoupons.get(i);
                double rate = finite(naked.rate(), "optionlet rate");
                double discountFactor = finite(
                        curve.discount(naked.date()), "optionlet discount factor");
                double presentValue = finite(
                        naked.amount() * discountFactor, "optionlet present value");
                rows.add(new SofrCapFloorResponse.OptionletCashFlowRow(
                        i + 1,
                        QuantTypeMapper.toLocalDate(naked.date()),
                        QuantTypeMapper.toLocalDate(naked.accrualStartDate()),
                        QuantTypeMapper.toLocalDate(naked.accrualEndDate()),
                        QuantTypeMapper.toLocalDate(naked.fixingDate()),
                        rate,
                        discountFactor,
                        presentValue));
            }

            return new SofrCapFloorResponse(
                    normalized.evaluationDate(),
                    normalized.type(),
                    normalized.side(),
                    normalized.notional(),
                    normalized.tenor(),
                    normalized.startDate(),
                    normalized.endDate(),
                    atmRate,
                    strike.rate(),
                    strike.source(),
                    normalized.flatVol(),
                    ENGINE,
                    signedNpv,
                    premiumBp,
                    CONVENTIONS,
                    provenance(usd),
                    new SofrCapFloorResponse.VolatilityProvenance(
                            normalized.flatVol(),
                            "Black",
                            "SHIFTED_LOGNORMAL",
                            0.0,
                            false,
                            "Flat Black optionlet volatility from a request-local SimpleQuote; "
                                    + "not live market data."),
                    rows,
                    EXPERIMENTAL_DISCLAIMER,
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    ir01,
                    bucketedIr01);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "SOFR Cap/Floor pricing failed: " + ex.getMessage(), ex);
        }
    }

    /** Naked optionlet signed NPV on {@code discountCurve}; freeze strike/vol (DON-82/83). */
    private static double signedNpvOnCurve(
            Normalized normalized,
            Schedule schedule,
            Calendar calendar,
            boolean cap,
            double strikeRate,
            BlackCompoundingOvernightIndexedCouponPricer blackPricer,
            YieldTermStructure discountCurve) {
        OvernightIndex bumpedSofr =
                OisCurveFactory.indexOnCurve(USD_INDEX, new Handle<>(discountCurve, true));
        List<CashFlow> bumpedUncapped = new OvernightLeg(schedule, bumpedSofr)
                .withNotionals(normalized.notional())
                .withPaymentDayCounter(new Actual360(false))
                .withPaymentAdjustment(BusinessDayConvention.MODIFIED_FOLLOWING)
                .withPaymentCalendar(calendar)
                .withPaymentLag(0)
                .withGearings(1.0)
                .withSpreads(0.0)
                .withTelescopicValueDates(false)
                .withAveragingMethod(RateAveraging.Compound)
                .withCouponPricer(new CompoundingOvernightIndexedCouponPricer())
                .build();
        List<CashFlow> bumpedLeg = new ArrayList<>(bumpedUncapped.size());
        for (CashFlow cashFlow : bumpedUncapped) {
            OvernightIndexedCoupon coupon = (OvernightIndexedCoupon) cashFlow;
            CappedFlooredOvernightIndexedCoupon naked =
                    new CappedFlooredOvernightIndexedCoupon(
                            coupon,
                            cap ? strikeRate : Double.NaN,
                            cap ? Double.NaN : strikeRate,
                            true,
                            false);
            naked.setPricer(blackPricer);
            bumpedLeg.add(naked);
        }
        double bumpedLegNpv = finite(
                CashFlows.npv(bumpedLeg, discountCurve), "bumped naked optionlet leg NPV");
        return "SELL".equals(normalized.side()) ? -bumpedLegNpv : bumpedLegNpv;
    }

    private static StrikeChoice chooseStrike(
            String type, Double suppliedStrike, double atmRate) {
        if (suppliedStrike != null) {
            return new StrikeChoice(suppliedStrike, "EXPLICIT");
        }
        boolean cap = "CAP".equals(type);
        double raw = cap ? atmRate + STRIKE_OFFSET : atmRate - STRIKE_OFFSET;
        double rounded = Math.round(raw / BASIS_POINT) * BASIS_POINT;
        if (!(rounded > 0.0)) {
            throw new IllegalArgumentException(
                    "cannot derive a positive " + type + " strike from ATM "
                            + atmRate + " and the 100 bp offset; supply an explicit strike");
        }
        return new StrikeChoice(
                rounded, cap ? "ATM_PLUS_100BP" : "ATM_MINUS_100BP");
    }

    private static SofrCapFloorResponse.CurveProvenance provenance(
            OisCurveCache.ResolvedCurve resolved) {
        OisCurveCache.CurveSummary summary = resolved.summary();
        return new SofrCapFloorResponse.CurveProvenance(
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
    // Demo preset
    // ------------------------------------------------------------------

    private static SofrCapFloorPreset demoPreset() {
        SofrCapFloorRequest request = new SofrCapFloorRequest(
                DEMO_EVALUATION_DATE,
                DEFAULT_TYPE,
                DEFAULT_SIDE,
                DEFAULT_NOTIONAL,
                DEFAULT_TENOR,
                null,
                DEFAULT_FLAT_VOL,
                null);
        return new SofrCapFloorPreset(
                DEMO_PRESET_ID,
                "USD SOFR 5Y compounded Cap demo",
                String.format(
                        "Demo USD SOFR compounded Cap, notional %.0f USD, tenor %s, flat "
                                + "Black optionlet vol %.0f%%. The official Black compounding "
                                + "overnight pricer is highly experimental and ad-hoc; the "
                                + "flat vol and the ATM + 100 bp / ATM - 100 bp default strike "
                                + "are not live market data. This is a compounded SOFR "
                                + "Cap/Floor, not a classic Ibor CapFloor. Attach the USD "
                                + "SOFR session curve before analyzing.",
                        DEFAULT_NOTIONAL,
                        DEFAULT_TENOR,
                        DEFAULT_FLAT_VOL * 100.0),
                USD_CURRENCY,
                USD_INDEX,
                DEFAULT_FLAT_VOL,
                request);
    }

    // ------------------------------------------------------------------
    // Internal normalized shape
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest usdRequest,
            String type,
            String side,
            double notional,
            String tenor,
            Double strike,
            double flatVol,
            LocalDate startDate,
            LocalDate endDate) {
    }

    private record StrikeChoice(double rate, String source) {
    }
}
