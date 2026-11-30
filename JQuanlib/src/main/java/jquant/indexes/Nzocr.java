package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.NewZealand;
import jquant.time.daycounters.Actual365Fixed;

/**
 * Nzocr (New Zealand official cash rate) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/nzocr.hpp}.
 */
public class Nzocr extends OvernightIndex {
    public Nzocr() {
        this(new Handle<>(null, false));
    }

    public Nzocr(Handle<YieldTermStructure> h) {
        super("Nzocr", 0, Currencies.nzd(), new NewZealand(), new Actual365Fixed(), h);
    }

    @Override
    public Nzocr clone(Handle<YieldTermStructure> h) {
        return new Nzocr(h);
    }
}
