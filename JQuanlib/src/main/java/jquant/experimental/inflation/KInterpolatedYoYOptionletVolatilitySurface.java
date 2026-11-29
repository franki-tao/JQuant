package jquant.experimental.inflation;

import jquant.math.CommonUtil;
import jquant.math.Interpolation;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.pricingengines.inflation.YoYInflationCapFloorEngine;
import jquant.termstructures.volatility.Sarb;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUnit;

import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Strike-interpolated YoY optionlet volatility.
 *
 * <p>The stripper provides curves in the time direction along each strike.
 * We do not know whether this is interpolating or fitting in the time
 * direction.  Our strike direction interpolations are not model fitting.
 *
 * <p>Port of {@code KInterpolatedYoYOptionletVolatilitySurface} from
 * {@code ql/experimental/inflation/kinterpolatedyoyoptionletvolatilitysurface.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/kinterpolatedyoyoptionletvolatilitysurface.hpp
 */
public class KInterpolatedYoYOptionletVolatilitySurface
        extends YoYOptionletVolatilitySurface {

    private final YoYCapFloorTermPriceSurface capFloorPrices_;
    private final YoYInflationCapFloorEngine yoyInflationCouponPricer_;
    private final YoYOptionletStripper yoyOptionletStripper_;

    private final Interpolator factory1D_;
    private final double slope_;
    private boolean lastDateisSet_ = false;
    private Date lastDate_;
    private Interpolation tempKinterpolation_;
    private YoYOptionletStripper.Slice slice_;

    public KInterpolatedYoYOptionletVolatilitySurface(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            YoYCapFloorTermPriceSurface capFloorPrices,
            YoYInflationCapFloorEngine pricer,
            YoYOptionletStripper yoyOptionletStripper,
            double slope) {
        this(settlementDays, cal, bdc, dc, lag, capFloorPrices, pricer,
                yoyOptionletStripper, slope, new Linear());
    }

    public KInterpolatedYoYOptionletVolatilitySurface(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            YoYCapFloorTermPriceSurface capFloorPrices,
            YoYInflationCapFloorEngine pricer,
            YoYOptionletStripper yoyOptionletStripper,
            double slope,
            Interpolator interpolator) {
        this(settlementDays, cal, bdc, dc, lag, capFloorPrices, pricer,
                yoyOptionletStripper, slope, interpolator,
                Sarb.VolatilityType.ShiftedLognormal, 0.0);
    }

    public KInterpolatedYoYOptionletVolatilitySurface(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            YoYCapFloorTermPriceSurface capFloorPrices,
            YoYInflationCapFloorEngine pricer,
            YoYOptionletStripper yoyOptionletStripper,
            double slope,
            Interpolator interpolator,
            Sarb.VolatilityType volType,
            double displacement) {
        super(settlementDays, cal, bdc, dc, lag,
                capFloorPrices.yoyIndex().frequency(), false,
                volType, displacement);
        capFloorPrices_ = capFloorPrices;
        yoyInflationCouponPricer_ = pricer;
        yoyOptionletStripper_ = yoyOptionletStripper;
        factory1D_ = interpolator;
        slope_ = slope;
        performCalculations();
    }

    @Override
    public Date maxDate() {
        int n = capFloorPrices_.maturities().size();
        return referenceDate().add(capFloorPrices_.maturities().get(n - 1));
    }

    @Override
    public double minStrike() {
        return capFloorPrices_.strikes().get(0);
    }

    @Override
    public double maxStrike() {
        return capFloorPrices_.strikes()
                .get(capFloorPrices_.strikes().size() - 1);
    }

    protected void performCalculations() {
        // slope is the assumption on the initial caplet volatility change
        yoyOptionletStripper_.initialize(capFloorPrices_,
                yoyInflationCouponPricer_, slope_);
    }

    protected double volatilityImpl(Date d, double strike) {
        updateSlice(d);
        if (this.allowsExtrapolation())
            tempKinterpolation_.enableExtrapolation();
        return tempKinterpolation_.value(strike, false);
    }

    public YoYOptionletStripper.Slice Dslice(Date d) {
        updateSlice(d);
        return slice_;
    }

    @Override
    protected double volatilityImpl(double length, double strike) {
        int years = (int) Math.floor(length);
        int days = (int) Math.floor((length - years) * 365.0);
        Date d = referenceDate().add(new Period(years, TimeUnit.YEARS))
                .add(new Period(days, TimeUnit.DAYS));
        return volatilityImpl(d, strike);
    }

    private void updateSlice(Date d) {
        if (!lastDateisSet_ || !d.equals(lastDate_)) {
            slice_ = yoyOptionletStripper_.slice(d);

            List<Double> strikes = slice_.first;
            List<Double> vols = slice_.second;
            tempKinterpolation_ = factory1D_.interpolate(
                    CommonUtil.toArray(strikes), CommonUtil.toArray(vols));
            lastDateisSet_ = true;
            lastDate_ = d;
        }
    }
}
