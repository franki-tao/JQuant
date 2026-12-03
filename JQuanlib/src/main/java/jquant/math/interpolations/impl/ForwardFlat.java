package jquant.math.interpolations.impl;

import jquant.math.Interpolation;
import jquant.math.interpolations.ForwardFlatInterpolation;

/**
 * Forward-flat interpolation factory and traits.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/math/interpolations/forwardflatinterpolation.hpp
 */
public class ForwardFlat extends Interpolator {
    public static final boolean global = false;
    public static final int requiredPoints = 2;

    @Override
    public Interpolation interpolate(double[] x, double[] y) {
        return new ForwardFlatInterpolation(x, y);
    }

    @Override
    public int getRequiredPoints() {
        return requiredPoints;
    }

    @Override
    public boolean global() {
        return false;
    }
}
