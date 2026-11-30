package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;
import jquant.time.impl.WesternImpl;

/**
 * Swiss holidays, from {@code ql/time/calendars/switzerland.cpp}.
 */
public class SwitzerlandImpl extends WesternImpl {
    @Override
    public String name() {
        return "Switzerland";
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
                // New Year's Day
                && !(d == 1 && m == Month.JANUARY)
                // Berchtoldstag
                && !(d == 2 && m == Month.JANUARY)
                // Good Friday
                && dd != em - 3
                // Easter Monday
                && dd != em
                // Ascension Day
                && dd != em + 38
                // Whit Monday
                && dd != em + 49
                // Labour Day
                && !(d == 1 && m == Month.MAY)
                // National Day
                && !(d == 1 && m == Month.AUGUST)
                // Christmas
                && !(d == 25 && m == Month.DECEMBER)
                // St. Stephen's Day
                && !(d == 26 && m == Month.DECEMBER);
    }
}
