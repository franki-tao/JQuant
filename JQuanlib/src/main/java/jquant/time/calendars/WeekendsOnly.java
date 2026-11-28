package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.WeekendsOnlyImpl;

/**
 * Weekends-only calendar: no bank holidays except for weekends (Saturdays
 * and Sundays) as required by ISDA for calculating conventional CDS spreads.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/time/calendars/weekendsonly.hpp
 */
public class WeekendsOnly extends Calendar {
    public WeekendsOnly() {
        impl_ = new WeekendsOnlyImpl();
    }
}
