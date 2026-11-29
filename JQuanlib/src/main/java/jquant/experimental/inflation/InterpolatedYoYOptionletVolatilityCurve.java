package jquant.experimental.inflation;

import jquant.math.CommonUtil;
import jquant.math.Interpolation;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.termstructures.volatility.Sarb;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Interpolated flat-smile surface: interpolated in the time direction and
 * constant in the strike direction.
 *
 * <p>Port of {@code InterpolatedYoYOptionletVolatilityCurve} from
 * {@code ql/experimental/inflation/yoyinflationoptionletvolatilitystructure2.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/yoyinflationoptionletvolatilitystructure2.hpp
 */
public class InterpolatedYoYOptionletVolatilityCurve
        extends YoYOptionletVolatilitySurface
        implements InterpolatedNodes {

    // data representation chosen because the bootstrapper needs it
    protected final List<Date> dates_ = new ArrayList<>();
    protected final List<Double> times_ = new ArrayList<>();
    protected final List<Double> data_ = new ArrayList<>();
    protected Interpolation interpolation_;
    protected Interpolator interpolator_;
    protected final double minStrike_;
    protected final double maxStrike_;

    /**
     * Calculate the reference date based on the global evaluation date.
     *
     * <p>The dates are those of the volatility; there is no lag on the dates
     * but they are relative to a start date earlier than the reference date
     * as always for inflation.
     */
    public InterpolatedYoYOptionletVolatilityCurve(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            Frequency frequency,
            boolean indexIsInterpolated,
            List<Date> d,
            List<Double> v,
            double minStrike,
            double maxStrike) {
        this(settlementDays, cal, bdc, dc, lag, frequency,
                indexIsInterpolated, d, v, minStrike, maxStrike, new Linear());
    }

    public InterpolatedYoYOptionletVolatilityCurve(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            Frequency frequency,
            boolean indexIsInterpolated,
            List<Date> d,
            List<Double> v,
            double minStrike,
            double maxStrike,
            Interpolator i) {
        super(settlementDays, cal, bdc, dc, lag, frequency,
                indexIsInterpolated);
        QL_REQUIRE(d.size() == v.size(),
                "must have same number of dates and vols: "
                        + d.size() + " vs " + v.size());
        QL_REQUIRE(d.size() > 1,
                "must have at least two dates: " + d.size());

        interpolator_ = i;
        dates_.addAll(d);
        minStrike_ = minStrike;
        maxStrike_ = maxStrike;

        for (int j = 0; j < d.size(); j++) {
            times_.add(timeFromReference(dates_.get(j)));
            data_.add(v.get(j));
        }

        setupInterpolation();
        // set the base vol level to that predicted by the interpolation;
        // this is allowed by the extrapolation
        double baseTime = timeFromReference(baseDate());
        setBaseLevel(interpolation_.value(baseTime, true));
    }

    /**
     * Second constructor for when there is no data yet.  Protected because it
     * is only expected to be used by the piecewise versions.
     */
    protected InterpolatedYoYOptionletVolatilityCurve(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            Frequency frequency,
            boolean indexIsInterpolated,
            double minStrike,
            double maxStrike,
            double baseYoYVolatility) {
        this(settlementDays, cal, bdc, dc, lag, frequency,
                indexIsInterpolated, minStrike, maxStrike,
                baseYoYVolatility, new Linear());
    }

    protected InterpolatedYoYOptionletVolatilityCurve(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            Frequency frequency,
            boolean indexIsInterpolated,
            double minStrike,
            double maxStrike,
            double baseYoYVolatility,
            Interpolator i) {
        super(settlementDays, cal, bdc, dc, lag, frequency,
                indexIsInterpolated, Sarb.VolatilityType.ShiftedLognormal,
                0.0);
        interpolator_ = i;
        minStrike_ = minStrike;
        maxStrike_ = maxStrike;
        // don't have the data yet except for the base volatility;
        // must set to communicate with the bootstrap
        setBaseLevel(baseYoYVolatility);
    }

    @Override
    public double minStrike() {
        return minStrike_;
    }

    @Override
    public double maxStrike() {
        return maxStrike_;
    }

    @Override
    public Date maxDate() {
        return dates_.get(dates_.size() - 1);
    }

    @Override
    public List<Date> dates() {
        return dates_;
    }

    @Override
    public List<Double> times() {
        return times_;
    }

    @Override
    public List<Double> data() {
        return data_;
    }

    /** For this curve the strike is ignored because the smile is flat. */
    @Override
    protected double volatilityImpl(double t, double strike) {
        return interpolation_.value(t, false);
    }

    protected void setupInterpolation() {
        interpolation_ = interpolator_.interpolate(
                CommonUtil.toArray(times_), CommonUtil.toArray(data_));
    }

    /** Kept for interface completeness; the official class exposes it. */
    public Interpolator interpolator() {
        return interpolator_;
    }
}
