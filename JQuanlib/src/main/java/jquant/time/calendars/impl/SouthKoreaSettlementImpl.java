package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;
import jquant.time.impl.CalendarImpl;

/**
 * South-Korean public holidays, from
 * {@code ql/time/calendars/southkorea.cpp} ({@code SettlementImpl}).
 */
public class SouthKoreaSettlementImpl extends CalendarImpl {
    @Override
    public String name() {
        return "South-Korean settlement";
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
        return !isWeekend(w)
                // New Year's Day
                && !(d == 1 && m == Month.JANUARY)
                // Independence Day
                && !(d == 1 && m == Month.MARCH)
                && !(w == Weekday.MONDAY && (d == 2 || d == 3) && m == Month.MARCH && y > 2021)
                // Arbor Day
                && !(d == 5 && m == Month.APRIL && y <= 2005)
                // Labour Day
                && !(d == 1 && m == Month.MAY)
                && !(w == Weekday.MONDAY && (d == 2 || d == 3) && m == Month.MAY && y >= 2026)
                // Children's Day
                && !(d == 5 && m == Month.MAY)
                && !(w == Weekday.MONDAY && (d == 6 || d == 7) && m == Month.MAY && y > 2013)
                // Memorial Day
                && !(d == 6 && m == Month.JUNE)
                // Constitution Day
                && !(d == 17 && m == Month.JULY && (y <= 2007 || y >= 2026))
                && !(w == Weekday.MONDAY && (d == 18 || d == 19) && m == Month.JULY && y >= 2026)
                // Liberation Day
                && !(d == 15 && m == Month.AUGUST)
                && !(w == Weekday.MONDAY && (d == 16 || d == 17) && m == Month.AUGUST && y > 2020)
                // National Foundation Day
                && !(d == 3 && m == Month.OCTOBER)
                && !(w == Weekday.MONDAY && (d == 4 || d == 5) && m == Month.OCTOBER && y > 2020)
                // Christmas Day
                && !(d == 25 && m == Month.DECEMBER)
                && !(w == Weekday.MONDAY && (d == 26 || d == 27) && m == Month.DECEMBER && y > 2022)

                // Lunar New Year
                && !((d == 21 || d == 22 || d == 23) && m == Month.JANUARY && y == 2004)
                && !((d == 8 || d == 9 || d == 10) && m == Month.FEBRUARY && y == 2005)
                && !((d == 28 || d == 29 || d == 30) && m == Month.JANUARY && y == 2006)
                && !(d == 19 && m == Month.FEBRUARY && y == 2007)
                && !((d == 6 || d == 7 || d == 8) && m == Month.FEBRUARY && y == 2008)
                && !((d == 25 || d == 26 || d == 27) && m == Month.JANUARY && y == 2009)
                && !((d == 13 || d == 14 || d == 15) && m == Month.FEBRUARY && y == 2010)
                && !((d == 2 || d == 3 || d == 4) && m == Month.FEBRUARY && y == 2011)
                && !((d == 23 || d == 24) && m == Month.JANUARY && y == 2012)
                && !(d == 11 && m == Month.FEBRUARY && y == 2013)
                && !((d == 30 || d == 31) && m == Month.JANUARY && y == 2014)
                && !((d == 18 || d == 19 || d == 20) && m == Month.FEBRUARY && y == 2015)
                && !((d >= 7 && d <= 10) && m == Month.FEBRUARY && y == 2016)
                && !((d >= 27 && d <= 30) && m == Month.JANUARY && y == 2017)
                && !((d == 15 || d == 16 || d == 17) && m == Month.FEBRUARY && y == 2018)
                && !((d == 4 || d == 5 || d == 6) && m == Month.FEBRUARY && y == 2019)
                && !((d >= 24 && d <= 27) && m == Month.JANUARY && y == 2020)
                && !((d == 11 || d == 12 || d == 13) && m == Month.FEBRUARY && y == 2021)
                && !(((d == 31 && m == Month.JANUARY)
                        || ((d == 1 || d == 2) && m == Month.FEBRUARY)) && y == 2022)
                && !((d == 23 || d == 24) && m == Month.JANUARY && y == 2023)
                && !((d >= 9 && d <= 12) && m == Month.FEBRUARY && y == 2024)
                && !((d == 28 || d == 29 || d == 30) && m == Month.JANUARY && y == 2025)
                && !((d == 16 || d == 17 || d == 18) && m == Month.FEBRUARY && y == 2026)
                && !((d == 8 || d == 9) && m == Month.FEBRUARY && y == 2027)
                && !((d == 26 || d == 27 || d == 28) && m == Month.JANUARY && y == 2028)
                && !((d == 12 || d == 13 || d == 14) && m == Month.FEBRUARY && y == 2029)
                && !((d == 4 || d == 5) && m == Month.FEBRUARY && y == 2030)
                && !((d == 22 || d == 23 || d == 24) && m == Month.JANUARY && y == 2031)
                && !((d == 10 || d == 11 || d == 12) && m == Month.FEBRUARY && y == 2032)
                && !(((d == 31 && m == Month.JANUARY)
                        || ((d == 1 || d == 2) && m == Month.FEBRUARY)) && y == 2033)
                && !((d == 20 || d == 21) && m == Month.FEBRUARY && y == 2034)
                && !((d == 7 || d == 8 || d == 9) && m == Month.FEBRUARY && y == 2035)
                && !((d == 28 || d == 29 || d == 30) && m == Month.JANUARY && y == 2036)
                && !((d == 16 || d == 17) && m == Month.FEBRUARY && y == 2037)
                && !((d == 3 || d == 4 || d == 5) && m == Month.FEBRUARY && y == 2038)
                && !((d == 24 || d == 25 || d == 26) && m == Month.JANUARY && y == 2039)
                && !((d == 13 || d == 14) && m == Month.FEBRUARY && y == 2040)
                && !(((d == 31 && m == Month.JANUARY)
                        || ((d == 1 || d == 2) && m == Month.FEBRUARY)) && y == 2041)
                && !((d == 21 || d == 22 || d == 23) && m == Month.JANUARY && y == 2042)
                && !((d == 9 || d == 10 || d == 11) && m == Month.FEBRUARY && y == 2043)
                && !((((d == 29 || d == 30 || d == 31) && m == Month.JANUARY)
                        || (d == 1 && m == Month.FEBRUARY)) && y == 2044)
                && !((d == 16 || d == 17 || d == 18) && m == Month.FEBRUARY && y == 2045)
                && !((d == 5 || d == 6 || d == 7) && m == Month.FEBRUARY && y == 2046)
                && !((d >= 25 && d <= 28) && m == Month.JANUARY && y == 2047)
                && !((d == 13 || d == 14 || d == 15) && m == Month.FEBRUARY && y == 2048)
                && !((d == 1 || d == 2 || d == 3) && m == Month.FEBRUARY && y == 2049)
                && !((d == 24 || d == 25) && m == Month.JANUARY && y == 2050)

                // Election Days
                && !(d == 15 && m == Month.APRIL && y == 2004)
                && !(d == 31 && m == Month.MAY && y == 2006)
                && !(d == 19 && m == Month.DECEMBER && y == 2007)
                && !(d == 9 && m == Month.APRIL && y == 2008)
                && !(d == 2 && m == Month.JUNE && y == 2010)
                && !(d == 11 && m == Month.APRIL && y == 2012)
                && !(d == 19 && m == Month.DECEMBER && y == 2012)
                && !(d == 4 && m == Month.JUNE && y == 2014)
                && !(d == 13 && m == Month.APRIL && y == 2016)
                && !(d == 9 && m == Month.MAY && y == 2017)
                && !(d == 13 && m == Month.JUNE && y == 2018)
                && !(d == 15 && m == Month.APRIL && y == 2020)
                && !(d == 9 && m == Month.MARCH && y == 2022)
                && !(d == 1 && m == Month.JUNE && y == 2022)
                && !(d == 10 && m == Month.APRIL && y == 2024)
                && !(d == 3 && m == Month.JUNE && y == 2025)
                && !(d == 3 && m == Month.JUNE && y == 2026)
                // Buddha's birthday
                && !(d == 26 && m == Month.MAY && y == 2004)
                && !(d == 15 && m == Month.MAY && y == 2005)
                && !(d == 5 && m == Month.MAY && y == 2006)
                && !(d == 24 && m == Month.MAY && y == 2007)
                && !(d == 12 && m == Month.MAY && y == 2008)
                && !(d == 2 && m == Month.MAY && y == 2009)
                && !(d == 21 && m == Month.MAY && y == 2010)
                && !(d == 10 && m == Month.MAY && y == 2011)
                && !(d == 28 && m == Month.MAY && y == 2012)
                && !(d == 17 && m == Month.MAY && y == 2013)
                && !(d == 6 && m == Month.MAY && y == 2014)
                && !(d == 25 && m == Month.MAY && y == 2015)
                && !(d == 14 && m == Month.MAY && y == 2016)
                && !(d == 3 && m == Month.MAY && y == 2017)
                && !(d == 22 && m == Month.MAY && y == 2018)
                && !(d == 12 && m == Month.MAY && y == 2019)
                && !(d == 30 && m == Month.APRIL && y == 2020)
                && !(d == 19 && m == Month.MAY && y == 2021)
                && !(d == 8 && m == Month.MAY && y == 2022)
                && !(d == 29 && m == Month.MAY && y == 2023)
                && !(d == 15 && m == Month.MAY && y == 2024)
                && !(d == 6 && m == Month.MAY && y == 2025)
                && !(d == 25 && m == Month.MAY && y == 2026)
                && !(d == 13 && m == Month.MAY && y == 2027)
                && !(d == 2 && m == Month.MAY && y == 2028)
                && !(d == 21 && m == Month.MAY && y == 2029)
                && !(d == 9 && m == Month.MAY && y == 2030)
                && !(d == 28 && m == Month.MAY && y == 2031)
                && !(d == 17 && m == Month.MAY && y == 2032)
                && !(d == 6 && m == Month.MAY && y == 2033)
                && !(d == 25 && m == Month.MAY && y == 2034)
                && !(d == 15 && m == Month.MAY && y == 2035)
                && !(d == 6 && m == Month.MAY && y == 2036)
                && !(d == 22 && m == Month.MAY && y == 2037)
                && !(d == 11 && m == Month.MAY && y == 2038)
                && !(d == 2 && m == Month.MAY && y == 2039)
                && !(d == 3 && m == Month.MAY && y == 2039)
                && !(d == 18 && m == Month.MAY && y == 2040)
                && !(d == 7 && m == Month.MAY && y == 2041)
                && !(d == 26 && m == Month.MAY && y == 2042)
                && !(d == 18 && m == Month.MAY && y == 2043)
                && !(d == 6 && m == Month.MAY && y == 2044)
                && !(d == 24 && m == Month.MAY && y == 2045)
                && !(d == 14 && m == Month.MAY && y == 2046)
                && !(d == 2 && m == Month.MAY && y == 2047)
                && !(d == 20 && m == Month.MAY && y == 2048)
                && !(d == 10 && m == Month.MAY && y == 2049)
                && !(d == 30 && m == Month.MAY && y == 2050)

                // Special holiday: 70 years from Independence Day
                && !(d == 14 && m == Month.AUGUST && y == 2015)
                // Special temporary holiday
                && !(d == 17 && m == Month.AUGUST && y == 2020)
                && !(d == 2 && m == Month.OCTOBER && y == 2023)
                && !(d == 1 && m == Month.OCTOBER && y == 2024)
                && !(d == 27 && m == Month.JANUARY && y == 2025)

                // Harvest Moon Day
                && !((d == 27 || d == 28 || d == 29) && m == Month.SEPTEMBER && y == 2004)
                && !((d == 17 || d == 18 || d == 19) && m == Month.SEPTEMBER && y == 2005)
                && !((d == 5 || d == 6 || d == 7) && m == Month.OCTOBER && y == 2006)
                && !((d == 24 || d == 25 || d == 26) && m == Month.SEPTEMBER && y == 2007)
                && !((d == 13 || d == 14 || d == 15) && m == Month.SEPTEMBER && y == 2008)
                && !((d == 2 || d == 3 || d == 4) && m == Month.OCTOBER && y == 2009)
                && !((d == 21 || d == 22 || d == 23) && m == Month.SEPTEMBER && y == 2010)
                && !((d == 12 || d == 13) && m == Month.SEPTEMBER && y == 2011)
                && !((d == 1) && m == Month.OCTOBER && y == 2012)
                && !((d == 18 || d == 19 || d == 20) && m == Month.SEPTEMBER && y == 2013)
                && !((d == 8 || d == 9 || d == 10) && m == Month.SEPTEMBER && y == 2014)
                && !((d == 28 || d == 29) && m == Month.SEPTEMBER && y == 2015)
                && !((d == 14 || d == 15 || d == 16) && m == Month.SEPTEMBER && y == 2016)
                && !((d >= 3 && d <= 6) && m == Month.OCTOBER && y == 2017)
                && !((d >= 23 && d <= 26) && m == Month.SEPTEMBER && y == 2018)
                && !((d == 12 || d == 13 || d == 14) && m == Month.SEPTEMBER && y == 2019)
                && !(((d == 30 && m == Month.SEPTEMBER)
                        || ((d == 1 || d == 2) && m == Month.OCTOBER)) && y == 2020)
                && !((d == 20 || d == 21 || d == 22) && m == Month.SEPTEMBER && y == 2021)
                && !((d == 9 || d == 10 || d == 11) && m == Month.SEPTEMBER && y == 2022)
                && !((d >= 9 && d <= 12) && m == Month.SEPTEMBER && y == 2022)
                && !((d == 28 || d == 29 || d == 30) && m == Month.SEPTEMBER && y == 2023)
                && !((d == 16 || d == 17 || d == 18) && m == Month.SEPTEMBER && y == 2024)
                && !((d == 6 || d == 7 || d == 8) && m == Month.OCTOBER && y == 2025)
                && !((d == 24 || d == 25 || d == 26) && m == Month.SEPTEMBER && y == 2026)
                && !((d == 14 || d == 15 || d == 16) && m == Month.SEPTEMBER && y == 2027)
                && !((d >= 2 && d <= 5) && m == Month.OCTOBER && y == 2028)
                && !((d >= 21 && d <= 24) && m == Month.SEPTEMBER && y == 2029)
                && !((d == 11 || d == 12 || d == 13) && m == Month.SEPTEMBER && y == 2030)
                && !(((d == 30 && m == Month.SEPTEMBER)
                        || ((d == 1 || d == 2) && m == Month.OCTOBER)) && y == 2031)
                && !((d == 20 || d == 21) && m == Month.SEPTEMBER && y == 2032)
                && !((d == 7 || d == 8 || d == 9) && m == Month.SEPTEMBER && y == 2033)
                && !((d == 26 || d == 27 || d == 28) && m == Month.SEPTEMBER && y == 2034)
                && !((d == 17 || d == 18) && m == Month.SEPTEMBER && y == 2035)
                && !((d >= 3 && d <= 7) && m == Month.OCTOBER && y == 2036)
                && !((d == 23 || d == 24 || d == 25) && m == Month.SEPTEMBER && y == 2037)
                && !((d == 13 || d == 14 || d == 15) && m == Month.SEPTEMBER && y == 2038)
                && !((d == 3 || d == 4 || d == 5) && m == Month.OCTOBER && y == 2039)
                && !((d == 20 || d == 21 || d == 22) && m == Month.SEPTEMBER && y == 2040)
                && !((d == 9 || d == 10 || d == 11) && m == Month.SEPTEMBER && y == 2041)
                && !((d == 29 || d == 30) && m == Month.SEPTEMBER && y == 2042)
                && !((d == 16 || d == 17 || d == 18) && m == Month.SEPTEMBER && y == 2043)
                && !((d == 4 || d == 5 || d == 6) && m == Month.OCTOBER && y == 2044)
                && !((d == 25 || d == 26 || d == 27) && m == Month.SEPTEMBER && y == 2045)
                && !((d >= 14 && d <= 17) && m == Month.SEPTEMBER && y == 2046)
                && !((d == 4 || d == 5 || d == 7) && m == Month.OCTOBER && y == 2047)
                && !((d == 21 || d == 22 || d == 23) && m == Month.SEPTEMBER && y == 2048)
                && !((d >= 10 && d <= 13) && m == Month.SEPTEMBER && y == 2049)
                && !((((d == 29 || d == 30) && m == Month.SEPTEMBER)
                        || (d == 1 && m == Month.OCTOBER)) && y == 2050)

                // Hangul Proclamation of Korea
                && !(d == 9 && m == Month.OCTOBER && y >= 2013)
                && !(w == Weekday.MONDAY && (d == 10 || d == 11) && m == Month.OCTOBER && y > 2020);
    }
}
