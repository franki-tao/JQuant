package jquant.termstructures.inflation;

import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.time.TimeUnit.DAYS;

/**
 * Interface for zero inflation term structures.
 *
 * <p>Port of {@code ZeroInflationTermStructure} from
 * {@code ql/termstructures/inflationtermstructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.cpp
 */
public abstract class ZeroInflationTermStructure extends InflationTermStructure {

    public ZeroInflationTermStructure(Date baseDate,
                                      Frequency frequency,
                                      DayCounter dayCounter,
                                      Seasonality seasonality) {
        super(baseDate, frequency, dayCounter, seasonality, null);
    }

    public ZeroInflationTermStructure(Date referenceDate,
                                      Date baseDate,
                                      Frequency frequency,
                                      DayCounter dayCounter,
                                      Seasonality seasonality) {
        super(referenceDate, baseDate, frequency, dayCounter, seasonality, null);
    }

    public ZeroInflationTermStructure(int settlementDays,
                                      Calendar calendar,
                                      Date baseDate,
                                      Frequency frequency,
                                      DayCounter dayCounter,
                                      Seasonality seasonality) {
        super(settlementDays, calendar, baseDate, frequency, dayCounter, seasonality, null);
    }

    public double zeroRate(Date d) {
        return zeroRate(d, false);
    }

    /**
     * Zero-coupon inflation rate.  The zero term structure uses yearly
     * compounding, which is assumed for ZCIIS instrument quotes.
     */
    public double zeroRate(Date d, boolean extrapolate) {
        return zeroRate(d, new Period(0, DAYS), false, extrapolate);
    }

    public double zeroRate(Date d,
                           Period instObsLag,
                           boolean forceLinearInterpolation,
                           boolean extrapolate) {
        Period useLag = lagOrZero(instObsLag);

        double zeroRate;
        if (forceLinearInterpolation) {
            Inflation.InflationPeriod dd =
                    Inflation.inflationPeriod(d.substract(useLag), frequency());
            dd = new Inflation.InflationPeriod(dd.first, dd.second.add(1));
            double dp = TimeUtils.daysBetween(dd.first, dd.second);
            double dt = TimeUtils.daysBetween(dd.first, d);
            // if we are interpolating we only check the exact point
            // this prevents falling off the end at curve maturity
            checkRange(d, extrapolate);
            double t1 = timeFromReference(dd.first);
            double t2 = timeFromReference(dd.second);
            double z1 = zeroRateImpl(t1);
            double z2 = zeroRateImpl(t2);
            zeroRate = z1 + (z2 - z1) * (dt / dp);
        } else {
            Inflation.InflationPeriod dd =
                    Inflation.inflationPeriod(d.substract(useLag), frequency());
            checkRange(dd.first, extrapolate);
            double t = timeFromReference(dd.first);
            zeroRate = zeroRateImpl(t);
        }

        if (hasSeasonality())
            zeroRate = seasonality().correctZeroRate(d.substract(useLag), zeroRate, this);
        return zeroRate;
    }

    public double zeroRate(double t) {
        return zeroRate(t, false);
    }

    public double zeroRate(double t, boolean extrapolate) {
        checkRange(t, extrapolate);
        return zeroRateImpl(t);
    }

    protected abstract double zeroRateImpl(double t);
}
