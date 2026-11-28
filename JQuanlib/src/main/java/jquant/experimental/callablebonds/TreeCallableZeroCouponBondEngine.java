package jquant.experimental.callablebonds;

import jquant.Handle;
import jquant.TimeGrid;
import jquant.models.ShortRateModel;
import jquant.termstructures.YieldTermStructure;

/**
 * Numerical lattice engine for callable zero coupon bonds.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/treecallablebondengine.hpp}.
 */
public class TreeCallableZeroCouponBondEngine
        extends TreeCallableFixedRateBondEngine {

    public TreeCallableZeroCouponBondEngine(final ShortRateModel model,
                                            final int timeSteps,
                                            final Handle<YieldTermStructure> termStructure) {
        super(model, timeSteps, termStructure);
    }

    public TreeCallableZeroCouponBondEngine(final ShortRateModel model,
                                            final int timeSteps) {
        super(model, timeSteps);
    }

    public TreeCallableZeroCouponBondEngine(final ShortRateModel model,
                                            final TimeGrid timeGrid,
                                            final Handle<YieldTermStructure> termStructure) {
        super(model, timeGrid, termStructure);
    }

    public TreeCallableZeroCouponBondEngine(final ShortRateModel model,
                                            final TimeGrid timeGrid) {
        super(model, timeGrid);
    }
}
