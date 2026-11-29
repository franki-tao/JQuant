package jquant.termstructures.inflation;

import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.time.TimeUnit.DAYS;

/**
 * Base class for year-on-year inflation term structures.
 *
 * <p>Port of {@code YoYInflationTermStructure} from
 * {@code ql/termstructures/inflationtermstructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.cpp
 */
public abstract class YoYInflationTermStructure extends InflationTermStructure {

    public YoYInflationTermStructure(Date baseDate,
                                     double baseYoYRate,
                                     Frequency frequency,
                                     DayCounter dayCounter,
                                     Seasonality seasonality) {
        super(baseDate, frequency, dayCounter, seasonality, baseYoYRate);
    }

    public YoYInflationTermStructure(Date referenceDate,
                                     Date baseDate,
                                     double baseYoYRate,
                                     Frequency frequency,
                                     DayCounter dayCounter,
                                     Seasonality seasonality) {
        super(referenceDate, baseDate, frequency, dayCounter, seasonality, baseYoYRate);
    }

    public YoYInflationTermStructure(int settlementDays,
                                     Calendar calendar,
                                     Date baseDate,
                                     double baseYoYRate,
                                     Frequency frequency,
                                     DayCounter dayCounter,
                                     Seasonality seasonality) {
        super(settlementDays, calendar, baseDate, frequency, dayCounter, seasonality,
                baseYoYRate);
    }

    public double yoyRate(Date d) {
        return yoyRate(d, false);
    }

    /**
     * Year-on-year inflation rate.  This does not return the year-on-year
     * swap (YYIIS) rate.
     */
    public double yoyRate(Date d, boolean extrapolate) {
        return yoyRate(d, new Period(0, DAYS), false, extrapolate);
    }

    public double yoyRate(Date d,
                          Period instObsLag,
                          boolean forceLinearInterpolation,
                          boolean extrapolate) {
        Period useLag = lagOrZero(instObsLag);

        double yoyRate;
        if (forceLinearInterpolation) {
            Inflation.InflationPeriod dd =
                    Inflation.inflationPeriod(d.substract(useLag), frequency());
            dd = new Inflation.InflationPeriod(dd.first, dd.second.add(1));
            double dp = TimeUtils.daysBetween(dd.first, dd.second);
            double dt = TimeUtils.daysBetween(dd.first, d.substract(useLag));
            // if we are interpolating we only check the exact point
            // this prevents falling off the end at curve maturity
            checkRange(d, extrapolate);
            double t1 = timeFromReference(dd.first);
            double t2 = timeFromReference(dd.second);
            double y1 = yoyRateImpl(t1);
            double y2 = yoyRateImpl(t2);
            yoyRate = y1 + (y2 - y1) * (dt / dp);
        } else {
            Inflation.InflationPeriod dd =
                    Inflation.inflationPeriod(d.substract(useLag), frequency());
            checkRange(dd.first, extrapolate);
            double t = timeFromReference(dd.first);
            yoyRate = yoyRateImpl(t);
        }

        if (hasSeasonality())
            yoyRate = seasonality().correctYoYRate(d.substract(useLag), yoyRate, this);
        return yoyRate;
    }

    public double yoyRate(double t) {
        return yoyRate(t, false);
    }

    public double yoyRate(double t, boolean extrapolate) {
        checkRange(t, extrapolate);
        return yoyRateImpl(t);
    }

    protected abstract double yoyRateImpl(double t);
}
