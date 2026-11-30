package jquant.indexes;

import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.calendars.SouthKorea;
import jquant.time.daycounters.Actual365Fixed;

/**
 * KOFR (Korea Overnight Financing Repo Rate) overnight index.
 *
 * <p>Port of QuantLib {@code ql/indexes/ibor/kofr.{hpp,cpp}}.
 */
public class Kofr extends OvernightIndex {
    public Kofr() {
        this(new Handle<>(null, false));
    }

    public Kofr(Handle<YieldTermStructure> h) {
        super("KOFR", 0, Currencies.krw(),
                new SouthKorea(SouthKorea.Market.SETTLEMENT),
                new Actual365Fixed(), h);
    }

    @Override
    public Kofr clone(Handle<YieldTermStructure> h) {
        return new Kofr(h);
    }
}
