package jquant.termstructures.credit;

import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Date;

/**
 * Survival-probability-curve traits.
 *
 * <p>Port of the official {@code SurvivalProbability} struct from
 * {@code ql/termstructures/credit/probabilitytraits.hpp}. The evaluation
 * methods mirror {@link InterpolatedSurvivalProbabilityCurve}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/probabilitytraits.hpp
 */
public class SurvivalProbabilityTraits implements DefaultProbabilityTraits {
    static final double avgHazardRate = 0.01;
    static final double maxHazardRate = 1.0;

    @Override
    public Date initialDate(DefaultProbabilityTermStructure c) {
        return c.referenceDate();
    }

    @Override
    public double initialValue(DefaultProbabilityTermStructure c) {
        return 1.0;
    }

    @Override
    public double guess(int i, PiecewiseDefaultCurve c,
                        boolean validData) {
        if (validData)
            return c.data().get(i);
        if (i == 1)
            return 1.0 / (1.0 + avgHazardRate * 0.25);
        Date d = c.dates().get(i);
        return c.survivalProbability(d, true);
    }

    @Override
    public double minValueAfter(int i, PiecewiseDefaultCurve c,
                                boolean validData) {
        if (validData) {
            return c.data().get(c.data().size() - 1) / 2.0;
        }
        double dt = c.times().get(i) - c.times().get(i - 1);
        return c.data().get(i - 1) * Math.exp(-maxHazardRate * dt);
    }

    @Override
    public double maxValueAfter(int i, PiecewiseDefaultCurve c,
                                boolean validData) {
        // survival probability cannot increase
        return c.data().get(i - 1);
    }

    @Override
    public void updateGuess(double[] data, double p, int i) {
        data[i] = p;
    }

    @Override
    public int maxIterations() {
        return 50;
    }

    @Override
    public double survivalProbabilityImpl(double t,
                                          DefaultProbabilityCurveData curve) {
        int last = curve.times_.length - 1;
        if (t <= curve.times_[last])
            return curve.interpolation_.value(t, true);

        // flat hazard rate extrapolation
        double tMax = curve.times_[last];
        double sMax = curve.data_[last];
        double hazardMax = -curve.interpolation_.derivative(tMax, false) / sMax;
        return sMax * Math.exp(-hazardMax * (t - tMax));
    }

    @Override
    public double defaultDensityImpl(double t,
                                     DefaultProbabilityCurveData curve) {
        int last = curve.times_.length - 1;
        if (t <= curve.times_[last])
            return -curve.interpolation_.derivative(t, true);

        // flat hazard rate extrapolation
        double tMax = curve.times_[last];
        double sMax = curve.data_[last];
        double hazardMax = -curve.interpolation_.derivative(tMax, false) / sMax;
        return sMax * hazardMax * Math.exp(-hazardMax * (t - tMax));
    }

    @Override
    public double hazardRateImpl(double t, DefaultProbabilityTermStructure c,
                                 DefaultProbabilityCurveData curve) {
        double s = c.survivalProbability(t, true);
        return s == 0.0 ? 0.0 : c.defaultDensity(t, true) / s;
    }
}
