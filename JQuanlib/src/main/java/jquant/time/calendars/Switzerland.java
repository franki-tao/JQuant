package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.SwitzerlandImpl;

/**
 * Swiss calendar, from {@code ql/time/calendars/switzerland.cpp}.
 */
public class Switzerland extends Calendar {
    public Switzerland() {
        super();
        impl_ = new SwitzerlandImpl();
    }
}
