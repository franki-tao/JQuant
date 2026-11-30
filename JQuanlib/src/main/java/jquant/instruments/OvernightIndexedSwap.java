package jquant.instruments;

import jquant.CashFlow;
import jquant.Instrument;
import jquant.PricingEngine;
import jquant.cashflows.Coupon;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.indexes.OvernightIndex;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Overnight-indexed swap: fixed leg against a compounded overnight floating
 * leg.
 *
 * <p>Port of QuantLib
 * {@code ql/instruments/overnightindexedswap.{hpp,cpp}}. All four official
 * constructors are provided: constant or vector nominals, with the same or
 * different fixed and overnight schedules. The per-coupon nominal vectors are
 * forwarded to the legs; {@link #nominal()} and {@link #nominals()} follow the
 * official constant/same-nominal checks.
 */
public class OvernightIndexedSwap extends Instrument implements FixedVsFloatingSwap {
    private final Swap.Type type_;
    private final List<Double> fixedNominals_;
    private final List<Double> floatingNominals_;
    private final Schedule fixedSchedule_;
    private final double fixedRate_;
    private final DayCounter fixedDayCount_;
    private final Schedule overnightSchedule_;
    private final OvernightIndex overnightIndex_;
    private final double spread_;
    private final BusinessDayConvention paymentConvention_;
    private final int paymentLag_;
    private final Calendar paymentCalendar_;
    private final boolean telescopicValueDates_;
    private final RateAveraging averagingMethod_;
    private final Integer lookbackDays_;
    private final int lockoutDays_;
    private final boolean applyObservationShift_;
    private final Integer roundingPrecision_;
    private final boolean constantNominals_;
    private final boolean sameNominals_;
    private final List<CashFlow> fixedLeg_;
    private final List<CashFlow> floatingLeg_;
    private double fairRate_ = Double.NaN;
    private double fixedLegNpv_ = Double.NaN;
    private double floatingLegNpv_ = Double.NaN;
    private double fixedLegBps_ = Double.NaN;
    private double floatingLegBps_ = Double.NaN;

    // ------------------------------------------------------------------
    // Official constructor 4: vector nominals and different schedules.
    // https://github.com/lballabio/QuantLib/blob/master/ql/instruments/overnightindexedswap.cpp
    // ------------------------------------------------------------------
    public OvernightIndexedSwap(Swap.Type type,
                                List<Double> fixedNominals,
                                Schedule fixedSchedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                List<Double> overnightNominals,
                                Schedule overnightSchedule,
                                OvernightIndex overnightIndex,
                                double spread,
                                int paymentLag,
                                BusinessDayConvention paymentAdjustment,
                                Calendar paymentCalendar,
                                boolean telescopicValueDates,
                                RateAveraging averagingMethod,
                                Integer lookbackDays,
                                int lockoutDays,
                                boolean applyObservationShift,
                                Integer roundingPrecision) {
        type_ = type;
        fixedNominals_ = new ArrayList<>(fixedNominals);
        floatingNominals_ = new ArrayList<>(overnightNominals);
        fixedSchedule_ = fixedSchedule;
        fixedRate_ = fixedRate;
        fixedDayCount_ = fixedDC;
        overnightSchedule_ = overnightSchedule;
        overnightIndex_ = overnightIndex;
        spread_ = spread;
        paymentConvention_ = paymentAdjustment;
        paymentLag_ = paymentLag;
        paymentCalendar_ = paymentCalendar;
        telescopicValueDates_ = telescopicValueDates;
        averagingMethod_ = averagingMethod;
        lookbackDays_ = lookbackDays;
        lockoutDays_ = lockoutDays;
        applyObservationShift_ = applyObservationShift;
        roundingPrecision_ = roundingPrecision;

        // Official FixedVsFloatingSwap: sameNominals_ uses std::equal over the
        // fixed nominal vector; constantNominals_ is then checked on the fixed
        // vector.
        boolean same = true;
        for (int i = 0; i < fixedNominals_.size(); ++i) {
            if (i >= floatingNominals_.size()
                    || fixedNominals_.get(i).doubleValue()
                    != floatingNominals_.get(i).doubleValue()) {
                same = false;
                break;
            }
        }
        sameNominals_ = same;
        if (!same) {
            constantNominals_ = false;
        } else {
            boolean constant = true;
            double front = fixedNominals_.get(0);
            for (double x : fixedNominals_) {
                if (x != front) {
                    constant = false;
                    break;
                }
            }
            constantNominals_ = constant;
        }

        Calendar fixedPaymentCalendar = (paymentCalendar == null || paymentCalendar.empty())
                ? fixedSchedule.calendar() : paymentCalendar;
        fixedLeg_ = new FixedRateLeg(fixedSchedule_)
                .withNotionals(fixedNominals_)
                .withCouponRates(fixedRate_, fixedDayCount_)
                .withPaymentAdjustment(paymentAdjustment)
                .withPaymentLag(paymentLag)
                .withPaymentCalendar(fixedPaymentCalendar)
                .leg();

        Calendar floatingPaymentCalendar = (paymentCalendar == null || paymentCalendar.empty())
                ? overnightSchedule.calendar() : paymentCalendar;
        OvernightLeg leg = new OvernightLeg(overnightSchedule_, overnightIndex_)
                .withNotionals(overnightNominals)
                .withSpreads(spread)
                .withTelescopicValueDates(telescopicValueDates)
                .withPaymentLag(paymentLag)
                .withPaymentAdjustment(paymentAdjustment)
                .withPaymentCalendar(floatingPaymentCalendar)
                .withAveragingMethod(averagingMethod)
                .withLookbackDays(lookbackDays)
                .withLockoutDays(lockoutDays)
                .withObservationShift(applyObservationShift);
        if (roundingPrecision_ != null) {
            QL_REQUIRE(roundingPrecision_ >= 0 && roundingPrecision_ <= 16,
                    "rounding precision (" + roundingPrecision_
                            + ") must be between 0 and 16");
            leg.withRoundingPrecision(roundingPrecision_);
        }
        floatingLeg_ = leg.build();

        registerWith(overnightIndex_);
        for (CashFlow cashflow : fixedLeg_)
            registerWith(cashflow);
        for (CashFlow cashflow : floatingLeg_)
            registerWith(cashflow);
    }

    // ------------------------------------------------------------------
    // Official constructor 1: constant nominal, same schedule.
    // ------------------------------------------------------------------
    public OvernightIndexedSwap(Swap.Type type,
                                double nominal,
                                Schedule schedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                OvernightIndex overnightIndex,
                                double spread,
                                int paymentLag,
                                BusinessDayConvention paymentAdjustment,
                                Calendar paymentCalendar,
                                boolean telescopicValueDates,
                                RateAveraging averagingMethod,
                                Integer lookbackDays,
                                int lockoutDays,
                                boolean applyObservationShift,
                                Integer roundingPrecision) {
        this(type, List.of(nominal), schedule, fixedRate, fixedDC,
                List.of(nominal), schedule, overnightIndex, spread, paymentLag,
                paymentAdjustment, paymentCalendar, telescopicValueDates,
                averagingMethod, lookbackDays, lockoutDays,
                applyObservationShift, roundingPrecision);
    }

    // ------------------------------------------------------------------
    // Official constructor 2: vector nominals, same schedule.
    // ------------------------------------------------------------------
    public OvernightIndexedSwap(Swap.Type type,
                                List<Double> nominals,
                                Schedule schedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                OvernightIndex overnightIndex,
                                double spread,
                                int paymentLag,
                                BusinessDayConvention paymentAdjustment,
                                Calendar paymentCalendar,
                                boolean telescopicValueDates,
                                RateAveraging averagingMethod,
                                Integer lookbackDays,
                                int lockoutDays,
                                boolean applyObservationShift,
                                Integer roundingPrecision) {
        this(type, nominals, schedule, fixedRate, fixedDC, nominals, schedule,
                overnightIndex, spread, paymentLag, paymentAdjustment,
                paymentCalendar, telescopicValueDates, averagingMethod,
                lookbackDays, lockoutDays, applyObservationShift,
                roundingPrecision);
    }

    // ------------------------------------------------------------------
    // Official constructor 3: constant nominal, different schedules.
    // ------------------------------------------------------------------
    public OvernightIndexedSwap(Swap.Type type,
                                double nominal,
                                Schedule fixedSchedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                Schedule overnightSchedule,
                                OvernightIndex overnightIndex,
                                double spread,
                                int paymentLag,
                                BusinessDayConvention paymentAdjustment,
                                Calendar paymentCalendar,
                                boolean telescopicValueDates,
                                RateAveraging averagingMethod,
                                Integer lookbackDays,
                                int lockoutDays,
                                boolean applyObservationShift,
                                Integer roundingPrecision) {
        this(type, List.of(nominal), fixedSchedule, fixedRate, fixedDC,
                List.of(nominal), overnightSchedule, overnightIndex, spread,
                paymentLag, paymentAdjustment, paymentCalendar,
                telescopicValueDates, averagingMethod, lookbackDays,
                lockoutDays, applyObservationShift, roundingPrecision);
    }

    // ------------------------------------------------------------------
    // Shorter overloads matching the official default arguments.
    // ------------------------------------------------------------------

    /** Official constructor, including lookback/lockout/observation shift. */
    public OvernightIndexedSwap(Swap.Type type,
                                double nominal,
                                Schedule fixedSchedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                Schedule overnightSchedule,
                                OvernightIndex overnightIndex,
                                double spread,
                                int paymentLag,
                                BusinessDayConvention paymentAdjustment,
                                Calendar paymentCalendar,
                                boolean telescopicValueDates,
                                RateAveraging averagingMethod,
                                Integer lookbackDays,
                                int lockoutDays,
                                boolean applyObservationShift) {
        this(type, nominal, fixedSchedule, fixedRate, fixedDC,
                overnightSchedule, overnightIndex, spread, paymentLag,
                paymentAdjustment, paymentCalendar, telescopicValueDates,
                averagingMethod, lookbackDays, lockoutDays,
                applyObservationShift, null);
    }

    public OvernightIndexedSwap(Swap.Type type,
                                double nominal,
                                Schedule fixedSchedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                Schedule overnightSchedule,
                                OvernightIndex overnightIndex,
                                double spread,
                                int paymentLag,
                                BusinessDayConvention paymentAdjustment,
                                Calendar paymentCalendar,
                                boolean telescopicValueDates,
                                RateAveraging averagingMethod) {
        this(type, nominal, fixedSchedule, fixedRate, fixedDC,
                overnightSchedule, overnightIndex, spread, paymentLag,
                paymentAdjustment, paymentCalendar, telescopicValueDates,
                averagingMethod, null, 0, false);
    }

    /** Convenience constructor with the official default arguments. */
    public OvernightIndexedSwap(Swap.Type type,
                                double nominal,
                                Schedule schedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                OvernightIndex overnightIndex,
                                double spread) {
        this(type, nominal, schedule, fixedRate, fixedDC, schedule, overnightIndex,
                spread, 0, BusinessDayConvention.FOLLOWING, null, false,
                RateAveraging.Simple);
    }

    /** Convenience constructor with the official default arguments. */
    public OvernightIndexedSwap(Swap.Type type,
                                double nominal,
                                Schedule fixedSchedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                Schedule overnightSchedule,
                                OvernightIndex overnightIndex,
                                double spread) {
        this(type, nominal, fixedSchedule, fixedRate, fixedDC,
                overnightSchedule, overnightIndex, spread, 0,
                BusinessDayConvention.FOLLOWING, null, false,
                RateAveraging.Compound, null, 0, false);
    }

    /** Vector-nominal convenience constructor, same schedule. */
    public OvernightIndexedSwap(Swap.Type type,
                                List<Double> nominals,
                                Schedule schedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                OvernightIndex overnightIndex,
                                double spread) {
        this(type, nominals, schedule, fixedRate, fixedDC, overnightIndex,
                spread, 0, BusinessDayConvention.FOLLOWING, null, false,
                RateAveraging.Compound, null, 0, false, null);
    }

    /** Vector-nominal convenience constructor with the official defaults. */
    public OvernightIndexedSwap(Swap.Type type,
                                List<Double> fixedNominals,
                                Schedule fixedSchedule,
                                double fixedRate,
                                DayCounter fixedDC,
                                List<Double> overnightNominals,
                                Schedule overnightSchedule,
                                OvernightIndex overnightIndex) {
        this(type, fixedNominals, fixedSchedule, fixedRate, fixedDC,
                overnightNominals, overnightSchedule, overnightIndex, 0.0, 0,
                BusinessDayConvention.FOLLOWING, null, false,
                RateAveraging.Compound, null, 0, false, null);
    }

    // ------------------------------------------------------------------
    // Inspectors
    // ------------------------------------------------------------------

    public Frequency paymentFrequency() {
        return Frequency.fromValue(Math.max(
                fixedSchedule_.tenor().frequency().getValue(),
                overnightSchedule_.tenor().frequency().getValue()));
    }

    public List<Double> overnightNominals() {
        return floatingNominals();
    }

    public Schedule overnightSchedule() {
        return floatingSchedule();
    }

    public List<CashFlow> overnightLeg() {
        return floatingLeg();
    }

    public int paymentLag() {
        return paymentLag_;
    }

    public Calendar paymentCalendar() {
        return paymentCalendar_;
    }

    public boolean telescopicValueDates() {
        return telescopicValueDates_;
    }

    public RateAveraging averagingMethod() {
        return averagingMethod_;
    }

    public Integer lookbackDays() {
        return lookbackDays_;
    }

    public int lockoutDays() {
        return lockoutDays_;
    }

    public boolean applyObservationShift() {
        return applyObservationShift_;
    }

    public Integer roundingPrecision() {
        return roundingPrecision_;
    }

    @Override
    public Swap.Type swapType() {
        return type_;
    }

    /**
     * Official {@code FixedVsFloatingSwap::nominal()}: throws when the nominal
     * is not constant across coupons.
     */
    @Override
    public double nominal() {
        QL_REQUIRE(constantNominals_, "nominal is not constant");
        return fixedNominals_.get(0);
    }

    /**
     * Official {@code FixedVsFloatingSwap::nominals()}: throws when the fixed
     * and floating nominal vectors differ.
     */
    public List<Double> nominals() {
        QL_REQUIRE(sameNominals_, "different nominals on fixed and floating leg");
        return List.copyOf(fixedNominals_);
    }

    @Override
    public List<Double> fixedNominals() {
        return List.copyOf(fixedNominals_);
    }

    @Override
    public List<Double> floatingNominals() {
        return List.copyOf(floatingNominals_);
    }

    @Override
    public double fixedRate() {
        return fixedRate_;
    }

    @Override
    public double spread() {
        return spread_;
    }

    @Override
    public DayCounter fixedDayCount() {
        return fixedDayCount_;
    }

    @Override
    public Schedule fixedSchedule() {
        return fixedSchedule_;
    }

    @Override
    public Schedule floatingSchedule() {
        return overnightSchedule_;
    }

    @Override
    public OvernightIndex iborIndex() {
        return overnightIndex_;
    }

    @Override
    public DayCounter floatingDayCount() {
        return overnightIndex_.dayCounter();
    }

    @Override
    public BusinessDayConvention paymentConvention() {
        return paymentConvention_;
    }

    @Override
    public List<CashFlow> fixedLeg() {
        return List.copyOf(fixedLeg_);
    }

    @Override
    public List<CashFlow> floatingLeg() {
        return List.copyOf(floatingLeg_);
    }

    public OvernightIndex overnightIndex() {
        return overnightIndex_;
    }

    public Date startDate() {
        return fixedSchedule_.startDate();
    }

    public Date maturityDate() {
        return fixedSchedule_.endDate();
    }

    @Override
    public double fairRate() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairRate_), "fair rate not provided");
        return fairRate_;
    }

    /**
     * Official {@code FixedVsFloatingSwap::fairSpread()}, computed from the
     * NPV and floating-leg BPS when the engine does not report it.
     */
    public double fairSpread() {
        calculate();
        double basisPoint = 1.0e-4;
        double fairSpread = Double.NaN;
        if (!Double.isNaN(floatingLegBps_) && floatingLegBps_ != 0.0)
            fairSpread = spread_ - NPV_ / (floatingLegBps_ / basisPoint);
        QL_REQUIRE(!Double.isNaN(fairSpread), "result not available");
        return fairSpread;
    }

    public double fixedLegNPV() {
        calculate();
        return fixedLegNpv_;
    }

    public double floatingLegNPV() {
        calculate();
        return floatingLegNpv_;
    }

    public double overnightLegNPV() {
        return floatingLegNPV();
    }

    public double overnightLegBPS() {
        return floatingLegBPS();
    }

    @Override
    public double fixedLegBPS() {
        calculate();
        return fixedLegBps_;
    }

    @Override
    public double floatingLegBPS() {
        calculate();
        return floatingLegBps_;
    }

    @Override
    public boolean isExpired() {
        Date ref = overnightIndex_.forwardingTermStructure().empty()
                ? new Date()
                : overnightIndex_.forwardingTermStructure().currentLink().referenceDate();
        return TimeUtils.leq(maturityDate(), ref);
    }

    @Override
    public void deepUpdate() {
        for (CashFlow cashflow : floatingLeg_)
            cashflow.update();
        calculated_ = false;
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        QL_REQUIRE(args instanceof DiscountingSwapEngine.arguments, "wrong argument type");
        DiscountingSwapEngine.arguments arguments = (DiscountingSwapEngine.arguments) args;
        arguments.fixedRate = fixedRate_;
        arguments.nominal = constantNominals_ ? fixedNominals_.get(0) : Double.NaN;
        arguments.payerSign = type_ == Swap.Type.Payer ? 1.0 : -1.0;
        arguments.fixedResetDates = new ArrayList<>();
        arguments.fixedPayDates = new ArrayList<>();
        arguments.fixedYearFractions = new ArrayList<>();
        arguments.fixedNominals = new ArrayList<>();
        for (CashFlow cashflow : fixedLeg_) {
            Coupon coupon = (Coupon) cashflow;
            arguments.fixedResetDates.add(coupon.accrualStartDate());
            arguments.fixedPayDates.add(cashflow.date());
            arguments.fixedYearFractions.add(coupon.accrualPeriod());
            arguments.fixedNominals.add(coupon.nominal());
        }
        arguments.floatingLeg = new ArrayList<>(floatingLeg_);
        arguments.floatingNominalAccruals = new ArrayList<>();
        for (CashFlow cashflow : floatingLeg_) {
            cashflow.update();
            Coupon coupon = (Coupon) cashflow;
            arguments.floatingNominalAccruals.add(coupon.nominal() * coupon.accrualPeriod());
        }
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);
        QL_REQUIRE(r instanceof DiscountingSwapEngine.results, "wrong result type");
        DiscountingSwapEngine.results results = (DiscountingSwapEngine.results) r;
        fairRate_ = results.fairRate;
        fixedLegNpv_ = results.fixedLegNpv;
        floatingLegNpv_ = results.floatingLegNpv;
        fixedLegBps_ = results.fixedLegBPS;
        floatingLegBps_ = results.floatingLegBPS;
    }
}
