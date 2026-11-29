package jquant.termstructures.credit;

import jquant.math.Interpolation;
import jquant.math.interpolations.impl.Interpolator;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close;

/**
 * Interpolation storage shared by the default-probability bootstrap and the
 * probability traits: dates, times, data, and the current interpolation.
 *
 * <p>In QuantLib the bootstrapper builds a temporary interpolation over
 * iterators into the curve's own {@code times_} and {@code data_} vectors, so
 * that {@code interpolation_.update()} sees later changes. The JQuant
 * interpolators take arrays by reference but cannot take a prefix of an
 * array, so this class rebuilds the interpolation from copies whenever the
 * data changes, as in {@link jquant.termstructures.inflation.InflationCurveData}.
 */
public final class DefaultProbabilityCurveData {
    List<Date> dates_ = new ArrayList<>();
    double[] times_ = new double[0];
    double[] data_ = new double[0];
    Interpolation interpolation_;
    Date maxDate_ = null;

    void setupTimes(List<Date> dates, Date referenceDate,
                    DayCounter dayCounter) {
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
                    "two passed dates (" + dates.get(i - 1) + " and "
                            + dates.get(i) + ") correspond to the same time "
                            + "under this curve's day count convention ("
                            + dayCounter + ")");
        }
    }

    void rebuildInterpolation(Interpolator interpolator, int size) {
        if (size < interpolator.getRequiredPoints())
            throw new IllegalArgumentException(
                    "not enough points to interpolate");
        interpolation_ = interpolator.interpolate(
                Arrays.copyOf(times_, size), Arrays.copyOf(data_, size));
    }
}
