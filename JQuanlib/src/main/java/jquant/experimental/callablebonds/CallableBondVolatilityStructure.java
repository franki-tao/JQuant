package jquant.experimental.callablebonds;

import jquant.TermStructure;
import jquant.termstructures.SmileSection;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Callable-bond volatility structure.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/callablebondvolstructure.{hpp,cpp}}.
 * This class is purely abstract and defines the interface of concrete
 * callable-bond volatility structures which will be derived from this one.
 *
 * <p>Official {@code convertDates} returns a {@code std::pair<Time,Time>};
 * the Java port returns a two-element array {@code {optionTime, bondLength}}.
 */
public abstract class CallableBondVolatilityStructure extends TermStructure {

    private final BusinessDayConvention bdc_;

    //! default constructor
    public CallableBondVolatilityStructure(final DayCounter dc,
                                          BusinessDayConvention bdc) {
        super(dc);
        bdc_ = bdc;
    }

    //! initialize with a fixed reference date
    public CallableBondVolatilityStructure(final Date referenceDate,
                                          final Calendar calendar,
                                          final DayCounter dc,
                                          BusinessDayConvention bdc) {
        super(referenceDate, calendar, dc);
        bdc_ = bdc;
    }

    //! calculate the reference date based on the global evaluation date
    public CallableBondVolatilityStructure(int settlementDays,
                                          final Calendar calendar,
                                          final DayCounter dc,
                                          BusinessDayConvention bdc) {
        super(settlementDays, calendar, dc);
        bdc_ = bdc;
    }

    //! \name Volatility, variance and smile
    //@{
    //! returns the volatility for a given option time and bondLength
    public double volatility(double optionTime,
                             double bondLength,
                             double strike,
                             boolean extrapolate) {
        checkRange(optionTime, bondLength, strike, extrapolate);
        return volatilityImpl(optionTime, bondLength, strike);
    }

    public double volatility(double optionTime, double bondLength, double strike) {
        return volatility(optionTime, bondLength, strike, false);
    }

    //! returns the Black variance for a given option time and bondLength
    public double blackVariance(double optionTime,
                                double bondLength,
                                double strike,
                                boolean extrapolate) {
        checkRange(optionTime, bondLength, strike, extrapolate);
        double vol = volatilityImpl(optionTime, bondLength, strike);
        return vol * vol * optionTime;
    }

    public double blackVariance(double optionTime, double bondLength, double strike) {
        return blackVariance(optionTime, bondLength, strike, false);
    }

    //! returns the volatility for a given option date and bond tenor
    public double volatility(final Date optionDate,
                             final Period bondTenor,
                             double strike,
                             boolean extrapolate) {
        checkRange(optionDate, bondTenor, strike, extrapolate);
        return volatilityImpl(optionDate, bondTenor, strike);
    }

    public double volatility(final Date optionDate, final Period bondTenor,
                             double strike) {
        return volatility(optionDate, bondTenor, strike, false);
    }

    //! returns the Black variance for a given option date and bond tenor
    public double blackVariance(final Date optionDate,
                                final Period bondTenor,
                                double strike,
                                boolean extrapolate) {
        double vol = volatility(optionDate, bondTenor, strike, extrapolate);
        double[] p = convertDates(optionDate, bondTenor);
        return vol * vol * p[0];
    }

    public double blackVariance(final Date optionDate, final Period bondTenor,
                                double strike) {
        return blackVariance(optionDate, bondTenor, strike, false);
    }

    public SmileSection smileSection(final Date optionDate,
                                     final Period bondTenor) {
        double[] p = convertDates(optionDate, bondTenor);
        return smileSectionImpl(p[0], p[1]);
    }

    //! returns the volatility for a given option tenor and bond tenor
    public double volatility(final Period optionTenor,
                             final Period bondTenor,
                             double strike,
                             boolean extrapolate) {
        Date optionDate = optionDateFromTenor(optionTenor);
        return volatility(optionDate, bondTenor, strike, extrapolate);
    }

