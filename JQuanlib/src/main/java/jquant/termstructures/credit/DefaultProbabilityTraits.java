package jquant.termstructures.credit;

import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Date;

/**
 * Bootstrap traits for the piecewise default-probability curves.
 *
 * <p>Java counterpart of the trait structs in
 * {@code ql/termstructures/credit/probabilitytraits.hpp}. The C++ member
 * templates that take the curve are narrowed here to the term structure and
 * data they actually use. In addition to the bootstrap operations, the traits
 * expose the curve-evaluation formulas of the official interpolated curve
 * selected by {@code Traits::curve<Interpolator>::type}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/probabilitytraits.hpp
 */
public interface DefaultProbabilityTraits {

    /** start of curve data */
    Date initialDate(DefaultProbabilityTermStructure c);

    /** value at reference date */
    double initialValue(DefaultProbabilityTermStructure c);

    /** guess for the i-th pillar */
    double guess(int i, PiecewiseDefaultCurve c, boolean validData);

    /** lower bound for the i-th pillar */
    double minValueAfter(int i, PiecewiseDefaultCurve c,
                         boolean validData);

    /** upper bound for the i-th pillar */
    double maxValueAfter(int i, PiecewiseDefaultCurve c,
                         boolean validData);

    /** update with new guess */
    void updateGuess(double[] data, double value, int i);

    /** upper bound for convergence loop */
    int maxIterations();

    /** Official {@code Interpolated...Curve::survivalProbabilityImpl}. */
    double survivalProbabilityImpl(double t, DefaultProbabilityCurveData curve);

    /** Official {@code Interpolated...Curve::defaultDensityImpl}. */
    double defaultDensityImpl(double t, DefaultProbabilityCurveData curve);

    /** Official {@code Interpolated...Curve::hazardRateImpl}. */
    double hazardRateImpl(double t, DefaultProbabilityTermStructure c,
                          DefaultProbabilityCurveData curve);
}
