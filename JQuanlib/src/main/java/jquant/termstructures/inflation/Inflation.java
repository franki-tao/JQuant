package jquant.termstructures.inflation;

import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Inflation date/time utilities.
 *
 * <p>Port of the free functions {@code inflationPeriod} and
 * {@code inflationYearFraction} from
 * {@code ql/termstructures/inflationtermstructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.cpp
 */
public final class Inflation {
    private Inflation() {
    }

    /** The first and last day of an inflation period, as the official pair. */
    public static final class InflationPeriod {
        public final Date first;
        public final Date second;

        public InflationPeriod(Date first, Date second) {
            this.first = first;
            this.second = second;
        }
    }

    /** Utility function giving the inflation period for a given date. */
    public static InflationPeriod inflationPeriod(Date d, Frequency frequency) {
        Month month = d.month();
        int year = d.year();

        Month startMonth;
        Month endMonth;
        switch (frequency) {
            case ANNUAL:
            case SEMIANNUAL:
            case EVERY_FOURTH_MONTH:
            case QUARTERLY:
            case BIMONTHLY: {
                int nMonths = 12 / frequency.getValue();
                startMonth = Month.fromValue(month.getValue() - (month.getValue() - 1) % nMonths);
                endMonth = Month.fromValue(startMonth.getValue() + nMonths - 1);
            }
            break;
            case MONTHLY:
                startMonth = endMonth = month;
                break;
            default:
                QL_FAIL("Frequency not handled: " + frequency);
                throw new IllegalArgumentException("Frequency not handled: " + frequency);
        }

        return new InflationPeriod(new Date(1, startMonth, year),
                Date.endOfMonth(new Date(1, endMonth, year)));
    }

    /**
     * Utility function giving the time between two dates depending on
     * index frequency and interpolation, and a day counter.
     */
    public static double inflationYearFraction(Frequency f,
                                               boolean indexIsInterpolated,
                                               DayCounter dayCounter,
                                               Date d1,
                                               Date d2) {
        double t;
        if (indexIsInterpolated) {
            // N.B. we do not use linear interpolation between flat
            // fixing forecasts for forecasts.  This avoids awkwardnesses
            // when bootstrapping the inflation curve.
            t = dayCounter.yearFraction(d1, d2);
        } else {
            // I.e. fixing is constant for the whole inflation period.
            // Use the value for half way along the period.
            // But the inflation time is the time between period starts
            InflationPeriod limD1 = inflationPeriod(d1, f);
            InflationPeriod limD2 = inflationPeriod(d2, f);
            t = dayCounter.yearFraction(limD1.first, limD2.first);
        }
        return t;
    }
}
