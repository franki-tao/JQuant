package jquant.indexes.inflation;

import jquant.Handle;
import jquant.indexes.AustraliaRegion;
import jquant.indexes.Currencies;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.time.TimeUnit.MONTHS;

/** AU CPI index (either quarterly or annual). Port of {@code ql/indexes/inflation/aucpi.hpp}. */
public class AUCPI extends ZeroInflationIndex {
    public AUCPI(Frequency frequency, boolean revised) {
        this(frequency, revised, null);
    }

    public AUCPI(Frequency frequency, boolean revised,
                 Handle<ZeroInflationTermStructure> ts) {
        super("CPI", new AustraliaRegion(), revised, frequency,
                new Period(2, MONTHS), Currencies.aud(), ts);
    }
}
