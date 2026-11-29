package jquant.termstructures.credit;

import jquant.math.Interpolation;
import jquant.math.MathUtils;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Date;

/**
 * Default-density-curve traits.
 *
 * <p>Port of the official {@code DefaultDensity} struct from
 * {@code ql/termstructures/credit/probabilitytraits.hpp}. The evaluation
 * methods mirror {@link InterpolatedDefaultDensityCurve}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/probabilitytraits.hpp
 */
public class DefaultDensityTraits implements DefaultProbabilityTraits {
    static final double avgHazardRate = 0.01;
    static final double maxHazardRate = 1.0;

    @Override
    public Date initialDate(DefaultProbabilityTermStructure c) {
        return c.referenceDate();
    }

    @Override
    public double initialValue(DefaultProbabilityTermStructure c) {
        return avgHazardRate;
    }

    @Override
    public double guess(int i, PiecewiseDefaultCurve c,
                        boolean validData) {
        if (validData)
            return c.data().get(i);
        if (i == 1)
            return avgHazardRate;
        Date d = c.dates().get(i);
        return c.defaultDensity(d, true);
    }

    @Override
    public double minValueAfter(int i, PiecewiseDefaultCurve c,
                                boolean validData) {
        if (validData) {
            double r = Double.POSITIVE_INFINITY;
            for (double value : c.data())
                r = Math.min(r, value);
            return r / 2.0;
        }
        return MathUtils.QL_EPSILON;
    }

    @Override
    public double maxValueAfter(int i, PiecewiseDefaultCurve c,
                                boolean validData) {
        if (validData) {
            double r = Double.NEGATIVE_INFINITY;
            for (double value : c.data())
                r = Math.max(r, value);
            return r * 2.0;
        }
        // no constraints.
        // We choose as max a value very unlikely to be exceeded.
        return maxHazardRate;
    }

    @Override
    public void updateGuess(double[] data, double density, int i) {
        data[i] = density;
        if (i == 1)
            data[0] = density; // first point is updated as well
    }

    @Override
    public int maxIterations() {
        return 30;
    }

    @Override
    public double survivalProbabilityImpl(double t,
                                          DefaultProbabilityCurveData curve) {
        if (t == 0.0)
            return 1.0;

        Interpolation interpolation = curve.interpolation_;
        int last = curve.times_.length - 1;
        double integral;
        if (t <= curve.times_[last]) {
            integral = interpolation.primitive(t, true);
        } else {
            // flat default density extrapolation
            integral = interpolation.primitive(curve.times_[last], true)
                    + curve.data_[last] * (t - curve.times_[last]);
        }
        double p = 1.0 - integral;
        // QL_ENSURE(P >= 0.0, "negative survival probability");
        return Math.max(p, 0.0);
    }

    @Override
    public double defaultDensityImpl(double t,
                                     DefaultProbabilityCurveData curve) {
        int last = curve.times_.length - 1;
        if (t <= curve.times_[last])
            return curve.interpolation_.value(t, true);
        // flat default density extrapolation
        return curve.data_[last];
    }

    @Override
    public double hazardRateImpl(double t, DefaultProbabilityTermStructure c,
                                 DefaultProbabilityCurveData curve) {
        double s = c.survivalProbability(t, true);
        return s == 0.0 ? 0.0 : c.defaultDensity(t, true) / s;
    }
}
