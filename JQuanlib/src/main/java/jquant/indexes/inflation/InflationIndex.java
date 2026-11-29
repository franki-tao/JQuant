package jquant.indexes.inflation;

import jquant.Currency;
import jquant.Index;
import jquant.Settings;
import jquant.indexes.Region;
import jquant.termstructures.inflation.Inflation;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.calendars.NullCalendar;

import java.util.ArrayList;
import java.util.List;

/**
 * Base class for inflation-rate indexes.
 *
 * <p>Port of {@code InflationIndex} from {@code ql/indexes/inflationindex.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.cpp
 */
public abstract class InflationIndex extends Index {

    protected Date referenceDate_;
    protected final String familyName_;
    protected final Region region_;
    protected final boolean revised_;
    protected final Frequency frequency_;
    protected final Period availabilityLag_;
    protected final Currency currency_;
    private final String name_;

    public InflationIndex(String familyName,
                          Region region,
                          boolean revised,
                          Frequency frequency,
                          Period availabilityLag,
                          Currency currency) {
        this.familyName_ = familyName;
        this.region_ = region;
        this.revised_ = revised;
        this.frequency_ = frequency;
        this.availabilityLag_ = availabilityLag;
        this.currency_ = currency;
        this.name_ = region_.name() + " " + familyName_;
        registerWith(Settings.instance.evaluationDate());
        registerWith(notifier());
    }

    @Override
    public String name() {
        return name_;
    }

    /**
     * Inflation indices are not associated to a particular day, but to months
     * or quarters.  Therefore, they do not have fixing calendars.  Since we're
     * forced by the base {@code Index} interface to add one, this method
     * returns a NullCalendar instance.
     */
    @Override
    public Calendar fixingCalendar() {
        return new NullCalendar();
    }

    @Override
    public boolean isValidFixingDate(Date fixingDate) {
        return true;
    }

    @Override
    public abstract double fixing(Date fixingDate, boolean forecastTodaysFixing);

    public double fixing(Date fixingDate) {
        return fixing(fixingDate, false);
    }

    @Override
    public abstract double pastFixing(Date fixingDate);

    @Override
    public void addFixing(Date fixingDate, double fixing, boolean forceOverwrite) {
        Inflation.InflationPeriod lim = Inflation.inflationPeriod(fixingDate, frequency_);
        int n = (int) jquant.time.TimeUtils.daysBetween(lim.first, lim.second) + 1;
        List<Date> dates = new ArrayList<>(n);
        List<Double> rates = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            dates.add(lim.first.add(i));
            rates.add(fixing);
        }

        addFixings(dates, rates, forceOverwrite);
    }

    public void addFixing(Date fixingDate, double fixing) {
        addFixing(fixingDate, fixing, false);
    }

    public String familyName() {
        return familyName_;
    }

    public Region region() {
        return region_;
    }

    public boolean revised() {
        return revised_;
    }

    public Frequency frequency() {
        return frequency_;
    }

    /**
     * The availability lag describes when the index might be available.
     * This doesn't mean that the inflation value is considered as the later
     * fixing; it remains the original fixing, independently of the lag in
     * availability.
     */
    public Period availabilityLag() {
        return availabilityLag_;
    }

    public Currency currency() {
        return currency_;
    }
}
