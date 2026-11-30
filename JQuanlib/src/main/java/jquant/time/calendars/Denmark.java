package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.DenmarkImpl;

/**
 * Danish calendar, from {@code ql/time/calendars/denmark.cpp}.
 */
public class Denmark extends Calendar {
    public Denmark() {
        super();
        impl_ = new DenmarkImpl();
    }
}
