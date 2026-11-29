package jquant.termstructures.inflation;

import jquant.TermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.DAYS;

/**
 * Interface for inflation term structures.
 *
 * <p>Port of {@code ql/termstructures/inflationtermstructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflationtermstructure.cpp
 */
public abstract class InflationTermStructure extends TermStructure {

    protected Seasonality seasonality_;
    protected final Frequency frequency_;
    /** Null when the base rate is not available, as official Null&lt;Rate&gt;(). */
    protected Double baseRate_;
    /** Can be set by subclasses that don't have baseDate available in constructors. */
    protected Date baseDate_;

    public InflationTermStructure(Date baseDate,
                                  Frequency frequency,
                                  DayCounter dayCounter,
                                  Seasonality seasonality,
                                  Double baseRate) {
        super(dayCounter);
        this.seasonality_ = seasonality;
        this.frequency_ = frequency;
        this.baseRate_ = baseRate;
        this.baseDate_ = baseDate;
        if (seasonality_ != null) {
            QL_REQUIRE(seasonality_.isConsistent(this),
                    "Seasonality inconsistent with inflation term structure");
        }
    }

    public InflationTermStructure(Date referenceDate,
                                  Date baseDate,
                                  Frequency frequency,
                                  DayCounter dayCounter,
                                  Seasonality seasonality,
                                  Double baseRate) {
        super(referenceDate, new NullCalendar(), dayCounter);
        this.seasonality_ = seasonality;
        this.frequency_ = frequency;
        this.baseRate_ = baseRate;
        this.baseDate_ = baseDate;
        if (seasonality_ != null) {
            QL_REQUIRE(seasonality_.isConsistent(this),
                    "Seasonality inconsistent with inflation term structure");
        }
    }

    public InflationTermStructure(int settlementDays,
                                  Calendar calendar,
                                  Date baseDate,
                                  Frequency frequency,
                                  DayCounter dayCounter,
                                  Seasonality seasonality,
                                  Double baseRate) {
        super(settlementDays, calendar, dayCounter);
        this.seasonality_ = seasonality;
        this.frequency_ = frequency;
        this.baseRate_ = baseRate;
        this.baseDate_ = baseDate;
        if (seasonality_ != null) {
            QL_REQUIRE(seasonality_.isConsistent(this),
                    "Seasonality inconsistent with inflation term structure");
        }
    }

    public Frequency frequency() {
        return frequency_;
    }

    public double baseRate() {
        QL_REQUIRE(baseRate_ != null, "base rate not available");
        return baseRate_;
    }

    /** minimum (base) date: the last date for which we have information. */
    public Date baseDate() {
        return baseDate_;
    }

    public void setSeasonality(Seasonality seasonality) {
        // always reset, whether with null or new pointer
        seasonality_ = seasonality;
        if (seasonality_ != null) {
            QL_REQUIRE(seasonality_.isConsistent(this),
                    "Seasonality inconsistent with inflation term structure");
        }
        update();
    }

    public Seasonality seasonality() {
        return seasonality_;
    }

    public boolean hasSeasonality() {
        return seasonality_ != null;
    }

    @Override
    protected void checkRange(Date d, boolean extrapolate) {
        QL_REQUIRE(TimeUtils.geq(d, baseDate()),
                "date (" + d + ") is before base date (" + baseDate() + ")");
        QL_REQUIRE(extrapolate || allowsExtrapolation() || TimeUtils.leq(d, maxDate()),
                "date (" + d + ") is past max curve date (" + maxDate() + ")");
    }

    @Override
    protected void checkRange(double t, boolean extrapolate) {
        QL_REQUIRE(t >= timeFromReference(baseDate()),
                "time (" + t + ") is before base date");
        QL_REQUIRE(extrapolate || allowsExtrapolation() || t <= maxTime(),
                "time (" + t + ") is past max curve time (" + maxTime() + ")");
    }

    @Override
    public abstract Date maxDate();

    protected static jquant.time.Period lagOrZero(jquant.time.Period instObsLag) {
        if (TimeUtils.equals(instObsLag, new jquant.time.Period(-1, DAYS)))
            return new jquant.time.Period(0, DAYS);
        return instObsLag;
    }
}