    public double volatility(final Period optionTenor, final Period bondTenor,
                             double strike) {
        return volatility(optionTenor, bondTenor, strike, false);
    }

    public double blackVariance(final Period optionTenor,
                                final Period bondTenor,
                                double strike,
                                boolean extrapolate) {
        Date optionDate = optionDateFromTenor(optionTenor);
        return blackVariance(optionDate, bondTenor, strike, extrapolate);
    }

    public double blackVariance(final Period optionTenor, final Period bondTenor,
                                double strike) {
        return blackVariance(optionTenor, bondTenor, strike, false);
    }

    public SmileSection smileSection(final Period optionTenor,
                                     final Period bondTenor) {
        Date optionDate = optionDateFromTenor(optionTenor);
        return smileSection(optionDate, bondTenor);
    }
    //@}

    //! \name Limits
    //@{
    //! the largest length for which the term structure can return vols
    public abstract Period maxBondTenor();

    //! the largest bondLength for which the term structure can return vols
    public double maxBondLength() {
        return timeFromReference(referenceDate().add(maxBondTenor()));
    }

    //! the minimum strike for which the term structure can return vols
    public abstract double minStrike();

    //! the maximum strike for which the term structure can return vols
    public abstract double maxStrike();
    //@}

    //! implements the conversion between dates and times
    public double[] convertDates(final Date optionDate,
                                 final Period bondTenor) {
        Date end = optionDate.add(bondTenor);
        QL_REQUIRE(TimeUtils.greater(end, optionDate),
                "negative bond tenor (" + bondTenor + ") given");
        double optionTime = timeFromReference(optionDate);
        double timeLength = dayCounter().yearFraction(optionDate, end);
        return new double[]{optionTime, timeLength};
    }

    //! the business day convention used for option date calculation
    public BusinessDayConvention businessDayConvention() {
        return bdc_;
    }

    //! implements the conversion between optionTenors and optionDates
    public Date optionDateFromTenor(final Period optionTenor) {
        return calendar().advance(referenceDate(), optionTenor,
                businessDayConvention(), false);
    }

    //! return smile section
    protected abstract SmileSection smileSectionImpl(double optionTime,
                                                     double bondLength);

    //! implements the actual volatility calculation in derived classes
    protected abstract double volatilityImpl(double optionTime,
                                             double bondLength,
                                             double strike);

    protected double volatilityImpl(final Date optionDate,
                                    final Period bondTenor,
                                    double strike) {
        double[] p = convertDates(optionDate, bondTenor);
        return volatilityImpl(p[0], p[1], strike);
    }

    protected void checkRange(double optionTime,
                              double bondLength,
                              double k,
                              boolean extrapolate) {
        super.checkRange(optionTime, extrapolate);
        QL_REQUIRE(bondLength >= 0.0,
                "negative bondLength (" + bondLength + ") given");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || bondLength <= maxBondLength(),
                "bondLength (" + bondLength + ") is past max curve bondLength ("
                        + maxBondLength() + ")");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || (k >= minStrike() && k <= maxStrike()),
                "strike (" + k + ") is outside the curve domain ["
                        + minStrike() + "," + maxStrike() + "]");
    }

    protected void checkRange(final Date optionDate,
                              final Period bondTenor,
                              double k,
                              boolean extrapolate) {
        super.checkRange(timeFromReference(optionDate), extrapolate);
        QL_REQUIRE(bondTenor.length() > 0,
                "negative bond tenor (" + bondTenor + ") given");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || TimeUtils.leq(bondTenor, maxBondTenor()),
                "bond tenor (" + bondTenor + ") is past max tenor ("
                        + maxBondTenor() + ")");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || (k >= minStrike() && k <= maxStrike()),
                "strike (" + k + ") is outside the curve domain ["
                        + minStrike() + "," + maxStrike() + "]");
    }
}
