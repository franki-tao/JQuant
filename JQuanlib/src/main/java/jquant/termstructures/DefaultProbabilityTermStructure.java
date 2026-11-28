package jquant.termstructures;

import jquant.Handle;
import jquant.Quote;
import jquant.TermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Month;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Default-probability term structure.
 *
 * <p>Abstract interface for credit structures. Survival probabilities,
 * default probabilities, default densities and hazard rates are expressed
 * relative to the reference date.
 *
 * <p>Port of {@code ql/termstructures/defaulttermstructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/defaulttermstructure.hpp
 */
public abstract class DefaultProbabilityTermStructure extends TermStructure {
    private final List<Handle<Quote>> jumps_;
    private List<Date> jumpDates_;
    private final List<Double> jumpTimes_ = new ArrayList<>();
    private final int nJumps_;
    private Date latestReference_ = new Date();

    /*! Constructors */

    public DefaultProbabilityTermStructure() {
        this(new DayCounter(), new ArrayList<>(), new ArrayList<>());
    }

    public DefaultProbabilityTermStructure(DayCounter dc) {
        this(dc, new ArrayList<>(), new ArrayList<>());
    }

    public DefaultProbabilityTermStructure(DayCounter dc,
                                           List<Handle<Quote>> jumps,
                                           List<Date> jumpDates) {
        super(dc);
        jumps_ = jumps != null ? jumps : new ArrayList<>();
        jumpDates_ = jumpDates != null ? jumpDates : new ArrayList<>();
        nJumps_ = jumps_.size();
        setJumps();
        for (int i = 0; i < nJumps_; ++i)
            registerWith(jumps_.get(i).get());
    }

    public DefaultProbabilityTermStructure(Date referenceDate,
                                           Calendar cal,
                                           DayCounter dc,
                                           List<Handle<Quote>> jumps,
                                           List<Date> jumpDates) {
        super(referenceDate, cal != null ? cal : new NullCalendar(), dc);
        jumps_ = jumps != null ? jumps : new ArrayList<>();
        jumpDates_ = jumpDates != null ? jumpDates : new ArrayList<>();
        nJumps_ = jumps_.size();
        setJumps();
        for (int i = 0; i < nJumps_; ++i)
            registerWith(jumps_.get(i).get());
    }

    public DefaultProbabilityTermStructure(Date referenceDate,
                                           Calendar cal,
                                           DayCounter dc) {
        this(referenceDate, cal, dc, new ArrayList<>(), new ArrayList<>());
    }

    public DefaultProbabilityTermStructure(int settlementDays,
                                           Calendar cal,
                                           DayCounter dc,
                                           List<Handle<Quote>> jumps,
                                           List<Date> jumpDates) {
        super(settlementDays, cal, dc);
        jumps_ = jumps != null ? jumps : new ArrayList<>();
        jumpDates_ = jumpDates != null ? jumpDates : new ArrayList<>();
        nJumps_ = jumps_.size();
        setJumps();
        for (int i = 0; i < nJumps_; ++i)
            registerWith(jumps_.get(i).get());
    }

    /*! \name Survival probabilities */

    public double survivalProbability(Date d) {
        return survivalProbability(d, false);
    }

    public double survivalProbability(Date d, boolean extrapolate) {
        return survivalProbability(timeFromReference(d), extrapolate);
    }

    public double survivalProbability(double t) {
        return survivalProbability(t, false);
    }

    public double survivalProbability(double t, boolean extrapolate) {
        checkRange(t, extrapolate);

        if (!jumps_.isEmpty()) {
            double jumpEffect = 1.0;
            for (int i = 0; i < nJumps_; ++i) {
                if (jumpTimes_.get(i) > 0 && jumpTimes_.get(i) < t) {
                    QL_REQUIRE(jumps_.get(i).getValue().isValid(),
                            "invalid " + (i + 1) + " jump quote");
                    double thisJump = jumps_.get(i).getValue().value();
                    QL_REQUIRE(thisJump > 0.0 && thisJump <= 1.0,
                            "invalid " + (i + 1) + " jump value: " + thisJump);
                    jumpEffect *= thisJump;
                }
            }
            return jumpEffect * survivalProbabilityImpl(t);
        }

        return survivalProbabilityImpl(t);
    }

    /*! \name Default probabilities */

    public double defaultProbability(Date d) {
        return defaultProbability(d, false);
    }

    public double defaultProbability(Date d, boolean extrapolate) {
        return 1.0 - survivalProbability(d, extrapolate);
    }

    public double defaultProbability(double t) {
        return defaultProbability(t, false);
    }

    public double defaultProbability(double t, boolean extrapolate) {
        return 1.0 - survivalProbability(t, extrapolate);
    }

    //! probability of default between two given dates
    public double defaultProbability(Date d1, Date d2) {
        return defaultProbability(d1, d2, false);
    }

    public double defaultProbability(Date d1, Date d2, boolean extrapolate) {
        QL_REQUIRE(TimeUtils.leq(d1, d2),
                "initial date (" + d1 + ") later than final date (" + d2 + ")");
        // We allow d1 to precede the reference date, which effectively assumes
        // that the default probability before the reference date is null.
        double p1 = TimeUtils.less(d1, referenceDate())
                ? 0.0 : defaultProbability(d1, extrapolate);
        double p2 = defaultProbability(d2, extrapolate);
        return p2 - p1;
    }

    //! probability of default between two given times
    public double defaultProbability(double t1, double t2) {
        return defaultProbability(t1, t2, false);
    }

    public double defaultProbability(double t1, double t2, boolean extrapolate) {
        QL_REQUIRE(t1 <= t2,
                "initial time (" + t1 + ") later than final time (" + t2 + ")");
        // We allow t1 to precede 0.0, which effectively assumes that the
        // default probability before the reference time is null.
        double p1 = t1 < 0.0 ? 0.0 : defaultProbability(t1, extrapolate);
        double p2 = defaultProbability(t2, extrapolate);
        return p2 - p1;
    }

    /*! \name Default densities */

    public double defaultDensity(Date d) {
        return defaultDensity(d, false);
    }

    public double defaultDensity(Date d, boolean extrapolate) {
        return defaultDensity(timeFromReference(d), extrapolate);
    }

    public double defaultDensity(double t) {
        return defaultDensity(t, false);
    }

    public double defaultDensity(double t, boolean extrapolate) {
        checkRange(t, extrapolate);
        return defaultDensityImpl(t);
    }

    /*! \name Hazard rates */

    public double hazardRate(Date d) {
        return hazardRate(d, false);
    }

    public double hazardRate(Date d, boolean extrapolate) {
        return hazardRate(timeFromReference(d), extrapolate);
    }

    public double hazardRate(double t) {
        return hazardRate(t, false);
    }

    public double hazardRate(double t, boolean extrapolate) {
        checkRange(t, extrapolate);
        return hazardRateImpl(t);
    }

    /*! \name Jump inspectors */

    public List<Date> jumpDates() {
        return new ArrayList<>(jumpDates_);
    }

    public List<Double> jumpTimes() {
        return new ArrayList<>(jumpTimes_);
    }

    /*! \name Observer interface */

    @Override
    public void update() {
        super.update();
        if (!TimeUtils.equals(referenceDate(), latestReference_))
            setJumps();
    }

    /*! \name Calculations */

    protected abstract double survivalProbabilityImpl(double t);

    protected abstract double defaultDensityImpl(double t);

    protected double hazardRateImpl(double t) {
        double s = survivalProbability(t, true);
        return s == 0.0 ? 0.0 : defaultDensity(t, true) / s;
    }

    private void setJumps() {
        if (jumpDates_.isEmpty() && !jumps_.isEmpty()) {
            // turn of year dates
            jumpDates_ = new ArrayList<>(nJumps_);
            jumpTimes_.clear();
            int y = referenceDate().year();
            for (int i = 0; i < nJumps_; ++i)
                jumpDates_.add(new Date(31, Month.DECEMBER, y + i));
        } else {
            QL_REQUIRE(jumpDates_.size() == nJumps_,
                    "mismatch between number of jumps (" + nJumps_
                            + ") and jump dates (" + jumpDates_.size() + ")");
        }
        jumpTimes_.clear();
        for (int i = 0; i < nJumps_; ++i)
            jumpTimes_.add(timeFromReference(jumpDates_.get(i)));
        latestReference_ = referenceDate();
    }
}
