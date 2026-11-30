package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.Japan;
import jquant.time.daycounters.Actual365Fixed;

/**
 * Tonar (Tokyo Overnight Average Rate) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/tonar.hpp}.
 */
public class Tonar extends OvernightIndex {
    public Tonar() {
        this(new Handle<>(null, false));
    }

    public Tonar(Handle<YieldTermStructure> h) {
        super("Tonar", 0, Currencies.jpy(), new Japan(), new Actual365Fixed(), h);
    }

    @Override
    public Tonar clone(Handle<YieldTermStructure> h) {
        return new Tonar(h);
    }
}
