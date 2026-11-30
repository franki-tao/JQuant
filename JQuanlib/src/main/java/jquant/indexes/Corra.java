package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.Canada;
import jquant.time.daycounters.Actual365Fixed;

/**
 * CORRA (Canadian Overnight Repo Rate Average) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/corra.{hpp,cpp}}.
 */
public class Corra extends OvernightIndex {
    public Corra() {
        this(new Handle<>(null, false));
    }

    public Corra(Handle<YieldTermStructure> h) {
        super("CORRA", 0, Currencies.cad(), new Canada(), new Actual365Fixed(), h);
    }

    @Override
    public Corra clone(Handle<YieldTermStructure> h) {
        return new Corra(h);
    }
}
