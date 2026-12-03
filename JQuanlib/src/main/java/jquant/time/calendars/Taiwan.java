package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.TaiwanTsecImpl;

/**
 * Taiwan calendar.
 *
 * <p>Only the TSEC (Taiwan Stock Exchange) market is defined, mirrored from
 * {@code ql/time/calendars/taiwan.hpp}.
 */
public class Taiwan extends Calendar {
    public enum Market {
        TSEC //!< Taiwan Stock Exchange
    }

    public Taiwan(Market market) {
        // All calendar instances share the same implementation instance in the
        // official library; the market argument is currently ignored.
        impl_ = new TaiwanTsecImpl();
    }

    public Taiwan() {
        this(Market.TSEC);
    }
}
