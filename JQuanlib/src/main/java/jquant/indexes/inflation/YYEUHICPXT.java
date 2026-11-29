package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.Currencies;
import jquant.indexes.EURegion;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** Quoted year-on-year EU HICPXT. Port of {@code ql/indexes/inflation/euhicp.hpp}. */
public class YYEUHICPXT extends YoYInflationIndex {
    public YYEUHICPXT() {
        this(null);
    }

    public YYEUHICPXT(Handle<YoYInflationTermStructure> ts) {
        super("YY_HICPXT", new EURegion(), false, Frequency.MONTHLY,
                new Period(1, MONTHS), Currencies.eur(), ts);
    }
}
