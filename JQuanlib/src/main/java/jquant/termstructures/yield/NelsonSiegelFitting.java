package jquant.termstructures.yield;

import jquant.math.Array;
import jquant.math.MathUtils;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.OptimizationMethod;

/**
 * Nelson-Siegel fitting method.
 *
 * <p>Fits {@code d(t) = exp(-r t)} where the zero rate is
 * <pre>
 * r = c0 + (c1 + c2) (1 - exp(-kappa t)) / (kappa t) - c2 exp(-kappa t)
 * </pre>
 *
 * <p>Port of official {@code NelsonSiegelFitting} in
 * {@code ql/termstructures/yield/nonlinearfittingmethods.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/nonlinearfittingmethods.hpp
 */
public class NelsonSiegelFitting
        extends FittedBondDiscountCurve.FittingMethod {

    public NelsonSiegelFitting() {
        this(new Array(new double[0]), null, new Array(new double[0]),
                0.0, MathUtils.QL_MAX_REAL, new NoConstraint());
    }

    public NelsonSiegelFitting(Array weights,
                               OptimizationMethod optimizationMethod,
                               Array l2) {
        this(weights, optimizationMethod, l2, 0.0,
                MathUtils.QL_MAX_REAL, new NoConstraint());
    }

    public NelsonSiegelFitting(Array weights,
                               OptimizationMethod optimizationMethod,
                               Array l2,
                               double minCutoffTime,
                               double maxCutoffTime) {
        this(weights, optimizationMethod, l2, minCutoffTime, maxCutoffTime,
                new NoConstraint());
    }

    public NelsonSiegelFitting(Array weights,
                               OptimizationMethod optimizationMethod,
                               Array l2,
                               double minCutoffTime,
                               double maxCutoffTime,
                               Constraint constraint) {
        super(true, weights, optimizationMethod, l2,
                minCutoffTime, maxCutoffTime, constraint);
    }

    public NelsonSiegelFitting(Array weights, Array l2) {
        this(weights, null, l2, 0.0, MathUtils.QL_MAX_REAL,
                new NoConstraint());
    }

    public NelsonSiegelFitting(Array weights,
                               Array l2,
                               double minCutoffTime,
                               double maxCutoffTime) {
        this(weights, null, l2, minCutoffTime, maxCutoffTime,
                new NoConstraint());
    }

    public NelsonSiegelFitting(Array weights,
                               Array l2,
                               double minCutoffTime,
                               double maxCutoffTime,
                               Constraint constraint) {
        this(weights, null, l2, minCutoffTime, maxCutoffTime, constraint);
    }

    private NelsonSiegelFitting(NelsonSiegelFitting other) {
        super(other);
    }

    @Override
    public FittedBondDiscountCurve.FittingMethod clone() {
        return new NelsonSiegelFitting(this);
    }

    @Override
    public int size() {
        return 4;
    }

    @Override
    protected double discountFunction(Array x, double t) {
        double kappa = x.get(size() - 1);
        double zeroRate = x.get(0)
                + (x.get(1) + x.get(2))
                * (1.0 - Math.exp(-kappa * t))
                / ((kappa + MathUtils.QL_EPSILON)
                * (t + MathUtils.QL_EPSILON))
                - x.get(2) * Math.exp(-kappa * t);
        return Math.exp(-zeroRate * t);
    }
}
