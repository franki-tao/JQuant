package jquant.indexes;

import jquant.Currency;
import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Period;
import jquant.time.calendars.Japan;
import jquant.time.daycounters.Actual360;

/**
 * Japanese Yen LIBOR fixed by ICE in London. Use TIBOR for the Tokyo fixing.
 *
 * <p>Port of official {@code ql/indexes/ibor/jpylibor.hpp}:
 * {@code Libor("JPYLibor", tenor, 2, JPYCurrency(), Japan(), Actual360(), h)}.
 *
 * <p>Official also defines {@code DailyTenorJPYLibor}; that class is not
 * ported here because the {@code DailyTenorLibor} base class does not exist
 * in this port.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/ibor/jpylibor.hpp
 */
public class JPYLibor extends Libor {
    public JPYLibor(Period tenor) {
        this(tenor, null);
    }

    public JPYLibor(Period tenor, Handle<YieldTermStructure> h) {
        super("JPYLibor", tenor, 2, jpy(),
                new Japan(), new Actual360(), h);
    }

    private static Currency jpy() {
        return Currencies.jpy();
    }
}
