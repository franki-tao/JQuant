package jquant.termstructures.inflation;

import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;

import java.util.List;

/**
 * Linear interpolation of year-on-year inflation rates.
 *
 * <p>Java counterpart of the official typedef
 * {@code typedef InterpolatedYoYInflationCurve<Linear> YoYInflationCurve;}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/interpolatedyoyinflationcurve.hpp
 */
public class YoYInflationCurve extends InterpolatedYoYInflationCurve {

    public YoYInflationCurve(Date referenceDate,
                             List<Date> dates,
                             List<Double> rates,
                             Frequency frequency,
                             DayCounter dayCounter) {
        super(referenceDate, dates, rates, frequency, dayCounter, null, new Linear());
    }

    public YoYInflationCurve(Date referenceDate,
                             List<Date> dates,
                             List<Double> rates,
                             Frequency frequency,
                             DayCounter dayCounter,
                             Seasonality seasonality) {
        super(referenceDate, dates, rates, frequency, dayCounter, seasonality, new Linear());
    }

    public YoYInflationCurve(Date referenceDate,
                             List<Date> dates,
                             List<Double> rates,
                             Frequency frequency,
                             DayCounter dayCounter,
                             Seasonality seasonality,
                             Interpolator interpolator) {
        super(referenceDate, dates, rates, frequency, dayCounter, seasonality, interpolator);
    }
}
