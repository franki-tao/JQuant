package jquant.cashflows;

import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Capped or floored year-on-year inflation coupon.
 *
 * <p>Essentially a copy of the nominal version but taking a different index
 * and a set of pricers (not just one).  The payoff of a capped coupon is
 * {@code N*T*min(aL+b, C)}; the payoff of a floored coupon is
 * {@code N*T*max(aL+b, F)} and the one of a collared coupon is
 * {@code N*T*min(max(aL+b, F), C)}.
 *
 * <p>Port of {@code CappedFlooredYoYInflationCoupon} from
 * {@code ql/cashflows/capflooredinflationcoupon.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/capflooredinflationcoupon.hpp
 */
public class CappedFlooredYoYInflationCoupon extends YoYInflationCoupon {

    // data, we only use underlying_ if it was constructed that way
    protected YoYInflationCoupon underlying_;
    protected boolean isFloored_, isCapped_;
    protected double cap_, floor_;

    /** We may watch an underlying coupon... */
    public CappedFlooredYoYInflationCoupon(YoYInflationCoupon underlying,
                                           Double cap,
                                           Double floor) {
        super(underlying.date(),
                underlying.nominal(),
                underlying.accrualStartDate(),
                underlying.accrualEndDate(),
                underlying.fixingDays(),
                underlying.yoyIndex(),
                underlying.observationLag(),
                underlying.interpolation(),
                underlying.dayCounter(),
                underlying.gearing(),
                underlying.spread(),
                underlying.referencePeriodStart(),
                underlying.referencePeriodEnd());
        this.underlying_ = underlying;
        this.isFloored_ = false;
        this.isCapped_ = false;
        setCommon(cap, floor);
        registerWith(underlying);
    }

    /** ... or not. */
    public CappedFlooredYoYInflationCoupon(Date paymentDate,
                                           double nominal,
                                           Date startDate,
                                           Date endDate,
                                           int fixingDays,
                                           YoYInflationIndex index,
                                           Period observationLag,
                                           CPI.InterpolationType interpolation,
                                           DayCounter dayCounter,
                                           double gearing,
                                           double spread,
                                           Double cap,
                                           Double floor,
                                           Date refPeriodStart,
                                           Date refPeriodEnd) {
        super(paymentDate, nominal, startDate, endDate, fixingDays, index,
                observationLag, interpolation, dayCounter, gearing, spread,
                refPeriodStart, refPeriodEnd);
        this.underlying_ = null;
        this.isFloored_ = false;
        this.isCapped_ = false;
        setCommon(cap, floor);
    }

    private void setCommon(Double cap, Double floor) {
        boolean hasCap = cap != null && !Double.isNaN(cap);
        boolean hasFloor = floor != null && !Double.isNaN(floor);

        isCapped_ = false;
        isFloored_ = false;

        if (gearing_ > 0) {
            if (hasCap) {
                isCapped_ = true;
                cap_ = cap;
            }
            if (hasFloor) {
                floor_ = floor;
                isFloored_ = true;
            }
        } else {
            if (hasCap) {
                floor_ = cap;
                isFloored_ = true;
            }
            if (hasFloor) {
                isCapped_ = true;
                cap_ = floor;
            }
        }
        if (isCapped_ && isFloored_) {
            QL_REQUIRE(cap >= floor, "cap level (" + cap
                    + ") less than floor level (" + floor + ")");
        }
    }

    public void setPricer(YoYInflationCouponPricer pricer) {
        super.setPricer(pricer);
        if (underlying_ != null)
            underlying_.setPricer(pricer);
    }

    /** This returns the expected rate before cap and floor are applied. */
    public double underlyingRate() {
        return underlying_ != null ? underlying_.rate() : super.rate();
    }

    /** Swap(let) rate. */
    @Override
    public double rate() {
        double swapletRate = underlyingRate();

        InflationCouponPricer couponPricer = underlying_ != null
                ? underlying_.pricer() : pricer();

        if (isFloored_ || isCapped_)
            QL_REQUIRE(couponPricer != null, "pricer not set");

        double floorletRate = isFloored_
                ? couponPricer.floorletRate(effectiveFloor()) : 0.0;
        double capletRate = isCapped_
                ? couponPricer.capletRate(effectiveCap()) : 0.0;

        return swapletRate + floorletRate - capletRate;
    }

    public double cap() {
        if ((gearing_ > 0) && isCapped_)
            return cap_;
        if ((gearing_ < 0) && isFloored_)
            return floor_;
        return Double.NaN;
    }

    public double floor() {
        if ((gearing_ > 0) && isFloored_)
            return floor_;
        if ((gearing_ < 0) && isCapped_)
            return cap_;
        return Double.NaN;
    }

    /** Effective cap of fixing. */
    public double effectiveCap() {
        return (cap_ - spread()) / gearing();
    }

    /** Effective floor of fixing. */
    public double effectiveFloor() {
        return (floor_ - spread()) / gearing();
    }

    public boolean isCapped() {
        return isCapped_;
    }

    public boolean isFloored() {
        return isFloored_;
    }

    @Override
    public void update() {
        notifyObservers();
    }
}
