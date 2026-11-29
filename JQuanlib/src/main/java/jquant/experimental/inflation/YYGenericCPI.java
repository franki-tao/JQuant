package jquant.experimental.inflation;

import jquant.Currency;
import jquant.Handle;
import jquant.indexes.CustomRegion;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Frequency;
import jquant.time.Period;

/**
 * Quoted year-on-year generic CPI (i.e. not a ratio).
 *
 * <p>Port of {@code YYGenericCPI} and its {@code GenericRegion} from
 * {@code ql/experimental/inflation/genericindexes.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/genericindexes.hpp
 */
public class YYGenericCPI extends YoYInflationIndex {

    private static final CustomRegion GENERIC_REGION =
            new CustomRegion("Generic", "GENERIC");

    public YYGenericCPI(Frequency frequency,
                        boolean revised,
                        Period lag,
                        Currency ccy,
                        Handle<YoYInflationTermStructure> ts) {
        super("YY_CPI", GENERIC_REGION, revised, frequency, lag, ccy, ts);
    }
}
