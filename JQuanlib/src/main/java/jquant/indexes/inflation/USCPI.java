package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.USRegion;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** US CPI index. Port of {@code ql/indexes/inflation/uscpi.hpp}. */
public class USCPI extends ZeroInflationIndex {
    public USCPI() {
        this(null);
    }

    public USCPI(Handle<ZeroInflationTermStructure> ts) {
        super("CPI", new USRegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.usd(), ts);
    }
}
