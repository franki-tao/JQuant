package jquant.cashflows;

import jquant.Handle;
import jquant.Settings;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.CPIVolatilitySurface;
import jquant.time.Date;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base pricer for CPI coupons. Swaplets are fully supported; the
 * volatility-dependent optionlets are left to derived classes.
 *
 * <p>Port of {@code CPICouponPricer} from
 * {@code ql/cashflows/cpicouponpricer.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/cpicouponpricer.hpp
 */
public class CPICouponPricer extends InflationCouponPricer {

    protected Handle<CPIVolatilitySurface> capletVol_;
    protected Handle<YieldTermStructure> nominalTermStructure_;
    protected CPICoupon coupon_;
    protected double gearing_;
    protected double discount_;

    public CPICouponPricer() {
        this(new Handle<YieldTermStructure>(null, false));
    }

    public CPICouponPricer(Handle<YieldTermStructure> nominalTermStructure) {
        this.capletVol_ = new Handle<CPIVolatilitySurface>(null, false);
        this.nominalTermStructure_ = nominalTermStructure == null
                ? new Handle<YieldTermStructure>(null, false) : nominalTermStructure;
        registerWith(nominalTermStructure_.get());
    }

    public CPICouponPricer(Handle<CPIVolatilitySurface> capletVol,
                           Handle<YieldTermStructure> nominalTermStructure) {
        this.capletVol_ = capletVol == null ? new Handle<CPIVolatilitySurface>(null, false) : capletVol;
        this.nominalTermStructure_ = nominalTermStructure == null
                ? new Handle<YieldTermStructure>(null, false) : nominalTermStructure;
        registerWith(capletVol_.get());
        registerWith(nominalTermStructure_.get());
    }

    public Handle<CPIVolatilitySurface> capletVolatility() {
        return capletVol_;
    }

    public Handle<YieldTermStructure> nominalTermStructure() {
        return nominalTermStructure_;
    }

    public void setCapletVolatility(Handle<CPIVolatilitySurface> capletVol) {
        QL_REQUIRE(capletVol != null && !capletVol.empty(),
                "empty capletVol handle");
        capletVol_ = capletVol;
        registerWith(capletVol_.get());
    }

    @Override
    public double floorletPrice(double effectiveFloor) {
        double floorletPrice = optionletPrice(false, effectiveFloor);
        return gearing_ * floorletPrice;
    }

    @Override
    public double capletPrice(double effectiveCap) {
        double capletPrice = optionletPrice(true, effectiveCap);
        return gearing_ * capletPrice;
    }

    @Override
    public double floorletRate(double effectiveFloor) {
        return gearing_ * optionletRate(false, effectiveFloor);
    }

    @Override
    public double capletRate(double effectiveCap) {
        return gearing_ * optionletRate(true, effectiveCap);
    }

    /**
     * Derived classes implement this to get a volatility-dependent price.
     * The official name is misleading: this returns the optionlet rate.
     */
    protected double optionletPriceImp(boolean isCall,
                                       double strike,
                                       double forward,
                                       double stdDev) {
        QL_FAIL("you must implement this to get a vol-dependent price");
        return 0.0;
    }

    protected double optionletPrice(boolean isCall, double effStrike) {
        QL_REQUIRE(!Double.isNaN(discount_),
                "no nominal term structure provided");
        return optionletRate(isCall, effStrike)
                * coupon_.accrualPeriod() * discount_;
    }

    protected double optionletRate(boolean isCall, double effStrike) {
        Date fixingDate = coupon_.fixingDate();
        if (TimeUtils.leq(fixingDate,
                Settings.instance.evaluationDate().Date())) {
            // the amount is determined
            double a, b;
            if (isCall) {
                a = coupon_.indexFixing();
                b = effStrike;
            } else {
                a = effStrike;
                b = coupon_.indexFixing();
            }
            return Math.max(a - b, 0.0);
        } else {
            // not yet determined, use the derived-class formula
            QL_REQUIRE(!capletVolatility().empty(),
                    "missing optionlet volatility");
            double stdDev = Math.sqrt(capletVolatility().currentLink()
                    .totalVariance(fixingDate, effStrike,
                            new jquant.time.Period(-1, jquant.time.TimeUnit.DAYS),
                            false));
            return optionletPriceImp(isCall, effStrike,
                    coupon_.indexRatio(coupon_.accrualEndDate()), stdDev);
        }
    }

    @Override
    public void initialize(InflationCoupon coupon) {
        QL_REQUIRE(coupon instanceof CPICoupon,
                "pricer given is wrong type");
        coupon_ = (CPICoupon) coupon;
        gearing_ = coupon_.fixedRate();
        paymentDate_ = coupon_.date();

        // past or future fixings are managed by the index
        discount_ = 1.0;
        if (nominalTermStructure_.empty()) {
            // allow rate extraction, mark the discount invalid for prices
            discount_ = Double.NaN;
        } else {
            if (TimeUtils.greater(paymentDate_,
                    nominalTermStructure_.currentLink().referenceDate()))
                discount_ = nominalTermStructure_.currentLink()
                        .discount(paymentDate_);
        }
    }

    @Override
    public double swapletPrice() {
        QL_REQUIRE(!Double.isNaN(discount_),
                "no nominal term structure provided");
        return swapletRate() * coupon_.accrualPeriod() * discount_;
    }

    @Override
    public double swapletRate() {
        return accruedRate(coupon_.accrualEndDate());
    }

    public double accruedRate(Date settlementDate) {
        return gearing_ * coupon_.indexRatio(settlementDate);
    }
}
