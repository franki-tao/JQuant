package jquant.termstructures.volatility.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.volatility.Sarb;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;

/**
 * Constant surface, no K or T dependence.
 *
 * <p>Port of {@code ConstantYoYOptionletVolatility} from
 * {@code ql/termstructures/volatility/inflation/yoyinflationoptionletvolatilitystructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/volatility/inflation/yoyinflationoptionletvolatilitystructure.hpp
 */
public class ConstantYoYOptionletVolatility extends YoYOptionletVolatilitySurface {
    private final Handle<Quote> volatility_;
    private final double minStrike_, maxStrike_;

    public ConstantYoYOptionletVolatility(double v,
                                          int settlementDays,
                                          Calendar cal,
                                          BusinessDayConvention bdc,
                                          DayCounter dc,
                                          Period observationLag,
                                          Frequency frequency,
                                          boolean indexIsInterpolated) {
        this(v, settlementDays, cal, bdc, dc, observationLag, frequency,
                indexIsInterpolated, -1.0, 100.0,
                Sarb.VolatilityType.ShiftedLognormal, 0.0);
    }

    public ConstantYoYOptionletVolatility(double v,
                                          int settlementDays,
                                          Calendar cal,
                                          BusinessDayConvention bdc,
                                          DayCounter dc,
                                          Period observationLag,
                                          Frequency frequency,
                                          boolean indexIsInterpolated,
                                          double minStrike,
                                          double maxStrike,
                                          Sarb.VolatilityType volType,
                                          double displacement) {
        this(new Handle<>(new SimpleQuote(v), true), settlementDays, cal, bdc,
                dc, observationLag, frequency, indexIsInterpolated,
                minStrike, maxStrike, volType, displacement);
    }

    public ConstantYoYOptionletVolatility(Handle<Quote> v,
                                          int settlementDays,
                                          Calendar cal,
                                          BusinessDayConvention bdc,
                                          DayCounter dc,
                                          Period observationLag,
                                          Frequency frequency,
                                          boolean indexIsInterpolated) {
        this(v, settlementDays, cal, bdc, dc, observationLag, frequency,
                indexIsInterpolated, -1.0, 100.0,
                Sarb.VolatilityType.ShiftedLognormal, 0.0);
    }

    public ConstantYoYOptionletVolatility(Handle<Quote> v,
                                          int settlementDays,
                                          Calendar cal,
                                          BusinessDayConvention bdc,
                                          DayCounter dc,
                                          Period observationLag,
                                          Frequency frequency,
                                          boolean indexIsInterpolated,
                                          double minStrike,
                                          double maxStrike,
                                          Sarb.VolatilityType volType,
                                          double displacement) {
        super(settlementDays, cal, bdc, dc, observationLag, frequency,
                indexIsInterpolated, volType, displacement);
        this.volatility_ = v;
        this.minStrike_ = minStrike;
        this.maxStrike_ = maxStrike;
        registerWith(volatility_.get());
    }

    @Override
    public Date maxDate() {
        return Date.maxDate();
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
    protected double volatilityImpl(double length, double strike) {
        return volatility_.currentLink().value();
    }
}
