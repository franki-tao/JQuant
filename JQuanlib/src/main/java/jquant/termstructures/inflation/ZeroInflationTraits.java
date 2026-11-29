package jquant.termstructures.inflation;

import jquant.time.Date;

import java.util.Arrays;

/**
 * Bootstrap traits to use for {@link PiecewiseZeroInflationCurve}.
 *
 * <p>Port of {@code ZeroInflationTraits} from
 * {@code ql/termstructures/inflation/inflationtraits.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/inflationtraits.hpp
 */
public class ZeroInflationTraits implements InflationTraits {

    public static final double avgInflation = 0.02;
    public static final double maxInflation = 0.5;

    @Override
    public Date initialDate(InflationTermStructure t) {
        return t.baseDate();
    }

    @Override
    public double initialValue(InflationTermStructure t) {
        // this will be overwritten during bootstrap
        return avgInflation;
    }

    @Override
    public double guess(int i, double[] data, boolean validData) {
        if (validData) // previous iteration value
            return data[i];

        return avgInflation;
    }

    @Override
    public double minValueAfter(int i, double[] data, boolean validData) {
        if (validData) {
            double r = Arrays.stream(data).min().orElse(avgInflation);
            return r < 0.0 ? r * 2.0 : r / 2.0;
        }
        return -maxInflation;
    }

    @Override
    public double maxValueAfter(int i, double[] data, boolean validData) {
        if (validData) {
            double r = Arrays.stream(data).max().orElse(avgInflation);
            return r < 0.0 ? r / 2.0 : r * 2.0;
        }
        // no constraints.
        // We choose as max a value very unlikely to be exceeded.
        return maxInflation;
    }

    @Override
    public void updateGuess(double[] data, double level, int i) {
        data[i] = level;
        if (i == 1)
            data[0] = level; // the first point is updated as well
    }

    @Override
    public int maxIterations() {
        return 40;
    }

    @Override
    public double[] globalGuess(double[] data, int timesSize, boolean validData) {
        if (validData)
            return Arrays.copyOfRange(data, 1, data.length);

        double[] result = new double[timesSize - 1];
        Arrays.fill(result, avgInflation);
        return result;
    }
}
