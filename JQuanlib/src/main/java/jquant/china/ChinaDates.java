package jquant.china;

import jquant.time.Date;
import jquant.time.Month;
import jquant.time.calendars.China;

import java.time.LocalDate;

final class ChinaDates {
    static final int LAST_HOLIDAY_YEAR = 2026;

    private ChinaDates() {}

    static Date date(LocalDate d) {
        if (d == null || d.getYear() < 1901 || d.getYear() > 2199)
            throw new IllegalArgumentException("Expected date in 1901–2199");
        return new Date(d.getDayOfMonth(), Month.fromValue(d.getMonthValue()), d.getYear());
    }

    static LocalDate local(Date d) {
        return LocalDate.of(d.year(), d.month().getValue(), d.dayOfMonth());
    }

    static void checkBusinessDay(China calendar, LocalDate d, String field) {
        if (d == null || d.getYear() < 2005 || d.getYear() > 2198 || !calendar.isBusinessDay(date(d)))
            throw new IllegalArgumentException(field + " must be a business day in 2005–2198");
    }
}
