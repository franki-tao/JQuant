package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.daycounters.Actual365Fixed;

/**
 * SONIA (Sterling Overnight Index Average) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/sonia.{hpp,cpp}}.
 */
public class Sonia extends OvernightIndex {
    public Sonia() {
        this(new Handle<>(null, false));
    }

    public Sonia(Handle<YieldTermStructure> h) {
        super("Sonia", 0, Currencies.gbp(),
                new UnitedKingdom(UnitedKingdom.Market.Exchange),
                new Actual365Fixed(), h);
    }

    @Override
    public Sonia clone(Handle<YieldTermStructure> h) {
        return new Sonia(h);
    }
}
