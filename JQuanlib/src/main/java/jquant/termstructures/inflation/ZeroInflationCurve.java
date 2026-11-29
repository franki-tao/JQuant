package jquant.termstructures.inflation;

import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;

import java.util.List;

/**
 * Linear interpolation of zero inflation rates.
 *
 * <p>Java counterpart of the official typedef
 * {@code typedef InterpolatedZeroInflationCurve<Linear> ZeroInflationCurve;}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/interpolatedzeroinflationcurve.hpp
 */
public class ZeroInflationCurve extends InterpolatedZeroInflationCurve {

    public ZeroInflationCurve(Date referenceDate,
                              List<Date> dates,
                              List<Double> rates,
                              Frequency frequency,
                              DayCounter dayCounter) {
        super(referenceDate, dates, rates, frequency, dayCounter, null, new Linear());
    }

    public ZeroInflationCurve(Date referenceDate,
                              List<Date> dates,
                              List<Double> rates,
                              Frequency frequency,
                              DayCounter dayCounter,
                              Seasonality seasonality) {
        super(referenceDate, dates, rates, frequency, dayCounter, seasonality, new Linear());
    }

    public ZeroInflationCurve(Date referenceDate,
                              List<Date> dates,
                              List<Double> rates,
                              Frequency frequency,
                              DayCounter dayCounter,
                              Seasonality seasonality,
                              Interpolator interpolator) {
        super(referenceDate, dates, rates, frequency, dayCounter, seasonality, interpolator);
    }
}
