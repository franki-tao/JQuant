package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.Sweden;
import jquant.time.daycounters.Actual360;

/**
 * SWESTR (Swedish krona Short Term Rate) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/swestr.hpp}.
 */
public class Swestr extends OvernightIndex {
    public Swestr() {
        this(new Handle<>(null, false));
    }

    public Swestr(Handle<YieldTermStructure> h) {
        super("SWESTR", 0, Currencies.sek(), new Sweden(), new Actual360(), h);
    }

    @Override
    public Swestr clone(Handle<YieldTermStructure> h) {
        return new Swestr(h);
    }
}
