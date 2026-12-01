package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;
import jquant.time.impl.WesternImpl;

/**
 * Turkish holidays for the Istanbul Stock Exchange, from
 * {@code ql/time/calendars/turkey.cpp}.
 *
 * <p>Local (Ramadan/Kurban) holidays are transcribed verbatim from the
 * official implementation for 2004 through 2034.
 */
public class TurkeyImpl extends WesternImpl {
    @Override
    public String name() {
        return "Turkey";
    }

    @Override
    public boolean isBusinessDay(Date date) {
        Weekday w = date.weekday();
        int d = date.dayOfMonth();
        Month m = date.month();
        int y = date.year();

        if (isWeekend(w)
                // New Year's Day
                || (d == 1 && m == Month.JANUARY)
                // 23 nisan / National Holiday
                || (d == 23 && m == Month.APRIL)
                // 1 may / National Holiday
                || (d == 1 && m == Month.MAY)
                // 19 may / National Holiday
                || (d == 19 && m == Month.MAY)
                // 15 july / National Holiday (since 2017)
                || (d == 15 && m == Month.JULY && y >= 2017)
                // 30 aug / National Holiday
                || (d == 30 && m == Month.AUGUST)
                // 29 ekim / National Holiday
                || (d == 29 && m == Month.OCTOBER))
            return false;

        // Local Holidays
        if (y == 2004) {
            // Kurban
            if ((m == Month.FEBRUARY && d <= 4)
                    // Ramadan
                    || (m == Month.NOVEMBER && d >= 14 && d <= 16))
                return false;
        } else if (y == 2005) {
            // Kurban
            if ((m == Month.JANUARY && d >= 19 && d <= 21)
                    // Ramadan
                    || (m == Month.NOVEMBER && d >= 2 && d <= 5))
                return false;
        } else if (y == 2006) {
            // Kurban
            if ((m == Month.JANUARY && d >= 10 && d <= 13)
                    // Ramadan
                    || (m == Month.OCTOBER && d >= 23 && d <= 25)
                    // Kurban
                    || (m == Month.DECEMBER && d == 31))
                return false;
        } else if (y == 2007) {
            // Kurban
            if ((m == Month.JANUARY && d <= 3)
                    // Ramadan
                    || (m == Month.OCTOBER && d >= 12 && d <= 14)
                    // Kurban
                    || (m == Month.DECEMBER && d >= 20 && d <= 23))
                return false;
        } else if (y == 2008) {
            // Ramadan
            if ((m == Month.SEPTEMBER && d == 30)
                    || (m == Month.OCTOBER && d <= 2)
                    // Kurban
                    || (m == Month.DECEMBER && d >= 8 && d <= 11))
                return false;
        } else if (y == 2009) {
            // Ramadan
            if ((m == Month.SEPTEMBER && d >= 20 && d <= 22)
                    // Kurban
                    || (m == Month.NOVEMBER && d >= 27 && d <= 30))
                return false;
        } else if (y == 2010) {
            // Ramadan
            if ((m == Month.SEPTEMBER && d >= 9 && d <= 11)
                    // Kurban
                    || (m == Month.NOVEMBER && d >= 16 && d <= 19))
                return false;
        } else if (y == 2011) {
            // not clear from borsainstanbul.com
            if ((m == Month.OCTOBER && d == 1)
                    || (m == Month.NOVEMBER && d >= 9 && d <= 13))
                return false;
        } else if (y == 2012) {
            // Ramadan
            if ((m == Month.AUGUST && d >= 18 && d <= 21)
                    // Kurban
                    || (m == Month.OCTOBER && d >= 24 && d <= 28))
                return false;
        } else if (y == 2013) {
            // Ramadan
            if ((m == Month.AUGUST && d >= 7 && d <= 10)
                    // Kurban
                    || (m == Month.OCTOBER && d >= 14 && d <= 18)
                    // additional holiday for Republic Day
                    || (m == Month.OCTOBER && d == 28))
                return false;
        } else if (y == 2014) {
            // Ramadan
            if ((m == Month.JULY && d >= 27 && d <= 30)
                    // Kurban
                    || (m == Month.OCTOBER && d >= 4 && d <= 7)
                    // additional holiday for Republic Day
                    || (m == Month.OCTOBER && d == 29))
                return false;
        } else if (y == 2015) {
            // Ramadan
            if ((m == Month.JULY && d >= 17 && d <= 19)
                    // Kurban
                    || (m == Month.OCTOBER && d >= 24 && d <= 27))
                return false;
        } else if (y == 2016) {
            // Ramadan
            if ((m == Month.JULY && d >= 5 && d <= 7)
                    // Kurban
                    || (m == Month.SEPTEMBER && d >= 12 && d <= 15))
                return false;
        } else if (y == 2017) {
            // Ramadan
            if ((m == Month.JUNE && d >= 25 && d <= 27)
                    // Kurban
                    || (m == Month.SEPTEMBER && d >= 1 && d <= 4))
                return false;
        } else if (y == 2018) {
            // Ramadan
            if ((m == Month.JUNE && d >= 15 && d <= 17)
                    // Kurban
                    || (m == Month.AUGUST && d >= 21 && d <= 24))
                return false;
        } else if (y == 2019) {
            // Ramadan
            if ((m == Month.JUNE && d >= 4 && d <= 6)
                    // Kurban
                    || (m == Month.AUGUST && d >= 11 && d <= 14))
                return false;
        } else if (y == 2020) {
            // Ramadan
            if ((m == Month.MAY && d >= 24 && d <= 26)
                    // Kurban
                    || (m == Month.JULY && d == 31)
                    || (m == Month.AUGUST && d >= 1 && d <= 3))
                return false;
        } else if (y == 2021) {
            // Ramadan
            if ((m == Month.MAY && d >= 13 && d <= 15)
                    // Kurban
                    || (m == Month.JULY && d >= 20 && d <= 23))
                return false;
        } else if (y == 2022) {
            // Ramadan
            if ((m == Month.MAY && d >= 2 && d <= 4)
                    // Kurban
                    || (m == Month.JULY && d >= 9 && d <= 12))
                return false;
        } else if (y == 2023) {
            // Ramadan
            if ((m == Month.APRIL && d >= 21 && d <= 23)
                    // Kurban
                    // July 1 is also a holiday but falls on a Saturday
                    // which is already flagged
                    || (m == Month.JUNE && d >= 28 && d <= 30))
                return false;
        } else if (y == 2024) {
            // Note: Holidays >= 2024 are not yet officially announced by
            // borsaistanbul.com and need further validation
            // Ramadan
            if ((m == Month.APRIL && d >= 10 && d <= 12)
                    // Kurban
                    || (m == Month.JUNE && d >= 17 && d <= 19))
                return false;
        } else if (y == 2025) {
            // Ramadan
            if ((m == Month.MARCH && d == 31)
                    || (m == Month.APRIL && d >= 1 && d <= 2)
                    // Kurban
                    || (m == Month.JUNE && d >= 6 && d <= 9))
                return false;
        } else if (y == 2026) {
            // Ramadan
            if ((m == Month.MARCH && d >= 20 && d <= 22)
                    // Kurban
                    || (m == Month.MAY && d >= 26 && d <= 29))
                return false;
        } else if (y == 2027) {
            // Ramadan
            if ((m == Month.MARCH && d >= 10 && d <= 12)
                    // Kurban
                    || (m == Month.MAY && d >= 16 && d <= 19))
                return false;
        } else if (y == 2028) {
            // Ramadan
            if ((m == Month.FEBRUARY && d >= 27 && d <= 29)
                    // Kurban
                    || (m == Month.MAY && d >= 4 && d <= 7))
                return false;
        } else if (y == 2029) {
            // Ramadan
            if ((m == Month.FEBRUARY && d >= 15 && d <= 17)
                    // Kurban
                    || (m == Month.APRIL && d >= 23 && d <= 26))
                return false;
        } else if (y == 2030) {
            // Ramadan
            if ((m == Month.FEBRUARY && d >= 5 && d <= 7)
                    // Kurban
                    || (m == Month.APRIL && d >= 13 && d <= 16))
                return false;
        } else if (y == 2031) {
            // Ramadan
            if ((m == Month.JANUARY && d >= 25 && d <= 27)
                    // Kurban
                    || (m == Month.APRIL && d >= 2 && d <= 5))
                return false;
        } else if (y == 2032) {
            // Ramadan
            if ((m == Month.JANUARY && d >= 14 && d <= 16)
                    // Kurban
                    || (m == Month.MARCH && d >= 21 && d <= 24))
                return false;
        } else if (y == 2033) {
            // Ramadan
            if ((m == Month.JANUARY && d >= 3 && d <= 5)
                    || (m == Month.DECEMBER && d == 23)
                    // Kurban
                    || (m == Month.MARCH && d >= 11 && d <= 14))
                return false;
        } else if (y == 2034) {
            // Ramadan
            if ((m == Month.DECEMBER && d >= 12 && d <= 14)
                    // Kurban
                    || (m == Month.FEBRUARY && d == 28)
                    || (m == Month.MARCH && d >= 1 && d <= 3))
                return false;
        }
        return true;
    }
}
