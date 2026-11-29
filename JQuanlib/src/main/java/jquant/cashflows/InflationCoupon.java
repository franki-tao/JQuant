package jquant.cashflows;

import jquant.Handle;
import jquant.Settings;
import jquant.indexes.inflation.InflationIndex;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.DAYS;

/**
 * Base inflation-coupon class.
 *
 * <p>Port of {@code InflationCoupon} from
 * {@code ql/cashflows/inflationcoupon.hpp/.cpp}.  The day counter is usually
 * the one of the inflation term structure the index uses for forecasting.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/inflationcoupon.hpp
 */
public abstract class InflationCoupon extends Coupon {
    protected InflationCouponPricer pricer_;
    protected final InflationIndex index_;
    protected final Period observationLag_;
    protected final DayCounter dayCounter_;
    protected final int fixingDays_;
    protected double rate_ = Double.NaN;

    public InflationCoupon(Date paymentDate,
                           double nominal,
                           Date startDate,
                           Date endDate,
                           int fixingDays,
                           InflationIndex index,
                           Period observationLag,
                           DayCounter dayCounter,
                           Date refPeriodStart,
                           Date refPeriodEnd,
                           Date exCouponDate) {
        super(paymentDate, nominal, startDate, endDate,
                refPeriodStart, refPeriodEnd, exCouponDate);
        this.index_ = index;
        this.observationLag_ = observationLag;
        this.dayCounter_ = dayCounter;
        this.fixingDays_ = fixingDays;
        registerWith(index_);
        registerWith(Settings.instance.evaluationDate());
    }

    @Override
    public double amount() {
        return rate() * accrualPeriod() * nominal();
    }

    public double price(Handle<YieldTermStructure> discountingCurve) {
        return amount() * discountingCurve.currentLink().discount(date());
    }

    @Override
    public DayCounter dayCounter() {
        return dayCounter_;
    }

    @Override
    public double accruedAmount(Date d) {
        if (jquant.time.TimeUtils.leq(d, accrualStartDate_) || jquant.time.TimeUtils.greater(d, paymentDate_)) {
            return 0.0;
        } else {
            return nominal() * rate() * accruedPeriod(d);
        }
    }

    @Override
    public double rate() {
        calculate();
        return rate_;
    }

    @Override
    public void performCalculations() {
        QL_REQUIRE(pricer_ != null, "pricer not set");
        pricer_.initialize(this);
        rate_ = pricer_.swapletRate();
    }

    public Date fixingDate() {
        // fixing calendar is usually the null calendar for inflation indices
        return index_.fixingCalendar().advance(
                refPeriodEnd_.substract(observationLag_),
                -fixingDays_, DAYS, BusinessDayConvention.MODIFIED_PRECEDING);
    }

    public double indexFixing() {
        return index_.fixing(fixingDate());
    }

    public InflationIndex index() {
        return index_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    public int fixingDays() {
        return fixingDays_;
    }

    public void setPricer(InflationCouponPricer pricer) {
        QL_REQUIRE(checkPricerImpl(pricer), "pricer given is wrong type");
        if (pricer_ != null)
            unregisterWith(pricer_);
        pricer_ = pricer;
        if (pricer_ != null)
            registerWith(pricer_);
        update();
    }

    public InflationCouponPricer pricer() {
        return pricer_;
    }

    protected abstract boolean checkPricerImpl(InflationCouponPricer pricer);
}
