package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Weekday;
import jquant.time.impl.WesternImpl;

/**
 * Weekends-only calendar implementation: no bank holidays except Saturdays
 * and Sundays, as required by ISDA for conventional CDS spreads.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/time/calendars/weekendsonly.cpp
 */
public class WeekendsOnlyImpl extends WesternImpl {
    @Override
    public String name() {
        return "weekends only";
    }

    @Override
    public boolean isBusinessDay(Date date) {
        return !isWeekend(date.weekday());
    }
}
