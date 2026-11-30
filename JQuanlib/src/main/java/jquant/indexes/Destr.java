package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.Denmark;
import jquant.time.daycounters.Actual360;

/**
 * DESTR (Denmark Short-Term Rate) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/destr.hpp}.
 */
public class Destr extends OvernightIndex {
    public Destr() {
        this(new Handle<>(null, false));
    }

    public Destr(Handle<YieldTermStructure> h) {
        super("DESTR", 0, Currencies.dkk(), new Denmark(), new Actual360(), h);
    }

    @Override
    public Destr clone(Handle<YieldTermStructure> h) {
        return new Destr(h);
    }
}
