package jquant.indexes.inflation;

import jquant.Currency;
import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.EURegion;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/**
 * EU HICP index.
 *
 * <p>Port of {@code ql/indexes/inflation/euhicp.hpp}.
 */
public class EUHICP extends ZeroInflationIndex {
    public EUHICP() {
        this(null);
    }

    public EUHICP(Handle<ZeroInflationTermStructure> ts) {
        super("HICP", new EURegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.eur(), ts);
    }
}
