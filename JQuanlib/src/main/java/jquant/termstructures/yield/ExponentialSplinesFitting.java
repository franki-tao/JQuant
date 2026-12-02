package jquant.termstructures.yield;

import jquant.math.Array;
import jquant.math.MathUtils;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.OptimizationMethod;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Exponential-splines fitting method.
 *
 * <p>Fits a discount function
 * <pre>
 * d(t) = sum_{i=1}^9 c_i exp(-kappa_i t)
 * </pre>
 * where the coefficients and kappa are determined. Kappa can be passed as a
 * fixed value, in which case it is excluded from the optimization.
 *
 * <p>Port of official {@code ExponentialSplinesFitting} in
 * {@code ql/termstructures/yield/nonlinearfittingmethods.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/nonlinearfittingmethods.hpp
 */
public class ExponentialSplinesFitting
        extends FittedBondDiscountCurve.FittingMethod {

    private final int numCoeffs_;
    /** Official {@code Null<Real>()} sentinel, mapped to NaN. */
    private final double fixedKappa_;

    public ExponentialSplinesFitting() {
        this(true, new Array(new double[0]), null, new Array(new double[0]),
                0.0, MathUtils.QL_MAX_REAL, 9, Double.NaN,
                new NoConstraint());
    }

    public ExponentialSplinesFitting(boolean constrainAtZero) {
        this(constrainAtZero, new Array(new double[0]), null,
                new Array(new double[0]), 0.0, MathUtils.QL_MAX_REAL, 9,
                Double.NaN, new NoConstraint());
    }

    public ExponentialSplinesFitting(boolean constrainAtZero,
                                     Array weights,
                                     OptimizationMethod optimizationMethod,
                                     Array l2,
                                     double minCutoffTime,
                                     double maxCutoffTime,
                                     int numCoeffs,
                                     double fixedKappa) {
        this(constrainAtZero, weights, optimizationMethod, l2,
                minCutoffTime, maxCutoffTime, numCoeffs, fixedKappa,
                new NoConstraint());
    }

    public ExponentialSplinesFitting(boolean constrainAtZero,
                                     Array weights,
                                     OptimizationMethod optimizationMethod,
                                     Array l2,
                                     double minCutoffTime,
                                     double maxCutoffTime,
                                     int numCoeffs,
                                     double fixedKappa,
                                     Constraint constraint) {
        super(constrainAtZero, weights, optimizationMethod, l2,
                minCutoffTime, maxCutoffTime, constraint);
        numCoeffs_ = numCoeffs;
        fixedKappa_ = fixedKappa;
        QL_REQUIRE(size() > 0,
                "At least 1 unconstrained coefficient required");
    }

    /** Official overload without an optimization method. */
    public ExponentialSplinesFitting(boolean constrainAtZero,
                                     Array weights,
                                     Array l2,
                                     double minCutoffTime,
                                     double maxCutoffTime,
                                     int numCoeffs,
                                     double fixedKappa,
                                     Constraint constraint) {
        this(constrainAtZero, weights, null, l2,
                minCutoffTime, maxCutoffTime, numCoeffs, fixedKappa,
                constraint);
    }

    /** Official overload taking the coefficient count and fixed kappa. */
    public ExponentialSplinesFitting(boolean constrainAtZero,
                                     int numCoeffs,
                                     double fixedKappa,
                                     Array weights,
                                     Constraint constraint) {
        this(constrainAtZero, weights, null, new Array(new double[0]),
                0.0, MathUtils.QL_MAX_REAL, numCoeffs, fixedKappa,
                constraint);
    }

    private ExponentialSplinesFitting(ExponentialSplinesFitting other) {
        super(other);
        numCoeffs_ = other.numCoeffs_;
        fixedKappa_ = other.fixedKappa_;
    }

    @Override
    public FittedBondDiscountCurve.FittingMethod clone() {
        return new ExponentialSplinesFitting(this);
    }

    @Override
    public int size() {
        int N = constrainAtZero_ ? numCoeffs_ : numCoeffs_ + 1;

        // One fewer optimization parameters if kappa is fixed
        return !Double.isNaN(fixedKappa_) ? N - 1 : N;
    }

    @Override
    protected double discountFunction(Array x, double t) {
        double d = 0.0;
        int N = size();
        // Use the internal fixedKappa_ member if non-zero, otherwise take
        // kappa from the passed x[] array
        double kappa = !Double.isNaN(fixedKappa_) ? fixedKappa_
                : x.get(N - 1);
        double coeff = 0.0;

        if (!constrainAtZero_) {
            for (int i = 0; i < N - 1; ++i) {
                d += x.get(i) * Math.exp(-kappa * (i + 1) * t);
            }
        } else {
            //  notation:
            //  d(t) = coeff* exp(-kappa*1*t) + x[0]* exp(-kappa*2*t) +
            //  x[1]* exp(-kappa*3*t) + ..+ x[7]* exp(-kappa*9*t)
            for (int i = 0; i < N - 1; i++) {
                d += x.get(i) * Math.exp(-kappa * (i + 2) * t);
                coeff += x.get(i);
            }
            coeff = 1.0 - coeff;
            d += coeff * Math.exp(-kappa * t);
        }

        return d;
    }
}
