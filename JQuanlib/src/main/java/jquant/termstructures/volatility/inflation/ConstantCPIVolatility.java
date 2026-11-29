package jquant.termstructures.volatility.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.quotes.SimpleQuote;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;

/**
 * Constant CPI volatility surface, no strike or time dependence.
 *
 * <p>Port of {@code ConstantCPIVolatility} from
 * {@code ql/termstructures/volatility/inflation/constantcpivolatility.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/volatility/inflation/constantcpivolatility.hpp
 */
public class ConstantCPIVolatility extends CPIVolatilitySurface {
    private final Handle<Quote> volatility_;

    public ConstantCPIVolatility(Handle<Quote> vol,
                                 int settlementDays,
                                 Calendar cal,
                                 BusinessDayConvention bdc,
                                 DayCounter dc,
                                 Period observationLag,
                                 Frequency frequency,
                                 boolean indexIsInterpolated) {
        super(settlementDays, cal, bdc, dc, observationLag, frequency,
                indexIsInterpolated);
        this.volatility_ = vol;
        registerWith(volatility_.get());
    }

    /**
     * The official value constructor builds a {@code SimpleQuote} but, unlike
     * the handle constructor, does not register with it.
     */
    public ConstantCPIVolatility(double vol,
                                 int settlementDays,
                                 Calendar cal,
                                 BusinessDayConvention bdc,
                                 DayCounter dc,
                                 Period observationLag,
                                 Frequency frequency,
                                 boolean indexIsInterpolated) {
        super(settlementDays, cal, bdc, dc, observationLag, frequency,
                indexIsInterpolated);
        this.volatility_ = new Handle<>(new SimpleQuote(vol), false);
    }

    @Override
    public Date maxDate() {
        return Date.maxDate();
    }

    @Override
    public double minStrike() {
        return -Double.MAX_VALUE;
    }

    @Override
    public double maxStrike() {
        return Double.MAX_VALUE;
    }

    @Override
    protected double volatilityImpl(double length, double strike) {
        return volatility_.currentLink().value();
    }
}
