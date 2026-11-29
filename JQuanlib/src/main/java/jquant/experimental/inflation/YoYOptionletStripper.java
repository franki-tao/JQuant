package jquant.experimental.inflation;

import jquant.pricingengines.inflation.YoYInflationCapFloorEngine;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Period;

import java.util.List;

/**
 * Interface for inflation cap stripping, i.e. from price surfaces.
 *
 * <p>Strippers return strike slices of the volatility surface at a given
 * time.  In {@link #initialize} they actually do the stripping along each
 * strike.
 *
 * <p>Port of {@code YoYOptionletStripper} from
 * {@code ql/experimental/inflation/yoyoptionletstripper.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/yoyoptionletstripper.hpp
 */
public abstract class YoYOptionletStripper {

    /** Pair of strikes and volatilities, as the official {@code std::pair}. */
    public static class Slice {
        public final List<Double> first;
        public final List<Double> second;

        public Slice(List<Double> first, List<Double> second) {
            this.first = first;
            this.second = second;
        }
    }

    public abstract void initialize(YoYCapFloorTermPriceSurface surface,
                                    YoYInflationCapFloorEngine pricer,
                                    double slope);

    public abstract double minStrike();

    public abstract double maxStrike();

    public abstract List<Double> strikes();

    public abstract Slice slice(Date d);

    protected YoYCapFloorTermPriceSurface surface_;
    protected YoYInflationCapFloorEngine pricer_;
    protected Period lag_;
    protected Frequency frequency_;
    protected boolean indexIsInterpolated_;
}
