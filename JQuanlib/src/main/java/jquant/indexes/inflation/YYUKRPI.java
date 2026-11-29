package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.UKRegion;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** Quoted year-on-year UK RPI. Port of {@code ql/indexes/inflation/ukrpi.hpp}. */
public class YYUKRPI extends YoYInflationIndex {
    public YYUKRPI() {
        this(null);
    }

    public YYUKRPI(Handle<YoYInflationTermStructure> ts) {
        super("YY_RPI", new UKRegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.gbp(), ts);
    }
}
