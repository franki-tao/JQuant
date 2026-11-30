package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;
import jquant.time.impl.WesternImpl;

/**
 * Swedish holidays, from {@code ql/time/calendars/sweden.cpp}.
 */
public class SwedenImpl extends WesternImpl {
    @Override
    public String name() {
        return "Sweden";
    }

    @Override
    public boolean isBusinessDay(Date date) {
        Weekday w = date.weekday();
        int d = date.dayOfMonth();
        int dd = date.dayOfYear();
        Month m = date.month();
        int y = date.year();
        int em = easterMonday(y);
        return !isWeekend(w)
                // Good Friday
                && dd != em - 3
                // Easter Monday
                && dd != em
                // Ascension Thursday
                && dd != em + 38
                // Whit Monday (till 2004)
                && !(dd == em + 49 && y < 2005)
                // New Year's Day
                && !(d == 1 && m == Month.JANUARY)
                // Epiphany
                && !(d == 6 && m == Month.JANUARY)
                // May Day
                && !(d == 1 && m == Month.MAY)
                // National Day, only a holiday since 2005
                && !(d == 6 && m == Month.JUNE && y >= 2005)
                // Midsummer Eve (Friday between June 19-25)
                && !(w == Weekday.FRIDAY && d >= 19 && d <= 25 && m == Month.JUNE)
                // Christmas Eve
                && !(d == 24 && m == Month.DECEMBER)
                // Christmas Day
                && !(d == 25 && m == Month.DECEMBER)
                // Boxing Day
                && !(d == 26 && m == Month.DECEMBER)
                // New Year's Eve
                && !(d == 31 && m == Month.DECEMBER);
    }
}
