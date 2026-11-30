package jquant.time.calendars;

import jquant.time.Calendar;
import jquant.time.calendars.impl.SouthKoreaKrxImpl;
import jquant.time.calendars.impl.SouthKoreaSettlementImpl;

/**
 * South Korean calendar, from {@code ql/time/calendars/southkorea.cpp}.
 */
public class SouthKorea extends Calendar {
    /** South Korean markets. */
    public enum Market {
        SETTLEMENT, //!< Public holidays
        KRX         //!< Korea Exchange
    }

    public SouthKorea(Market market) {
        super();
        switch (market) {
            case SETTLEMENT:
                impl_ = new SouthKoreaSettlementImpl();
                break;
            case KRX:
                impl_ = new SouthKoreaKrxImpl();
                break;
            default:
                throw new IllegalArgumentException("unknown market");
        }
    }

    public SouthKorea() {
        this(Market.KRX);
    }
}
