package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.UKRegion;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** UK HICP index. Port of {@code ql/indexes/inflation/ukhicp.hpp}. */
public class UKHICP extends ZeroInflationIndex {
    public UKHICP() {
        this(null);
    }

    public UKHICP(Handle<ZeroInflationTermStructure> ts) {
        super("HICP", new UKRegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.gbp(), ts);
    }
}
