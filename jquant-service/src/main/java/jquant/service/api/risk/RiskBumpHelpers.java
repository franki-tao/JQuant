package jquant.service.api.risk;

import jquant.Handle;
import jquant.Quote;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.ZeroSpreadedTermStructure;

/**
 * Request-local parallel-shift helpers for workbench risk metrics (DON-82).
 *
 * <p>No static mutable market state. Callers must keep QuantLib work inside
 * {@code QuantExecutionGuard} and must never insert returned curves into a
 * market cache.
 */
public final class RiskBumpHelpers {

    /** One market basis point of a continuous zero yield. */
    public static final double BP = 1.0e-4;

    /** Relative FX spot bump used for FX delta (1%). */
    public static final double FX_RELATIVE = 0.01;

    private RiskBumpHelpers() {
    }

    /**
     * Wrap {@code base} in a request-local continuous zero-spreaded curve.
     * Calls {@link ZeroSpreadedTermStructure#update()} so extrapolation
     * tracks the base curve (the two-arg constructor does not do this).
     */
    public static YieldTermStructure zeroSpreaded(YieldTermStructure base, double spread) {
        if (base == null) {
            throw new IllegalArgumentException("base curve must not be null");
        }
        if (!Double.isFinite(spread)) {
            throw new IllegalArgumentException("spread must be finite");
        }
        ZeroSpreadedTermStructure spreaded = new ZeroSpreadedTermStructure(
                new Handle<>(base, true),
                new Handle<Quote>(new SimpleQuote(spread), true));
        spreaded.update();
        return spreaded;
    }

    /** Spot × (1 + {@link #FX_RELATIVE}). */
    public static double bumpedFxSpot(double spot) {
        if (!Double.isFinite(spot) || spot <= 0.0) {
            throw new IllegalArgumentException("fx spot must be a positive finite number");
        }
        return spot * (1.0 + FX_RELATIVE);
    }
}
