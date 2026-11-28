package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.quotes.SimpleQuote;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.ArrayList;

/**
 * Flat hazard-rate curve.
 *
 * <p>Port of {@code ql/termstructures/credit/flathazardrate.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/flathazardrate.hpp
 */
public class FlatHazardRate extends HazardRateStructure {
    private final Handle<Quote> hazardRate_;

    public FlatHazardRate(Date referenceDate, Handle<Quote> hazardRate,
                          DayCounter dayCounter) {
        super(referenceDate, null, dayCounter);
        hazardRate_ = hazardRate;
        registerWith(hazardRate_.get());
    }

    public FlatHazardRate(Date referenceDate, double hazardRate,
                          DayCounter dayCounter) {
        super(referenceDate, null, dayCounter);
        hazardRate_ = new Handle<>(new SimpleQuote(hazardRate), false);
    }

    public FlatHazardRate(int settlementDays, Calendar calendar,
                          Handle<Quote> hazardRate, DayCounter dayCounter) {
        super(settlementDays, calendar, dayCounter,
                new ArrayList<>(), new ArrayList<>());
        hazardRate_ = hazardRate;
        registerWith(hazardRate_.get());
    }

    public FlatHazardRate(int settlementDays, Calendar calendar,
                          double hazardRate, DayCounter dayCounter) {
        super(settlementDays, calendar, dayCounter,
                new ArrayList<>(), new ArrayList<>());
        hazardRate_ = new Handle<>(new SimpleQuote(hazardRate), false);
    }

    @Override
    public Date maxDate() {
        return Date.maxDate();
    }

    @Override
    protected double hazardRateImpl(double t) {
        return hazardRate_.getValue().value();
    }

    @Override
    protected double survivalProbabilityImpl(double t) {
        return Math.exp(-hazardRate_.getValue().value() * t);
    }
}
