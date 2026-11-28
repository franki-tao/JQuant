package jquant.experimental.callablebonds;

import jquant.Compounding;
import jquant.DiscretizedAsset;
import jquant.Handle;
import jquant.math.Array;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Discretized callable fixed-rate bond.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/discretizedcallablefixedratebond.{hpp,cpp}}.
 */
public class DiscretizedCallableFixedRateBond extends DiscretizedAsset {

    private static boolean withinNextWeek(double t1, double t2) {
        final double dt = 1.0 / 52;
        return t1 <= t2 && t2 <= t1 + dt;
    }

    private final CallableBond.arguments arguments_;
    private final double redemptionTime_;
    private final List<Double> couponTimes_ = new ArrayList<>();
    private final List<CouponAdjustment> couponAdjustments_ = new ArrayList<>();
    private final List<Double> callabilityTimes_ = new ArrayList<>();
    private final List<Double> adjustedCallabilityPrices_ = new ArrayList<>();

    public DiscretizedCallableFixedRateBond(final CallableBond.arguments args,
                                            final Handle<YieldTermStructure> termStructure) {
        arguments_ = copyArguments(args);
        adjustedCallabilityPrices_.addAll(args.callabilityPrices);

        final YieldTermStructure ts = termStructure.currentLink();
        DayCounter dayCounter = ts.dayCounter();
        Date referenceDate = ts.referenceDate();

        redemptionTime_ = dayCounter.yearFraction(referenceDate,
                args.redemptionDate);

        /* By default the coupon adjustment should take place in
         * DiscretizedCallableFixedRateBond::postAdjustValuesImpl(). */
        for (int i = 0; i < args.couponDates.size(); i++)
            couponAdjustments_.add(CouponAdjustment.post);

        for (Date couponDate : args.couponDates)
            couponTimes_.add(dayCounter.yearFraction(referenceDate, couponDate));

        for (int i = 0; i < args.callabilityDates.size(); i++) {
            final Date callabilityDate = args.callabilityDates.get(i);
            double callabilityTime = dayCounter.yearFraction(referenceDate,
                    args.callabilityDates.get(i));

            // To avoid mispricing, we snap exercise dates to the closest coupon date.
            for (int j = 0; j < couponTimes_.size(); j++) {
                final double couponTime = couponTimes_.get(j);
                final Date couponDate = args.couponDates.get(j);

                if (withinNextWeek(callabilityTime, couponTime)
                        && TimeUtils.less(callabilityDate, couponDate)) {
                    // Snap the exercise date.
                    callabilityTime = couponTime;

                    /* The order of events must be changed here. In
                     * DiscretizedCallableFixedRateBond::postAdjustValuesImpl() the
                     * callability is done before adding of the coupon. However from
                     * the DiscretizedAsset::rollback(Time to) perspective the coupon
                     * must be added before the callability as it is later in time. */
                    couponAdjustments_.set(j, CouponAdjustment.pre);

                    /* We snapped the callabilityTime so we need to take into account
                     * the missing discount factor including any possible spread e.g.
                     * set in the OAS calculation. */
                    final double spread = arguments_.spread;
                    double dfTillCallDate = calcDiscountFactorInclSpread(
                            termStructure, callabilityDate, spread);
                    double dfTillCouponDate = calcDiscountFactorInclSpread(
                            termStructure, couponDate, spread);
                    adjustedCallabilityPrices_.set(i,
                            adjustedCallabilityPrices_.get(i)
                                    * dfTillCallDate / dfTillCouponDate);

                    break;
                }
            }

            adjustedCallabilityPrices_.set(i,
                    adjustedCallabilityPrices_.get(i)
                            * arguments_.faceAmount / 100.0);
            callabilityTimes_.add(callabilityTime);
        }

        // not snapped itself, but a snapped neighbour may have moved this coupon ahead
        for (int i = 0; i < callabilityTimes_.size(); i++) {
            for (int j = 0; j < couponTimes_.size(); j++) {
                if (couponAdjustments_.get(j) == CouponAdjustment.pre
                        && TimeUtils.equals(args.callabilityDates.get(i),
                        args.couponDates.get(j)))
                    adjustedCallabilityPrices_.set(i,
                            adjustedCallabilityPrices_.get(i)
                                    + args.couponAmounts.get(j));
            }
        }
    }

