package jquant.cashflows;

import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;

/**
 * Coupon paying a year-on-year inflation index.
 *
 * <p>Port of {@code YoYInflationCoupon} from
 * {@code ql/cashflows/yoyinflationcoupon.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/yoyinflationcoupon.hpp
 */
public class YoYInflationCoupon extends InflationCoupon {
    private final YoYInflationIndex yoyIndex_;
    private final CPI.InterpolationType interpolation_;
    protected final double gearing_;
    protected final double spread_;

    public YoYInflationCoupon(Date paymentDate,
                              double nominal,
                              Date startDate,
                              Date endDate,
                              int fixingDays,
                              YoYInflationIndex yoyIndex,
                              Period observationLag,
                              CPI.InterpolationType interpolation,
                              DayCounter dayCounter,
                              double gearing,
                              double spread,
                              Date refPeriodStart,
                              Date refPeriodEnd) {
        super(paymentDate, nominal, startDate, endDate, fixingDays,
                yoyIndex, observationLag, dayCounter, refPeriodStart, refPeriodEnd,
                new Date());
        this.yoyIndex_ = yoyIndex;
        this.interpolation_ = interpolation;
        this.gearing_ = gearing;
        this.spread_ = spread;
    }

    public YoYInflationCoupon(Date paymentDate,
                              double nominal,
                              Date startDate,
                              Date endDate,
                              int fixingDays,
                              YoYInflationIndex yoyIndex,
                              Period observationLag,
                              CPI.InterpolationType interpolation,
                              DayCounter dayCounter) {
        this(paymentDate, nominal, startDate, endDate, fixingDays, yoyIndex,
                observationLag, interpolation, dayCounter, 1.0, 0.0,
                new Date(), new Date());
    }

    public double gearing() {
        return gearing_;
    }

    public double spread() {
        return spread_;
    }

    @Override
    public double indexFixing() {
        return CPI.laggedYoYRate(yoyIndex(), accrualEndDate(),
                observationLag(), interpolation_);
    }

    public double adjustedFixing() {
        return (rate() - spread()) / gearing();
    }

    public YoYInflationIndex yoyIndex() {
        return yoyIndex_;
    }

    public CPI.InterpolationType interpolation() {
        return interpolation_;
    }

    @Override
    protected boolean checkPricerImpl(InflationCouponPricer pricer) {
        return pricer instanceof YoYInflationCouponPricer;
    }
}
