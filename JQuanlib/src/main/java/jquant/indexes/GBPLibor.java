package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Period;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.daycounters.Actual365Fixed;

/**
 * GBP LIBOR, fixed in London against the UK exchange calendar.
 *
 * <p>Mirrors {@code ql/indexes/ibor/gbplibor.hpp}: no settlement days, GBP
 * currency, United Kingdom (exchange) calendar, Actual/365 Fixed.
 *
 * <p>GBP LIBOR was discontinued as of 2021.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/ibor/gbplibor.hpp
 */
public class GBPLibor extends Libor {
    public GBPLibor(Period tenor) {
        this(tenor, null);
    }

    public GBPLibor(Period tenor, Handle<YieldTermStructure> h) {
        super("GBPLibor", tenor, 0, Currencies.gbp(),
                new UnitedKingdom(UnitedKingdom.Market.Exchange),
                new Actual365Fixed(), h);
    }
}
