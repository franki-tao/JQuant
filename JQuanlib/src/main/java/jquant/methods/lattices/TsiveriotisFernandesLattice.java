package jquant.methods.lattices;

import jquant.DiscretizedAsset;
import jquant.math.Array;
import jquant.methods.lattices.impl.TreeLatticeImpl;
import jquant.pricingengines.bond.DiscretizedConvertible;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close;

//! Binomial lattice approximating the Tsiveriotis-Fernandes model
/*! At this time, this lattice only works with the DiscretizedConvertible class.

    \ingroup lattices
*/
public class TsiveriotisFernandesLattice extends BlackScholesLattice {
    private double creditSpread_;

    public TsiveriotisFernandesLattice(TreeLatticeImpl tree, double riskFreeRate, double end, int steps,
                                       double creditSpread, double volatility, double divYield) {
        super(tree, riskFreeRate, end, steps);
        creditSpread_ = creditSpread;
        QL_REQUIRE(this.pu_ <= 1.0,
                "probability (" + this.pu_ + ") higher than one");
        QL_REQUIRE(this.pu_ >= 0.0,
                "negative (" + this.pu_ + ") probability");
    }

    /**
     * Tree-based constructor matching the official
     * {@code TsiveriotisFernandesLattice<T>(const ext::shared_ptr<T>&, ...)}.
     */
    public TsiveriotisFernandesLattice(BinomialTree<?> tree, double riskFreeRate, double end, int steps,
                                       double creditSpread, double volatility, double divYield) {
        super(tree, riskFreeRate, end, steps);
        creditSpread_ = creditSpread;
        QL_REQUIRE(this.pu_ <= 1.0,
                "probability (" + this.pu_ + ") higher than one");
        QL_REQUIRE(this.pu_ >= 0.0,
                "negative (" + this.pu_ + ") probability");
    }

    /** Official inspector {@code creditSpread()}. */
    public double creditSpread() {
        return creditSpread_;
    }

    /** Legacy misspelling kept as a delegating alias. */
    public double reditSpread() {
        return creditSpread_;
    }

    protected void stepback(
            int i,
            Array values,
            Array conversionProbability,
            Array spreadAdjustedRate,
            Array newValues,
            Array newConversionProbability,
            Array newSpreadAdjustedRate) {

        for (int j = 0; j < size(i); j++) {

            // new conversion probability is calculated via backward
            // induction using up and down probabilities on tree on
            // previous conversion probabilities, ie weighted average
            // of previous probabilities.
            newConversionProbability.set(j,
                    pd_ * conversionProbability.get(j) +
                            pu_ * conversionProbability.get(j + 1));

            // Use blended discounting rate
            newSpreadAdjustedRate.set(j,
                    newConversionProbability.get(j) * riskFreeRate_ +
                            (1 - newConversionProbability.get(j)) * (riskFreeRate_ + creditSpread_));

            newValues.set(j,
                    (this.pd_ * values.get(j) / (1 + (spreadAdjustedRate.get(j) * this.dt_)))
                            + (this.pu_ * values.get(j + 1) / (1 + (spreadAdjustedRate.get(j + 1) * this.dt_))));

        }
    }

    @Override
    public void rollback(DiscretizedAsset asset, double to) {
        partialRollback(asset, to);
        asset.adjustValues();
    }

    @Override
    public void partialRollback(DiscretizedAsset asset, double to) {
        double from = asset.time();

        if (close(from, to))
            return;

        QL_REQUIRE(from > to,
                "cannot roll the asset back to" + to
                        + " (it is already at t = " + from + ")");

        QL_REQUIRE(asset instanceof DiscretizedConvertible,
                "TsiveriotisFernandesLattice requires a DiscretizedConvertible asset");
        DiscretizedConvertible convertible = (DiscretizedConvertible) asset;

        int iFrom = t_.index(from);
        int iTo = t_.index(to);

        for (int i = iFrom - 1; i >= iTo; --i) {

            Array newValues = new Array(size(i));
            Array newSpreadAdjustedRate = new Array(size(i));
            Array newConversionProbability = new Array(size(i));

            stepback(i, convertible.values(),
                    convertible.conversionProbability(),
                    convertible.spreadAdjustedRate(), newValues,
                    newConversionProbability, newSpreadAdjustedRate);

            convertible.setTime(t_.get(i));
            convertible.setValues(newValues);

            // Official assigns the arrays by reference; copy the contents
            // into the asset's arrays, as the Java accessors return them.
            Array spreadAdjustedRate = convertible.spreadAdjustedRate();
            for (int j = 0; j < newSpreadAdjustedRate.size(); j++)
                spreadAdjustedRate.set(j, newSpreadAdjustedRate.get(j));
            Array conversionProbability = convertible.conversionProbability();
            for (int j = 0; j < newConversionProbability.size(); j++)
                conversionProbability.set(j, newConversionProbability.get(j));

            // skip the very last adjustment
            if (i != iTo)
                convertible.adjustValues();
        }
    }
}
