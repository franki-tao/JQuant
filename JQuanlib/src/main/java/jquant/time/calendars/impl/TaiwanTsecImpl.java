package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;
import jquant.time.impl.WesternImpl;

/**
 * Taiwan TSEC calendar, copied verbatim from
 * {@code ql/time/calendars/taiwan.cpp} {@code Taiwan::TsecImpl}.
 */
public class TaiwanTsecImpl extends WesternImpl {
    @Override
    public String name() {
        return "Taiwan";
    }

    @Override
    public boolean isWeekend(Weekday w) {
        return w == Weekday.SATURDAY || w == Weekday.SUNDAY;
    }

    @Override
    public boolean isBusinessDay(Date date) {
        Weekday w = date.weekday();
        int d = date.dayOfMonth();
        Month m = date.month();
        int y = date.year();

        if (isWeekend(w)
                // New Year's Day (possibly moved to Friday or Monday since 2015)
                || ((d == 1 || (d == 2 && w == Weekday.MONDAY && y >= 2015))
                && m == Month.JANUARY)
                || (d == 31 && w == Weekday.FRIDAY && m == Month.DECEMBER && y >= 2015)
                // Peace Memorial Day (possibly moved to Friday or Monday since 2015)
                || ((d == 28 || (d == 27 && w == Weekday.FRIDAY && y >= 2015)
                || (d == 29 && w == Weekday.MONDAY && y >= 2015)) && m == Month.FEBRUARY)
                || (d == 1 && w == Weekday.MONDAY && m == Month.MARCH && !Date.isLeap(y) && y >= 2015)
                // Labor Day (possibly moved to Friday or Monday since 2015)
                || ((d == 1 || (d == 2 && w == Weekday.MONDAY && y >= 2015)) && m == Month.MAY)
                || (d == 30 && w == Weekday.FRIDAY && m == Month.APRIL && y >= 2015)
                // Teachers' Day (since 2025, possibly moved to Friday or Monday)
                || ((d == 28 || (d == 27 && w == Weekday.FRIDAY) || (d == 29 && w == Weekday.MONDAY))
                && m == Month.SEPTEMBER && y >= 2025)
                // Double Tenth (possibly moved to Friday or Monday since 2015)
                || ((d == 10 || (d == 9 && w == Weekday.FRIDAY && y >= 2015)
                || (d == 11 && w == Weekday.MONDAY && y >= 2015)) && m == Month.OCTOBER)
                // Taiwan Retrocession Day (since 2025, possibly moved to Friday or Monday)
                || ((d == 25 || (d == 24 && w == Weekday.FRIDAY) || (d == 26 && w == Weekday.MONDAY))
                && m == Month.OCTOBER && y >= 2025)
                // Constitution Day (since 2025, possibly moved to Friday or Monday)
                || ((d == 25 || (d == 24 && w == Weekday.FRIDAY) || (d == 26 && w == Weekday.MONDAY))
                && m == Month.DECEMBER && y >= 2025)
        )
            return false;

        if (y == 2002) {
            // Dragon Boat Festival and Moon Festival fall on Saturday
            if (// Chinese Lunar New Year
                    (d >= 9 && d <= 17 && m == Month.FEBRUARY)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
            )
                return false;
        }

        if (y == 2003) {
            // Tomb Sweeping Day falls on Saturday
            if (// Chinese Lunar New Year
                    ((d >= 31 && m == Month.JANUARY) || (d <= 5 && m == Month.FEBRUARY))
                            // Dragon Boat Festival
                            || (d == 4 && m == Month.JUNE)
                            // Moon Festival
                            || (d == 11 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2004) {
            // Tomb Sweeping Day falls on Sunday
            if (// Chinese Lunar New Year
                    (d >= 21 && d <= 26 && m == Month.JANUARY)
                            // Dragon Boat Festival
                            || (d == 22 && m == Month.JUNE)
                            // Moon Festival
                            || (d == 28 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2005) {
            // Dragon Boat and Moon Festival fall on Saturday or Sunday
            if (// Chinese Lunar New Year
                    (d >= 6 && d <= 13 && m == Month.FEBRUARY)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // make up for Labor Day, not seen in other years
                            || (d == 2 && m == Month.MAY)
            )
                return false;
        }

        if (y == 2006) {
            // Dragon Boat and Moon Festival fall on Saturday or Sunday
            if (// Chinese Lunar New Year
                    ((d >= 28 && m == Month.JANUARY) || (d <= 5 && m == Month.FEBRUARY))
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 31 && m == Month.MAY)
                            // Moon Festival
                            || (d == 6 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2007) {
            if (// Chinese Lunar New Year
                    (d >= 17 && d <= 25 && m == Month.FEBRUARY)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // adjusted holidays
                            || (d == 6 && m == Month.APRIL)
                            || (d == 18 && m == Month.JUNE)
                            // Dragon Boat Festival
                            || (d == 19 && m == Month.JUNE)
                            // adjusted holiday
                            || (d == 24 && m == Month.SEPTEMBER)
                            // Moon Festival
                            || (d == 25 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2008) {
            if (// Chinese Lunar New Year
                    (d >= 4 && d <= 11 && m == Month.FEBRUARY)
                            // Tomb Sweeping Day
                            || (d == 4 && m == Month.APRIL)
            )
                return false;
        }

        if (y == 2009) {
            if (// Public holiday
                    (d == 2 && m == Month.JANUARY)
                            // Chinese Lunar New Year
                            || (d >= 24 && m == Month.JANUARY)
                            // Tomb Sweeping Day
                            || (d == 4 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || ((d == 28 || d == 29) && m == Month.MAY)
                            // Moon Festival
                            || (d == 3 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2010) {
            if (// Chinese Lunar New Year
                    (d >= 13 && d <= 21 && m == Month.JANUARY)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 16 && m == Month.MAY)
                            // Moon Festival
                            || (d == 22 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2011) {
            if (// Spring Festival
                    (d >= 2 && d <= 7 && m == Month.FEBRUARY)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Labour Day
                            || (d == 2 && m == Month.MAY)
                            // Dragon Boat Festival
                            || (d == 6 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 12 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2012) {
            if (// Spring Festival
                    (d >= 23 && d <= 27 && m == Month.JANUARY)
                            // Peace Memorial Day
                            || (d == 27 && m == Month.FEBRUARY)
                            // Children's Day
                            // Tomb Sweeping Day
                            || (d == 4 && m == Month.APRIL)
                            // Labour Day
                            || (d == 1 && m == Month.MAY)
                            // Dragon Boat Festival
                            || (d == 23 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 30 && m == Month.SEPTEMBER)
                            // Memorial Day:
                            // Founding of the Republic of China
                            || (d == 31 && m == Month.DECEMBER)
            )
                return false;
        }

        if (y == 2013) {
            if (// Spring Festival
                    (d >= 10 && d <= 15 && m == Month.FEBRUARY)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Labour Day
                            || (d == 1 && m == Month.MAY)
                            // Dragon Boat Festival
                            || (d == 12 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d >= 19 && d <= 20 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2014) {
            if (// Lunar New Year
                    (d >= 28 && d <= 30 && m == Month.JANUARY)
                            // Spring Festival
                            || ((d == 31 && m == Month.JANUARY) || (d <= 4 && m == Month.FEBRUARY))
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 2 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 8 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2015) {
            if (// adjusted holidays
                    (d == 2 && m == Month.JANUARY)
                            // Lunar New Year
                            || (d >= 18 && d <= 23 && m == Month.FEBRUARY)
                            // adjusted holidays
                            || (d == 3 && m == Month.APRIL)
                            // adjusted holidays
                            || (d == 6 && m == Month.APRIL)
                            // adjusted holidays
                            || (d == 19 && m == Month.JUNE)
                            // adjusted holidays
                            || (d == 28 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2016) {
            if (// Lunar New Year
                    (d >= 8 && d <= 12 && m == Month.FEBRUARY)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // adjusted holidays
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 9 && m == Month.JUNE)
                            // adjusted holidays
                            || (d == 10 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 15 && m == Month.SEPTEMBER)
                            // adjusted holidays
                            || (d == 16 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2017) {
            if (// Lunar New Year
                    ((d >= 27 && m == Month.JANUARY) || (d == 1 && m == Month.FEBRUARY))
                            // adjusted holidays
                            || (d == 27 && m == Month.FEBRUARY)
                            // adjusted holidays
                            || (d == 3 && m == Month.APRIL)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // adjusted holidays
                            || (d == 29 && m == Month.MAY)
                            // Dragon Boat Festival
                            || (d == 30 && m == Month.MAY)
                            // Mid-Autumn Festival
                            || (d == 4 && m == Month.OCTOBER)
                            // adjusted holidays
                            || (d == 9 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2018) {
            if (// Lunar New Year
                    (d >= 15 && d <= 20 && m == Month.FEBRUARY)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // adjusted holidays
                            || (d == 6 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 18 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 24 && m == Month.SEPTEMBER)
                            // adjusted holidays
                            || (d == 31 && m == Month.DECEMBER)
            )
                return false;
        }

        if (y == 2019) {
            if (// Lunar New Year
                    (d >= 4 && d <= 8 && m == Month.FEBRUARY)
                            // adjusted holidays
                            || (d == 1 && m == Month.MARCH)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 7 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 13 && m == Month.SEPTEMBER)
                            // adjusted holidays
                            || (d == 11 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2020) {
            if (// adjusted holiday
                    (d == 23 && m == Month.JANUARY)
                            // Lunar New Year
                            || (d >= 24 && d <= 29 && m == Month.JANUARY)
                            // adjusted holiday
                            || (d == 2 && m == Month.APRIL)
                            // adjusted holiday
                            || (d == 3 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 25 && m == Month.JUNE)
                            // adjusted holiday
                            || (d == 26 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 1 && m == Month.OCTOBER)
                            // adjusted holiday
                            || (d == 2 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2021) {
            // Tomb Sweeping Day falls on Sunday
            if (// adjusted holiday
                    (d == 10 && m == Month.FEBRUARY)
                            // Lunar New Year
                            || (d >= 11 && d <= 16 && m == Month.FEBRUARY)
                            // Children's Day
                            || (d == 2 && m == Month.APRIL)
                            // adjusted holiday
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 14 && m == Month.JUNE)
                            // adjusted holiday
                            || (d == 20 && m == Month.SEPTEMBER)
                            // Mid-Autumn Festival
                            || (d == 21 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2022) {
            // Mid-Autumn Festival falls on Saturday
            if (// Lunar New Year
                    ((d == 31 && m == Month.JANUARY) || (d <= 4 && m == Month.FEBRUARY))
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 3 && m == Month.JUNE)
                            // adjusted holiday
                            || (d == 9 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2023) {
            if (// adjusted holiday
                    (d == 20 && m == Month.JANUARY)
                            // Lunar New Year
                            || (d >= 21 && d <= 24 && m == Month.JANUARY)
                            // adjusted holiday
                            || (d >= 25 && d <= 27 && m == Month.JANUARY)
                            // adjusted holiday
                            || (d == 27 && m == Month.FEBRUARY)
                            // adjusted holiday
                            || (d == 3 && m == Month.APRIL)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb Sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 22 && m == Month.JUNE)
                            // adjusted holiday
                            || (d == 23 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 29 && m == Month.SEPTEMBER)
                            // adjusted holiday
                            || (d == 9 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2024) {
            if (// adjusted holiday
                    (d == 8 && m == Month.FEBRUARY)
                            // Lunar New Year
                            || (d >= 9 && d <= 12 && m == Month.FEBRUARY)
                            // adjusted holiday
                            || (d >= 13 && d <= 14 && m == Month.FEBRUARY)
                            // Children's Day
                            || (d == 4 && m == Month.APRIL)
                            // Tomb-sweeping Day
                            || (d == 5 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 10 && m == Month.JUNE)
                            // Mid-autumn/Moon Festival
                            || (d == 17 && m == Month.SEPTEMBER)
            )
                return false;
        }

        if (y == 2025) {
            // Dragon Boat Festival falls on Saturday
            if (// adjusted holiday
                    (d >= 23 && d <= 24 && m == Month.JANUARY)
                            // Lunar New Year
                            || (d >= 27 && d <= 31 && m == Month.JANUARY)
                            // adjusted holiday
                            || (d == 3 && m == Month.APRIL)
                            // Children's Day & Tomb-sweeping Day
                            || (d == 4 && m == Month.APRIL)
                            // adjusted holiday
                            || (d == 30 && m == Month.MAY)
                            // Mid-Autumn Festival
                            || (d == 6 && m == Month.OCTOBER)
            )
                return false;
        }

        if (y == 2026) {
            if (// adjusted holiday
                    (d >= 12 && d <= 13 && m == Month.FEBRUARY)
                            // Lunar New Year
                            || (d >= 16 && d <= 20 && m == Month.FEBRUARY)
                            // adjusted holiday
                            || (d == 3 && m == Month.APRIL)
                            // adjusted holiday (Tomb-sweeping Day falls on Sunday)
                            || (d == 6 && m == Month.APRIL)
                            // Dragon Boat Festival
                            || (d == 19 && m == Month.JUNE)
                            // Mid-Autumn Festival
                            || (d == 25 && m == Month.SEPTEMBER)
            )
                return false;
        }

        return true;
    }
}
