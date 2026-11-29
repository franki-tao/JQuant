package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.UKRegion;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** UK Retail Price Inflation Index. Port of {@code ql/indexes/inflation/ukrpi.hpp}. */
public class UKRPI extends ZeroInflationIndex {
    public UKRPI() {
        this(null);
    }

    public UKRPI(Handle<ZeroInflationTermStructure> ts) {
        super("RPI", new UKRegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.gbp(), ts);
    }
}
