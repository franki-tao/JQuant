package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.Switzerland;
import jquant.time.daycounters.Actual360;

/**
 * SARON (Swiss Average Rate Overnight) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/saron.{hpp,cpp}}.
 */
public class Saron extends OvernightIndex {
    public Saron() {
        this(new Handle<>(null, false));
    }

    public Saron(Handle<YieldTermStructure> h) {
        super("SARON", 0, Currencies.chf(), new Switzerland(), new Actual360(), h);
    }

    @Override
    public Saron clone(Handle<YieldTermStructure> h) {
        return new Saron(h);
    }
}
