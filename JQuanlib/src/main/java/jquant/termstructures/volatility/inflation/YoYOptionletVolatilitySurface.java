package jquant.termstructures.volatility.inflation;

import jquant.termstructures.VolatilityTermStructure;
import jquant.termstructures.volatility.Sarb;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close_enough;
import static jquant.termstructures.inflation.Inflation.inflationPeriod;
import static jquant.time.TimeUnit.DAYS;

/**
 * Abstract year-on-year optionlet volatility surface.
 *
 * <p>Port of {@code YoYOptionletVolatilitySurface} from
 * {@code ql/termstructures/volatility/inflation/yoyinflationoptionletvolatilitystructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/volatility/inflation/yoyinflationoptionletvolatilitystructure.hpp
 */
public abstract class YoYOptionletVolatilitySurface extends VolatilityTermStructure {

    protected Double baseLevel_;
    protected final Period observationLag_;
    protected final Frequency frequency_;
    protected final boolean indexIsInterpolated_;
    protected final Sarb.VolatilityType volType_;
    protected final double displacement_;

    public YoYOptionletVolatilitySurface(int settlementDays,
                                         Calendar cal,
                                         BusinessDayConvention bdc,
                                         DayCounter dc,
                                         Period observationLag,
                                         Frequency frequency,
                                         boolean indexIsInterpolated) {
        this(settlementDays, cal, bdc, dc, observationLag, frequency,
                indexIsInterpolated, Sarb.VolatilityType.ShiftedLognormal, 0.0);
    }

    public YoYOptionletVolatilitySurface(int settlementDays,
                                         Calendar cal,
                                         BusinessDayConvention bdc,
                                         DayCounter dc,
                                         Period observationLag,
                                         Frequency frequency,
                                         boolean indexIsInterpolated,
                                         Sarb.VolatilityType volType,
                                         double displacement) {
        super(settlementDays, cal, bdc, dc);
        this.baseLevel_ = null;
        this.observationLag_ = observationLag;
        this.frequency_ = frequency;
        this.indexIsInterpolated_ = indexIsInterpolated;
        this.volType_ = volType;
        this.displacement_ = displacement;
        QL_REQUIRE(close_enough(displacement, 0.0) || close_enough(displacement, 1.0),
                "YoYOptionletVolatilitySurface: displacement (" + displacement
                        + ") must be 0 or 1");
    }

    /** Volatility for a given maturity date and strike. */
    public double volatility(Date maturityDate, double strike) {
        return volatility(maturityDate, strike, new Period(-1, DAYS), false);
    }

    public double volatility(Date maturityDate,
                             double strike,
                             Period obsLag) {
        return volatility(maturityDate, strike, obsLag, false);
    }

    public double volatility(Date maturityDate,
                             double strike,
                             Period obsLag,
                             boolean extrapolate) {
        Period useLag = TimeUtils.equals(obsLag, new Period(-1, DAYS))
                ? observationLag_ : obsLag;

        if (indexIsInterpolated_) {
            checkRange(maturityDate.substract(useLag), strike, extrapolate);
            double t = timeFromReference(maturityDate.substract(useLag));
            return volatilityImpl(t, strike);
        } else {
            jquant.termstructures.inflation.Inflation.InflationPeriod dd =
                    inflationPeriod(maturityDate.substract(useLag), frequency_);
            checkRange(dd.first, strike, extrapolate);
            double t = timeFromReference(dd.first);
            return volatilityImpl(t, strike);
        }
    }

    public double volatility(Period optionTenor,
                             double strike,
                             Period obsLag,
                             boolean extrapolate) {
        Date maturityDate = optionDateFromTenor(optionTenor);
        return volatility(maturityDate, strike, obsLag, extrapolate);
    }

    /** Volatility for a given time and strike, without lag adjustments. */
    public double volatility(double time, double strike) {
        return volatilityImpl(time, strike);
    }

    public Sarb.VolatilityType volatilityType() {
        return volType_;
    }

    public double displacement() {
        return displacement_;
    }

    public double totalVariance(Date exerciseDate,
                                double strike) {
        return totalVariance(exerciseDate, strike, new Period(-1, DAYS), false);
    }

    public double totalVariance(Date exerciseDate,
                                double strike,
                                Period obsLag) {
        return totalVariance(exerciseDate, strike, obsLag, false);
    }

    public double totalVariance(Date exerciseDate,
                                double strike,
                                Period obsLag,
                                boolean extrapolate) {
        double vol = volatility(exerciseDate, strike, obsLag, extrapolate);
        double t = timeFromBase(exerciseDate, obsLag);
        return vol * vol * t;
    }

    public double totalVariance(Period tenor,
                                double strike,
                                Period obsLag,
                                boolean extrapolate) {
        Date maturityDate = optionDateFromTenor(tenor);
        return totalVariance(maturityDate, strike, obsLag, extrapolate);
    }

    public Period observationLag() {
        return observationLag_;
    }

    public Frequency frequency() {
        return frequency_;
    }

    public boolean indexIsInterpolated() {
        return indexIsInterpolated_;
    }

    /** The base date is in the past because of the observation lag. */
    public Date baseDate() {
        if (indexIsInterpolated())
            return referenceDate().substract(observationLag());
        return inflationPeriod(referenceDate().substract(observationLag()),
                frequency()).first;
    }

    public double timeFromBase(Date maturityDate) {
        return timeFromBase(maturityDate, new Period(-1, DAYS));
    }

    public double timeFromBase(Date maturityDate, Period obsLag) {
        Period useLag = TimeUtils.equals(obsLag, new Period(-1, DAYS))
                ? observationLag() : obsLag;

        Date useDate;
        if (indexIsInterpolated())
            useDate = maturityDate.substract(useLag);
        else
            useDate = inflationPeriod(maturityDate.substract(useLag),
                    frequency()).first;

        return dayCounter().yearFraction(baseDate(), useDate);
    }

    protected void checkRange(Date d, double strike, boolean extrapolate) {
        QL_REQUIRE(TimeUtils.geq(d, baseDate()),
                "date (" + d + ") is before base date");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || TimeUtils.leq(d, maxDate()),
                "date (" + d + ") is past max curve date (" + maxDate() + ")");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || (strike >= minStrike() && strike <= maxStrike()),
                "strike (" + strike + ") is outside the curve domain ["
                        + minStrike() + "," + maxStrike() + "] at date = " + d);
    }

    protected void checkRange(double t, double strike, boolean extrapolate) {
        QL_REQUIRE(t >= timeFromReference(baseDate()),
                "time (" + t + ") is before base date");
        QL_REQUIRE(extrapolate || allowsExtrapolation() || t <= maxTime(),
                "time (" + t + ") is past max curve time (" + maxTime() + ")");
        QL_REQUIRE(extrapolate || allowsExtrapolation()
                        || (strike >= minStrike() && strike <= maxStrike()),
                "strike (" + strike + ") is outside the curve domain ["
                        + minStrike() + "," + maxStrike() + "] at time = " + t);
    }

    protected abstract double volatilityImpl(double length, double strike);

    /** Acts as zero time value for bootstrapping. */
    public double baseLevel() {
        QL_REQUIRE(baseLevel_ != null,
                "Base volatility, for baseDate(), not set.");
        return baseLevel_;
    }

    protected void setBaseLevel(double v) {
        baseLevel_ = v;
    }
}
