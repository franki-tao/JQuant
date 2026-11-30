package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;
import jquant.time.impl.WesternImpl;

/**
 * Danish holidays, from {@code ql/time/calendars/denmark.cpp}.
 */
public class DenmarkImpl extends WesternImpl {
    @Override
    public String name() {
        return "Denmark";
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
                // Maundy Thursday
                && dd != em - 4
                // Good Friday
                && dd != em - 3
                // Easter Monday
                && dd != em
                // General Prayer Day
                && !(dd == em + 25 && y <= 2023)
                // Ascension
                && dd != em + 38
                // Day after Ascension
                && !(dd == em + 39 && y >= 2009)
                // Whit Monday
                && dd != em + 49
                // New Year's Day
                && !(d == 1 && m == Month.JANUARY)
                // Constitution Day, June 5th
                && !(d == 5 && m == Month.JUNE)
                // Christmas Eve
                && !(d == 24 && m == Month.DECEMBER)
                // Christmas
                && !(d == 25 && m == Month.DECEMBER)
                // Boxing Day
                && !(d == 26 && m == Month.DECEMBER)
                // New Year's Eve
                && !(d == 31 && m == Month.DECEMBER);
    }
}
