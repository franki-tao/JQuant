package jquant.pricingengines.swap;

import jquant.Handle;
import jquant.Lattice;
import jquant.TimeGrid;
import jquant.instruments.VanillaSwap;
import jquant.models.ShortRateModel;
import jquant.models.TermStructureConsistentModel;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.pricingengines.LatticeShortRateModelEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.Collections;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Numerical lattice engine for simple swaps.
 *
 * <p>Ported from QuantLib
 * {@code ql/pricingengines/swap/treeswapengine.{hpp,cpp}}. Java has no way
 * to instantiate the official {@code VanillaSwap::arguments} template pair, so
 * this engine uses a subclass of the discounting swap arguments which also
 * holds the live swap that {@code DiscretizedSwap} reads its legs from.
 */
public class TreeVanillaSwapEngine
        extends LatticeShortRateModelEngine<TreeVanillaSwapEngine.arguments,
        DiscountingSwapEngine.results> {

    /** Official {@code VanillaSwap::arguments}, carrying the live swap. */
    public static class arguments extends DiscountingSwapEngine.arguments {
        public VanillaSwap swap;
    }

    private final Handle<YieldTermStructure> termStructure_;

    public TreeVanillaSwapEngine(ShortRateModel model, int timeSteps) {
        this(model, timeSteps, new Handle<>(null, false));
    }

    /**
     * The term structure is only needed when the short-rate model cannot
     * provide one itself.
     */
    public TreeVanillaSwapEngine(ShortRateModel model,
                                 int timeSteps,
                                 Handle<YieldTermStructure> termStructure) {
        super(model, timeSteps, new TreeVanillaSwapEngine.arguments(),
                new DiscountingSwapEngine.results());
        termStructure_ = termStructure;
        registerWith(termStructure_.get());
    }

    public TreeVanillaSwapEngine(ShortRateModel model, TimeGrid timeGrid) {
        this(model, timeGrid, new Handle<>(null, false));
    }

    public TreeVanillaSwapEngine(ShortRateModel model,
                                 TimeGrid timeGrid,
                                 Handle<YieldTermStructure> termStructure) {
        super(model, timeGrid, new TreeVanillaSwapEngine.arguments(),
                new DiscountingSwapEngine.results());
        termStructure_ = termStructure;
        registerWith(termStructure_.get());
    }

    @Override
    public void calculate() {
        QL_REQUIRE(model_ != null, "no model specified");

        final Date referenceDate;
        final DayCounter dayCounter;

        if (model_ instanceof TermStructureConsistentModel) {
            final TermStructureConsistentModel tsmodel =
                    (TermStructureConsistentModel) model_;
            referenceDate = tsmodel.termStructure().currentLink().referenceDate();
            dayCounter = tsmodel.termStructure().currentLink().dayCounter();
        } else {
            referenceDate = termStructure_.currentLink().referenceDate();
            dayCounter = termStructure_.currentLink().dayCounter();
        }

        final DiscretizedSwap swap =
                new DiscretizedSwap(arguments_.swap, referenceDate, dayCounter);
        final List<Double> times = swap.mandatoryTimes();

        final Lattice lattice;
        if (lattice_ != null) {
            lattice = lattice_;
        } else {
            final TimeGrid timeGrid = new TimeGrid(times, timeSteps_);
            lattice = model_.tree(timeGrid);
        }

        final double maxTime = Collections.max(times);
        swap.initialize(lattice, maxTime);
        swap.rollback(0.0);

        results_.value = swap.presentValue();
    }
}
