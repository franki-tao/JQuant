package jquant.cashflows;

import jquant.CashFlow;
import jquant.indexes.IborIndex;
import jquant.math.CommonUtil;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Helper class building a sequence of range-accrual floating-rate coupons.
 *
 * <p>Port of official {@code RangeAccrualLeg} in
 * {@code ql/cashflows/rangeaccrual.{hpp,cpp}}. Java has no implicit
 * conversion to a leg, so the builder ends with {@link #leg()}, following
 * {@link IborLeg} and {@link CmsLeg}.
 *
 * <p>The official default payment day counter is an empty day counter (not
 * the index day counter); floating coupons fall back to the index day
 * counter in {@link FloatingRateCoupon}, while a zero-gearing fixed coupon
 * receives the empty day counter, as official.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.cpp
 */
public class RangeAccrualLeg {

    private final Schedule schedule_;
    private final IborIndex index_;

    private List<Double> notionals_ = new ArrayList<>();
    private DayCounter paymentDayCounter_ = new DayCounter();
    private BusinessDayConvention paymentAdjustment_ =
            BusinessDayConvention.FOLLOWING;
    private List<Integer> fixingDays_ = new ArrayList<>();
    private List<Double> gearings_ = new ArrayList<>();
    private List<Double> spreads_ = new ArrayList<>();
    private List<Double> lowerTriggers_ = new ArrayList<>();
    private List<Double> upperTriggers_ = new ArrayList<>();
    private Period observationTenor_ = new Period();
    private BusinessDayConvention observationConvention_ =
            BusinessDayConvention.MODIFIED_FOLLOWING;

    public RangeAccrualLeg(Schedule schedule, IborIndex index) {
        schedule_ = schedule;
        index_ = index;
    }

    public RangeAccrualLeg withNotionals(double notional) {
        return withNotionals(CommonUtil.ArrayInit(1, notional));
    }

    public RangeAccrualLeg withNotionals(final List<Double> notionals) {
        notionals_ = notionals;
        return this;
    }

    public RangeAccrualLeg withPaymentDayCounter(final DayCounter dayCounter) {
        paymentDayCounter_ = dayCounter;
        return this;
    }

    public RangeAccrualLeg withPaymentAdjustment(
            BusinessDayConvention convention) {
        paymentAdjustment_ = convention;
        return this;
    }

    public RangeAccrualLeg withFixingDays(int fixingDays) {
        return withFixingDays(CommonUtil.ArrayInit(1, fixingDays));
    }

    public RangeAccrualLeg withFixingDays(
            final List<Integer> fixingDays) {
        fixingDays_ = fixingDays;
        return this;
    }

    public RangeAccrualLeg withGearings(double gearing) {
        return withGearings(CommonUtil.ArrayInit(1, gearing));
    }

    public RangeAccrualLeg withGearings(final List<Double> gearings) {
        gearings_ = gearings;
        return this;
    }

    public RangeAccrualLeg withSpreads(double spread) {
        return withSpreads(CommonUtil.ArrayInit(1, spread));
    }

    public RangeAccrualLeg withSpreads(final List<Double> spreads) {
        spreads_ = spreads;
        return this;
    }

    public RangeAccrualLeg withLowerTriggers(double trigger) {
        return withLowerTriggers(CommonUtil.ArrayInit(1, trigger));
    }

    public RangeAccrualLeg withLowerTriggers(
            final List<Double> triggers) {
        lowerTriggers_ = triggers;
        return this;
    }

    public RangeAccrualLeg withUpperTriggers(double trigger) {
        return withUpperTriggers(CommonUtil.ArrayInit(1, trigger));
    }

    public RangeAccrualLeg withUpperTriggers(
            final List<Double> triggers) {
        upperTriggers_ = triggers;
        return this;
    }

    public RangeAccrualLeg withObservationTenor(final Period tenor) {
        observationTenor_ = tenor;
        return this;
    }

    public RangeAccrualLeg withObservationConvention(
            BusinessDayConvention convention) {
        observationConvention_ = convention;
        return this;
    }

    public List<CashFlow> leg() {
        QL_REQUIRE(!notionals_.isEmpty(), "no notional given");

        int n = schedule_.size() - 1;
        QL_REQUIRE(notionals_.size() <= n,
                "too many nominals (" + notionals_.size() + "), only "
                        + n + " required");
        QL_REQUIRE(fixingDays_.size() <= n,
                "too many fixingDays (" + fixingDays_.size() + "), only "
                        + n + " required");
        QL_REQUIRE(gearings_.size() <= n,
                "too many gearings (" + gearings_.size() + "), only "
                        + n + " required");
        QL_REQUIRE(spreads_.size() <= n,
                "too many spreads (" + spreads_.size() + "), only "
                        + n + " required");
        QL_REQUIRE(lowerTriggers_.size() <= n,
                "too many lowerTriggers (" + lowerTriggers_.size()
                        + "), only " + n + " required");
        QL_REQUIRE(upperTriggers_.size() <= n,
                "too many upperTriggers (" + upperTriggers_.size()
                        + "), only " + n + " required");

        List<CashFlow> leg = new ArrayList<>(n);

        // the following is not always correct
        Calendar calendar = schedule_.calendar();

        for (int i = 0; i < n; ++i) {
            Date refStart = schedule_.date(i);
            Date start = refStart;
            Date refEnd = schedule_.date(i + 1);
            Date end = refEnd;
            Date paymentDate = calendar.adjust(end, paymentAdjustment_);
            if (i == 0 && schedule_.hasIsRegular()
                    && !schedule_.isRegular(i + 1)) {
                BusinessDayConvention bdc =
                        schedule_.businessDayConvention();
                refStart = calendar.adjust(end.substract(schedule_.tenor()),
                        bdc);
            }
            if (i == n - 1 && schedule_.hasIsRegular()
                    && !schedule_.isRegular(i + 1)) {
                BusinessDayConvention bdc =
                        schedule_.businessDayConvention();
                refEnd = calendar.adjust(start.add(schedule_.tenor()), bdc);
            }
            if (CommonUtil.get(gearings_, i, 1.0) == 0.0) { // fixed coupon
                leg.add(new FixedRateCoupon(paymentDate,
                        CommonUtil.get(notionals_, i, Double.NaN),
                        CommonUtil.get(spreads_, i, 0.0),
                        paymentDayCounter_,
                        start, end, refStart, refEnd));
            } else { // floating coupon
                Schedule observationSchedule = new Schedule(start, end,
                        observationTenor_, calendar, observationConvention_,
                        observationConvention_, DateGenerationRule.FORWARD,
                        false, new Date(), new Date());

                leg.add(new RangeAccrualFloatersCoupon(
                        paymentDate,
                        CommonUtil.get(notionals_, i, Double.NaN),
                        index_,
                        start, end,
                        CommonUtil.get(fixingDays_, i, 2),
                        paymentDayCounter_,
                        CommonUtil.get(gearings_, i, 1.0),
                        CommonUtil.get(spreads_, i, 0.0),
                        refStart, refEnd,
                        observationSchedule,
                        CommonUtil.get(lowerTriggers_, i, Double.NaN),
                        CommonUtil.get(upperTriggers_, i, Double.NaN)));
            }
        }
        return leg;
    }
}
