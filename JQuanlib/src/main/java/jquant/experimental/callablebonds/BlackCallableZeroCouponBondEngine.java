package jquant.experimental.callablebonds;

import jquant.Handle;
import jquant.Quote;
import jquant.termstructures.YieldTermStructure;

/**
 * Black-formula callable zero coupon bond engine.
 *
 * <p>Callable zero coupon bond, where the embedded (European) option price is
 * assumed to obey the Black formula. Follows "European bond option" treatment
 * in Hull, Fourth Edition, Chapter 20.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/blackcallablebondengine.hpp}.
 */
public class BlackCallableZeroCouponBondEngine
        extends BlackCallableFixedRateBondEngine {

    public BlackCallableZeroCouponBondEngine(final Handle<Quote> fwdYieldVol,
                                             final Handle<YieldTermStructure> discountCurve) {
        super(fwdYieldVol, discountCurve);
    }

    /**
     * Structure-taking official constructor; exposed as a factory because it
     * has the same Java erasure as the {@code Handle<Quote>} one.
     */
    public static BlackCallableZeroCouponBondEngine fromVolatilityStructure(
            final Handle<CallableBondVolatilityStructure> yieldVolStructure,
            final Handle<YieldTermStructure> discountCurve) {
        return new BlackCallableZeroCouponBondEngine(yieldVolStructure,
                discountCurve, true);
    }

    private BlackCallableZeroCouponBondEngine(
            final Handle<CallableBondVolatilityStructure> yieldVolStructure,
            final Handle<YieldTermStructure> discountCurve,
            boolean ignored) {
        super(yieldVolStructure, discountCurve, true);
    }
}
