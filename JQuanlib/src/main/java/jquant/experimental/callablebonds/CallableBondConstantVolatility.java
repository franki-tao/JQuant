package jquant.experimental.callablebonds;

import jquant.Handle;
import jquant.Quote;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.SmileSection;
import jquant.termstructures.volatility.FlatSmileSection;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUnit;

import static jquant.math.MathUtils.QL_MAX_REAL;
import static jquant.math.MathUtils.QL_MIN_REAL;

/**
 * Constant callable-bond volatility, no time-strike dependence.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/callablebondconstantvol.{hpp,cpp}}.
 */
public class CallableBondConstantVolatility extends CallableBondVolatilityStructure {

    private final Handle<Quote> volatility_;
    private final DayCounter dayCounter_;
    private final Period maxBondTenor_ = new Period(100, TimeUnit.YEARS);

    public CallableBondConstantVolatility(final Date referenceDate,
                                          double volatility,
                                          DayCounter dayCounter) {
        this(referenceDate, new Handle<Quote>(new SimpleQuote(volatility), true),
                dayCounter);
    }

    public CallableBondConstantVolatility(final Date referenceDate,
                                          Handle<Quote> volatility,
                                          DayCounter dayCounter) {
        super(referenceDate, new jquant.time.calendars.NullCalendar(),
                new DayCounter(), BusinessDayConvention.FOLLOWING);
        volatility_ = volatility;
        dayCounter_ = dayCounter;
        registerWith(volatility_.get());
    }

    public CallableBondConstantVolatility(int settlementDays,
                                          final Calendar calendar,
                                          double volatility,
                                          DayCounter dayCounter) {
        this(settlementDays, calendar,
                new Handle<Quote>(new SimpleQuote(volatility), true),
                dayCounter);
    }

    public CallableBondConstantVolatility(int settlementDays,
                                          final Calendar calendar,
                                          Handle<Quote> volatility,
                                          DayCounter dayCounter) {
        super(settlementDays, calendar, new DayCounter(),
                BusinessDayConvention.FOLLOWING);
        volatility_ = volatility;
        dayCounter_ = dayCounter;
        registerWith(volatility_.get());
    }

    //! \name TermStructure interface
    //@{
    @Override
    public DayCounter dayCounter() {
        return dayCounter_;
    }

    @Override
    public Date maxDate() {
        return Date.maxDate();
    }
    //@}

    //! \name CallableBondConstantVolatility interface
    //@{
    @Override
    public Period maxBondTenor() {
        return maxBondTenor_;
    }

    @Override
    public double maxBondLength() {
        return QL_MAX_REAL;
    }

    @Override
    public double minStrike() {
        return QL_MIN_REAL;
    }

    @Override
    public double maxStrike() {
        return QL_MAX_REAL;
    }

    @Override
    protected double volatilityImpl(double optionTime,
                                    double bondLength,
                                    double strike) {
        return volatility_.currentLink().value();
    }

    @Override
    protected SmileSection smileSectionImpl(double optionTime,
                                            double bondLength) {
        double atmVol = volatility_.currentLink().value();
        return new FlatSmileSection(optionTime, atmVol, dayCounter_);
    }

    @Override
    protected double volatilityImpl(final Date optionDate,
                                    final Period bondTenor,
                                    double strike) {
        return volatility_.currentLink().value();
    }
    //@}
}
