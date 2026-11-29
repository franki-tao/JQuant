package jquant.cashflows;

import jquant.Handle;
import jquant.Option;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.DAYS;

/**
 * Base pricer for capped/floored year-on-year inflation coupons.
 *
 * <p>Port of {@code YoYInflationCouponPricer} from
 * {@code ql/cashflows/inflationcouponpricer.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/inflationcouponpricer.hpp
 */
public class YoYInflationCouponPricer extends InflationCouponPricer {

    protected Handle<YoYOptionletVolatilitySurface> capletVol_;
    protected Handle<YieldTermStructure> nominalTermStructure_;
    protected YoYInflationCoupon coupon_;
    protected double gearing_;
    protected double spread_;
    protected double discount_ = 1.0;

    public YoYInflationCouponPricer() {
        this(new Handle<>(null, false), new Handle<>(null, false));
    }

    public YoYInflationCouponPricer(Handle<YieldTermStructure> nominalTermStructure) {
        this(new Handle<>(null, false), nominalTermStructure);
    }

    public YoYInflationCouponPricer(Handle<YoYOptionletVolatilitySurface> capletVol,
                                    Handle<YieldTermStructure> nominalTermStructure) {
        this.capletVol_ = capletVol == null ? new Handle<>(null, false) : capletVol;
        this.nominalTermStructure_ = nominalTermStructure == null
                ? new Handle<>(null, false) : nominalTermStructure;
        registerWith(capletVol_.get());
        registerWith(nominalTermStructure_.get());
    }

    public Handle<YoYOptionletVolatilitySurface> capletVolatility() {
        return capletVol_;
    }

    public Handle<YieldTermStructure> nominalTermStructure() {
        return nominalTermStructure_;
    }

    public void setCapletVolatility(Handle<YoYOptionletVolatilitySurface> capletVol) {
        QL_REQUIRE(!capletVol.empty(), "empty capletVol handle");
        capletVol_ = capletVol;
        registerWith(capletVol_.get());
    }

    @Override
    public double floorletPrice(double effectiveFloor) {
        double floorletPrice = optionletPrice(Option.Type.Put, effectiveFloor);
        return gearing_ * floorletPrice;
    }

    @Override
    public double capletPrice(double effectiveCap) {
        double capletPrice = optionletPrice(Option.Type.Call, effectiveCap);
        return gearing_ * capletPrice;
    }

    @Override
    public double floorletRate(double effectiveFloor) {
        return gearing_ * optionletRate(Option.Type.Put, effectiveFloor);
    }

    @Override
    public double capletRate(double effectiveCap) {
        return gearing_ * optionletRate(Option.Type.Call, effectiveCap);
    }

    protected double optionletPriceImp(Option.Type optionType,
                                       double strike,
                                       double forward,
                                       double stdDev) {
        QL_FAIL("you must implement this to get a vol-dependent price");
        return 0.0;
    }

    protected double optionletPrice(Option.Type optionType, double effStrike) {
        QL_REQUIRE(!Double.isNaN(discount_), "no nominal term structure provided");
        return optionletRate(optionType, effStrike)
                * coupon_.accrualPeriod() * discount_;
    }

    protected double optionletRate(Option.Type optionType, double effStrike) {
        Date fixingDate = coupon_.fixingDate();
        if (TimeUtils.leq(fixingDate, capletVolatility().currentLink().baseDate())) {
            // the amount is determined
            double a, b;
            if (optionType == Option.Type.Call) {
                a = coupon_.indexFixing();
                b = effStrike;
            } else {
                a = effStrike;
                b = coupon_.indexFixing();
            }
            return Math.max(a - b, 0.0);
        } else {
            // not yet determined, use the volatility surface
            QL_REQUIRE(!capletVolatility().empty(),
                    "missing optionlet volatility");

            double stdDev = Math.sqrt(capletVolatility().currentLink()
                    .totalVariance(fixingDate, effStrike, new Period(0, DAYS),
                            false));
            return optionletPriceImp(optionType, effStrike,
                    adjustedFixing(), stdDev);
        }
    }

    protected double adjustedFixing() {
        return adjustedFixing(Double.NaN);
    }

    protected double adjustedFixing(double fixing) {
        if (Double.isNaN(fixing))
            fixing = coupon_.indexFixing();

        // no adjustment
        return fixing;
    }

    @Override
    public void initialize(InflationCoupon coupon) {
        QL_REQUIRE(coupon instanceof YoYInflationCoupon,
                "year-on-year inflation coupon needed");
        coupon_ = (YoYInflationCoupon) coupon;
        gearing_ = coupon_.gearing();
        spread_ = coupon_.spread();
        paymentDate_ = coupon_.date();

        // past or future fixing is managed in YoYInflationIndex::fixing()
        discount_ = 1.0;
        if (nominalTermStructure_.empty()) {
            // allow to extract rates, but mark the discount as invalid for prices
            discount_ = Double.NaN;
        } else {
            if (TimeUtils.greater(paymentDate_,
                    nominalTermStructure_.currentLink().referenceDate()))
                discount_ = nominalTermStructure_.currentLink().discount(paymentDate_);
        }
    }

    @Override
    public double swapletPrice() {
        QL_REQUIRE(!Double.isNaN(discount_), "no nominal term structure provided");
        return swapletRate() * coupon_.accrualPeriod() * discount_;
    }

    @Override
    public double swapletRate() {
        return gearing_ * adjustedFixing() + spread_;
    }
}
