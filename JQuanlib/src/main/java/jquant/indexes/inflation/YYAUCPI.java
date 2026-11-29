package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.AustraliaRegion;
import jquant.indexes.Currencies;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** Quoted year-on-year AU CPI. Port of {@code ql/indexes/inflation/aucpi.hpp}. */
public class YYAUCPI extends YoYInflationIndex {
    public YYAUCPI(Frequency frequency, boolean revised) {
        this(frequency, revised, null);
    }

    public YYAUCPI(Frequency frequency, boolean revised,
                   Handle<YoYInflationTermStructure> ts) {
        super("YY_CPI", new AustraliaRegion(), revised, frequency,
                new Period(2, MONTHS), Currencies.aud(), ts);
    }
}
