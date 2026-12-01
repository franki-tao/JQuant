package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.TurkeyImpl;

/**
 * Turkish calendar (Istanbul Stock Exchange), from
 * {@code ql/time/calendars/turkey.cpp}.
 */
public class Turkey extends Calendar {
    public Turkey() {
        super();
        impl_ = new TurkeyImpl();
    }
}
