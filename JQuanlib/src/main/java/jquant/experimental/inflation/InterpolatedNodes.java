package jquant.experimental.inflation;

import jquant.time.Date;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Common interface for interpolated curves that expose their calibrated
 * nodes.
 *
 * <p>Port of {@code InterpolatedNodes} from
 * {@code ql/termstructures/interpolatedcurve.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/interpolatedcurve.hpp
 */
public interface InterpolatedNodes {

    /** Node dates, including the reference date. */
    List<Date> dates();

    /** Node times, including the reference time. */
    List<Double> times();

    /** Node values in the trait space of the curve. */
    List<Double> data();

    /** Pairs of (date, value) from {@link #dates()} and {@link #data()}. */
    default List<Map.Entry<Date, Double>> nodes() {
        List<Date> dates = dates();
        List<Double> data = data();
        List<Map.Entry<Date, Double>> result = new ArrayList<>(dates.size());
        for (int i = 0; i < dates.size(); i++)
            result.add(new AbstractMap.SimpleImmutableEntry<>(dates.get(i),
                    data.get(i)));
        return result;
    }
}
