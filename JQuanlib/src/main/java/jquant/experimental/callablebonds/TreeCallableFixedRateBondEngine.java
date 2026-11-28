package jquant.experimental.callablebonds;

import jquant.Handle;
import jquant.Lattice;
import jquant.TimeGrid;
import jquant.models.ShortRateModel;
import jquant.models.TermStructureConsistentModel;
import jquant.models.shortrate.OneFactorModel;
import jquant.pricingengines.LatticeShortRateModelEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Numerical lattice engine for callable fixed rate bonds.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/treecallablebondengine.{hpp,cpp}}.
 */
public class TreeCallableFixedRateBondEngine
        extends LatticeShortRateModelEngine<CallableBond.arguments, CallableBond.results> {

    private final Handle<YieldTermStructure> termStructure_;

    /*! \note the term structure is only needed when the short-rate
     *        model cannot provide one itself. */
    public TreeCallableFixedRateBondEngine(final ShortRateModel model,
                                           int timeSteps,
                                           Handle<YieldTermStructure> termStructure) {
        super(model, timeSteps, new CallableBond.arguments(),
                new CallableBond.results());
        termStructure_ = termStructure;
        registerWith(termStructure_.get());
    }

    public TreeCallableFixedRateBondEngine(final ShortRateModel model,
                                           int timeSteps) {
        this(model, timeSteps, new Handle<>(null, false));
    }

    public TreeCallableFixedRateBondEngine(final ShortRateModel model,
                                           final TimeGrid timeGrid,
                                           Handle<YieldTermStructure> termStructure) {
        super(model, timeGrid, new CallableBond.arguments(),
                new CallableBond.results());
        termStructure_ = termStructure;
        registerWith(termStructure_.get());
    }

    public TreeCallableFixedRateBondEngine(final ShortRateModel model,
                                           final TimeGrid timeGrid) {
        this(model, timeGrid, new Handle<>(null, false));
    }

    @Override
    public void calculate() {
        calculateWithSpread(arguments_.spread);
    }

    private void calculateWithSpread(double s) {
        QL_REQUIRE(model_ != null, "no model specified");

        Handle<YieldTermStructure> discountCurve;
        if (model_ instanceof TermStructureConsistentModel tsmodel) {
            discountCurve = tsmodel.termStructure();
        } else {
            QL_REQUIRE(!termStructure_.empty(),
                    "no term structure specified");
            discountCurve = termStructure_;
        }

        DiscretizedCallableFixedRateBond callableBond =
                new DiscretizedCallableFixedRateBond(arguments_, discountCurve);
        Lattice lattice;

        if (lattice_ != null) {
            lattice = lattice_;
        } else {
            List<Double> times = callableBond.mandatoryTimes();
            TimeGrid timeGrid = new TimeGrid(times, timeSteps_);
            lattice = model_.tree(timeGrid);
        }

        if (s != 0.0) {
            QL_REQUIRE(lattice instanceof OneFactorModel.ShortRateTree,
                    "Spread is not supported for trees other than OneFactorModel");
            ((OneFactorModel.ShortRateTree) lattice).setSpread(s);
        }

        Date referenceDate = discountCurve.currentLink().referenceDate();
        DayCounter dayCounter = discountCurve.currentLink().dayCounter();
        double redemptionTime = dayCounter.yearFraction(referenceDate,
                arguments_.redemptionDate);

        callableBond.initialize(lattice, redemptionTime);
        callableBond.rollback(0.0);

        results_.value = callableBond.presentValue();

        double d = discountCurve.currentLink().discount(arguments_.settlementDate);
        results_.settlementValue = results_.value / d;
    }
}
