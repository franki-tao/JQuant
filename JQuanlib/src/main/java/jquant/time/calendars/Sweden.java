package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.SwedenImpl;

/**
 * Swedish calendar, from {@code ql/time/calendars/sweden.cpp}.
 */
public class Sweden extends Calendar {
    public Sweden() {
        super();
        impl_ = new SwedenImpl();
    }
}
