package jquant.cashflows;

import jquant.Handle;
import jquant.indexes.IborIndex;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.TimeUnit;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base pricer for {@link RangeAccrualFloatersCoupon}.
 *
 * <p>Port of official {@code RangeAccrualPricer} in
 * {@code ql/cashflows/rangeaccrual.{hpp,cpp}}. The class is abstract because
 * {@link #swapletPrice()} remains abstract, as official.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.hpp
 */
public abstract class RangeAccrualPricer extends FloatingRateCouponPricer {

    protected RangeAccrualFloatersCoupon coupon_;
    protected double startTime_;                        // S
    protected double endTime_;                          // T
    protected double accrualFactor_;                    // T-S
    protected List<Double> observationTimeLags_ = new ArrayList<>(); // d
    protected List<Double> observationTimes_ = new ArrayList<>();    // U
    protected double[] initialValues_;
    protected int observationsNo_;
    protected double lowerTrigger_;
    protected double upperTrigger_;
    protected double discount_;
    protected double gearing_;
    protected double spread_;
    protected double spreadLegValue_;

    @Override
    public void initialize(final FloatingRateCoupon coupon) {
        QL_REQUIRE(coupon instanceof RangeAccrualFloatersCoupon,
                "range-accrual coupon required");
        coupon_ = (RangeAccrualFloatersCoupon) coupon;
        gearing_ = coupon_.gearing();
        spread_ = coupon_.spread();

        Date paymentDate = coupon_.date();

        IborIndex index = (IborIndex) coupon_.index();
        final Handle<YieldTermStructure> rateCurve =
                index.forwardingTermStructure();
        discount_ = rateCurve.currentLink().discount(paymentDate);
        accrualFactor_ = coupon_.accrualPeriod();
        spreadLegValue_ = spread_ * accrualFactor_ * discount_;

        startTime_ = coupon_.startTime();
        endTime_ = coupon_.endTime();
        observationTimes_ = coupon_.observationTimes();
        lowerTrigger_ = coupon_.lowerTrigger();
        upperTrigger_ = coupon_.upperTrigger();
        observationsNo_ = coupon_.observationsNo();

        final List<Date> observationDates =
                coupon_.observationSchedule().dates();
        QL_REQUIRE(observationDates.size() == observationsNo_ + 2,
                "incompatible size of initialValues vector");
        initialValues_ = new double[observationDates.size()];

        Calendar calendar = index.fixingCalendar();
        for (int i = 0; i < observationDates.size(); ++i) {
            initialValues_[i] = index.fixing(
                    calendar.advance(observationDates.get(i),
                            -coupon_.fixingDays(), TimeUnit.DAYS),
                    false);
        }
    }

    @Override
    public double swapletRate() {
        return swapletPrice() / (accrualFactor_ * discount_);
    }

    @Override
    public double capletPrice(double effectiveCap) {
        QL_FAIL("RangeAccrualPricer::capletPrice not implemented");
        return Double.NaN;
    }

    @Override
    public double capletRate(double effectiveCap) {
        QL_FAIL("RangeAccrualPricer::capletRate not implemented");
        return Double.NaN;
    }

    @Override
    public double floorletPrice(double effectiveFloor) {
        QL_FAIL("RangeAccrualPricer::floorletPrice not implemented");
        return Double.NaN;
    }

    @Override
    public double floorletRate(double effectiveFloor) {
        QL_FAIL("RangeAccrualPricer::floorletRate not implemented");
        return Double.NaN;
    }
}
