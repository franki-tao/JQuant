package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.EURegion;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** EU HICPXT index. Port of {@code ql/indexes/inflation/euhicp.hpp}. */
public class EUHICPXT extends ZeroInflationIndex {
    public EUHICPXT() {
        this(null);
    }

    public EUHICPXT(Handle<ZeroInflationTermStructure> ts) {
        super("HICPXT", new EURegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.eur(), ts);
    }
}
