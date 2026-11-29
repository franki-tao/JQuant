package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.EURegion;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** Quoted year-on-year EU HICP. Port of {@code ql/indexes/inflation/euhicp.hpp}. */
public class YYEUHICP extends YoYInflationIndex {
    public YYEUHICP() {
        this(null);
    }

    public YYEUHICP(Handle<YoYInflationTermStructure> ts) {
        super("YY_HICP", new EURegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.eur(), ts);
    }
}
