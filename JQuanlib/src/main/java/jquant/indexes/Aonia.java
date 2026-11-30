package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.Australia;
import jquant.time.daycounters.Actual365Fixed;

/**
 * Aonia (Australia Overnight Index Average) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/aonia.hpp}.
 */
public class Aonia extends OvernightIndex {
    public Aonia() {
        this(new Handle<>(null, false));
    }

    public Aonia(Handle<YieldTermStructure> h) {
        super("Aonia", 0, Currencies.aud(), new Australia(), new Actual365Fixed(), h);
    }

    @Override
    public Aonia clone(Handle<YieldTermStructure> h) {
        return new Aonia(h);
    }
}