    private static double calcDiscountFactorInclSpread(
            final Handle<YieldTermStructure> termStructure,
            final Date date,
            double spread) {
        final YieldTermStructure ts = termStructure.currentLink();
        double time = ts.timeFromReference(date);
        double zeroRateInclSpread = ts.zeroRate(date, ts.dayCounter(),
                Compounding.Continuous, Frequency.NO_FREQUENCY).rate() + spread;
        return Math.exp(-zeroRateInclSpread * time);
    }

    private static CallableBond.arguments copyArguments(
            final CallableBond.arguments args) {
        CallableBond.arguments copy = new CallableBond.arguments();
        copy.settlementDate = args.settlementDate;
        copy.cashflows = args.cashflows;
        copy.calendar = args.calendar;
        copy.couponDates = new ArrayList<>(args.couponDates);
        copy.couponAmounts = new ArrayList<>(args.couponAmounts);
        copy.faceAmount = args.faceAmount;
        copy.redemption = args.redemption;
        copy.redemptionDate = args.redemptionDate;
        copy.paymentDayCounter = args.paymentDayCounter;
        copy.frequency = args.frequency;
        copy.putCallSchedule = new ArrayList<>(args.putCallSchedule);
        copy.callabilityPrices = new ArrayList<>(args.callabilityPrices);
        copy.callabilityDates = new ArrayList<>(args.callabilityDates);
        copy.callabilityTypes = new ArrayList<>(args.callabilityTypes);
        copy.spread = args.spread;
        return copy;
    }

    @Override
    public void reset(int size) {
        values_ = new Array(size, arguments_.redemption);
        adjustValues();
    }

    @Override
    public List<Double> mandatoryTimes() {
        List<Double> times = new ArrayList<>();

        if (redemptionTime_ >= 0.0)
            times.add(redemptionTime_);

        for (double t : couponTimes_) {
            if (t >= 0.0)
                times.add(t);
        }

        for (double t : callabilityTimes_) {
            if (t >= 0.0)
                times.add(t);
        }

        return times;
    }

    @Override
    protected void preAdjustValuesImpl() {
        for (int i = 0; i < couponTimes_.size(); i++) {
            if (couponAdjustments_.get(i) == CouponAdjustment.pre) {
                double t = couponTimes_.get(i);
                if (t >= 0.0 && isOnTime(t))
                    addCoupon(i);
            }
        }
    }

    @Override
    protected void postAdjustValuesImpl() {
        for (int i = 0; i < callabilityTimes_.size(); i++) {
            double t = callabilityTimes_.get(i);
            if (t >= 0.0 && isOnTime(t))
                applyCallability(i);
        }
        for (int i = 0; i < couponTimes_.size(); i++) {
            if (couponAdjustments_.get(i) == CouponAdjustment.post) {
                double t = couponTimes_.get(i);
                if (t >= 0.0 && isOnTime(t)) {
                    /* Exercise and coupon date matches. */
                    addCoupon(i);
                }
            }
        }
    }

    private void applyCallability(int i) {
        switch (arguments_.callabilityTypes.get(i)) {
            case Call:
                for (int j = 0; j < values_.size(); j++)
                    values_.set(j, Math.min(adjustedCallabilityPrices_.get(i),
                            values_.get(j)));
                break;
            case Put:
                for (int j = 0; j < values_.size(); j++)
                    values_.set(j, Math.max(values_.get(j),
                            adjustedCallabilityPrices_.get(i)));
                break;
            default:
                QL_FAIL("unknown callability type");
        }
    }

    private void addCoupon(int i) {
        for (int j = 0; j < values_.size(); j++)
            values_.set(j, values_.get(j) + arguments_.couponAmounts.get(i));
    }
}
