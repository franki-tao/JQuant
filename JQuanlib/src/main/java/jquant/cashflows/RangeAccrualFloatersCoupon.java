package jquant.cashflows;

import jquant.Handle;
import jquant.indexes.IborIndex;
import jquant.patterns.AcyclicVisitor;
import jquant.patterns.Visitor;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Range-accrual floating-rate coupon.
 *
 * <p>The coupon pays the index fixing scaled by the fraction of observations
 * for which the index fixing falls inside {@code [lowerTrigger, upperTrigger]}.
 *
 * <p>Port of official {@code ql/cashflows/rangeaccrual.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.cpp
 */
public class RangeAccrualFloatersCoupon extends FloatingRateCoupon {

    private final double startTime_;                    // S
    private final double endTime_;                      // T

    private final Schedule observationSchedule_;
    private final List<Date> observationDates_;
    private final List<Double> observationTimes_;
    private final int observationsNo_;

    private final double lowerTrigger_;
    private final double upperTrigger_;

    public RangeAccrualFloatersCoupon(final Date paymentDate,
                                      double nominal,
                                      final IborIndex index,
                                      final Date startDate,
                                      final Date endDate,
                                      int fixingDays,
                                      final DayCounter dayCounter,
                                      double gearing,
                                      double spread,
                                      final Date refPeriodStart,
                                      final Date refPeriodEnd,
                                      Schedule observationSchedule,
                                      double lowerTrigger,
                                      double upperTrigger) {
        super(paymentDate, nominal, startDate, endDate, fixingDays, index,
                gearing, spread, refPeriodStart, refPeriodEnd, dayCounter);
        observationSchedule_ = observationSchedule.copy();
        lowerTrigger_ = lowerTrigger;
        upperTrigger_ = upperTrigger;

        QL_REQUIRE(lowerTrigger_ < upperTrigger_,
                "lowerTrigger_>=upperTrigger");
        QL_REQUIRE(TimeUtils.equals(observationSchedule_.startDate(),
                        startDate),
                "incompatible start date");
        QL_REQUIRE(TimeUtils.equals(observationSchedule_.endDate(), endDate),
                "incompatible end date");

        observationDates_ = new ArrayList<>(observationSchedule_.dates());
        observationDates_.remove(observationDates_.size() - 1); // remove end date
        observationDates_.remove(0);                           // remove start date
        observationsNo_ = observationDates_.size();

        final Handle<YieldTermStructure> rateCurve =
                index.forwardingTermStructure();
        Date referenceDate = rateCurve.currentLink().referenceDate();

        startTime_ = dayCounter.yearFraction(referenceDate, startDate);
        endTime_ = dayCounter.yearFraction(referenceDate, endDate);
        observationTimes_ = new ArrayList<>(observationsNo_);
        for (Date observationDate : observationDates_) {
            observationTimes_.add(
                    dayCounter.yearFraction(referenceDate, observationDate));
        }
    }

    public double startTime() {
        return startTime_;
    }

    public double endTime() {
        return endTime_;
    }

    public double lowerTrigger() {
        return lowerTrigger_;
    }

    public double upperTrigger() {
        return upperTrigger_;
    }

    public int observationsNo() {
        return observationsNo_;
    }

    /** Official returns a const reference; Java returns a copy. */
    public List<Date> observationDates() {
        return new ArrayList<>(observationDates_);
    }

    /** Official returns a const reference; Java returns a copy. */
    public List<Double> observationTimes() {
        return new ArrayList<>(observationTimes_);
    }

    public Schedule observationSchedule() {
        return observationSchedule_;
    }

    public double priceWithoutOptionality(
            final Handle<YieldTermStructure> discountingCurve) {
        return accrualPeriod() * (gearing_ * indexFixing() + spread_)
                * nominal() * discountingCurve.currentLink().discount(date());
    }

    @Override
    public void accept(AcyclicVisitor v) {
        if (v instanceof Visitor) {
            try {
                @SuppressWarnings("unchecked")
                Visitor<RangeAccrualFloatersCoupon> vv =
                        (Visitor<RangeAccrualFloatersCoupon>) v;
                vv.visit(this);
            } catch (ClassCastException e) {
                // The visitor is interested in another coupon type.
                super.accept(v);
            }
        }
    }
}
