package jquant.termstructures.inflation;

import jquant.math.Interpolation;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.TimeUtils;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close;

/**
 * Interpolation storage shared by the interpolated and piecewise inflation
 * curves: dates, times, data, interpolator and the current interpolation.
 *
 * <p>In QuantLib the bootstrapper builds a temporary interpolation over
 * iterators into the curve's own {@code times_} and {@code data_} vectors, so
 * that {@code interpolation_.update()} sees later changes.  The JQuant
 * interpolators take arrays by reference but cannot take a prefix of an array,
 * so this class rebuilds the interpolation from copies whenever the data
 * changes.  This is the documented adaptation of
 * {@code detail::interpolateWithoutUpdate}.
 */
public final class InflationCurveData {
    List<Date> dates_ = new ArrayList<>();
    double[] times_ = new double[0];
    double[] data_ = new double[0];
    Interpolation interpolation_;
    Interpolator interpolator_ = new Linear();
    Date maxDate_ = null;

    void setupTimes(List<Date> dates, Date referenceDate, DayCounter dayCounter) {
        times_ = new double[dates.size()];
        if (dates.isEmpty())
            return;
        times_[0] = dayCounter.yearFraction(referenceDate, dates.get(0),
                new Date(), new Date());
        for (int i = 1; i < dates.size(); i++) {
            QL_REQUIRE(TimeUtils.greater(dates.get(i), dates.get(i - 1)),
                    "dates not sorted: " + dates.get(i) + " passed after "
                            + dates.get(i - 1));

            times_[i] = dayCounter.yearFraction(referenceDate, dates.get(i),
                    new Date(), new Date());
            QL_REQUIRE(!close(times_[i], times_[i - 1]),
                    "two passed dates (" + dates.get(i - 1) + " and " + dates.get(i)
                            + ") correspond to the same time "
                            + "under this curve's day count convention (" + dayCounter + ")");
        }
    }

    void setupInterpolation() {
        rebuildInterpolation(data_.length);
    }

    void rebuildInterpolation(int size) {
        rebuildInterpolation(interpolator_, size);
    }

    void rebuildInterpolation(Interpolator interpolator, int size) {
        if (size < interpolator.getRequiredPoints())
            throw new IllegalArgumentException("not enough points to interpolate");
        interpolation_ = interpolator.interpolate(
                Arrays.copyOf(times_, size), Arrays.copyOf(data_, size));
    }

    List<Map.Entry<Date, Double>> nodes() {
        List<Map.Entry<Date, Double>> result = new ArrayList<>(dates_.size());
        for (int i = 0; i < dates_.size(); i++)
            result.add(new AbstractMap.SimpleImmutableEntry<>(dates_.get(i), data_[i]));
        return result;
    }
}
