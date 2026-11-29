package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.USRegion;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** Quoted year-on-year US CPI. Port of {@code ql/indexes/inflation/uscpi.hpp}. */
public class YYUSCPI extends YoYInflationIndex {
    public YYUSCPI() {
        this(null);
    }

    public YYUSCPI(Handle<YoYInflationTermStructure> ts) {
        super("YY_CPI", new USRegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.usd(), ts);
    }
}
