package jquant.time.calendars.impl;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Weekday;

/**
 * Korean Exchange holidays, from {@code ql/time/calendars/southkorea.cpp}
 * ({@code KrxImpl}).
 */
public class SouthKoreaKrxImpl extends SouthKoreaSettlementImpl {
    @Override
    public boolean isBusinessDay(Date date) {
        // public holidays
        if (!super.isBusinessDay(date))
            return false;

        int d = date.dayOfMonth();
        Weekday w = date.weekday();
        Month m = date.month();
        int y = date.year();

        if (// Year-end closing
            ((((d == 29 || d == 30) && w == Weekday.FRIDAY) || d == 31)
                    && m == Month.DECEMBER))
            return false;
        if (// occasional closing days (KRX day)
            (d == 6 && m == Month.MAY && y == 2016)
                    || (d == 2 && m == Month.OCTOBER && y == 2017))
            return false;

        return true;
    }
}
