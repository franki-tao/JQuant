package jquant.termstructures.inflation;

import jquant.time.Date;

/**
 * Bootstrap traits for the piecewise inflation curves.
 *
 * <p>Port of the trait classes in
 * {@code ql/termstructures/inflation/inflationtraits.hpp}.  The C++ member
 * templates that take the curve are narrowed here to the data and time-size
 * they actually use.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/inflationtraits.hpp
 */
public interface InflationTraits {

    /** start of curve data */
    Date initialDate(InflationTermStructure t);

    /** value at reference date */
    double initialValue(InflationTermStructure t);

    /** guess for the i-th pillar */
    double guess(int i, double[] data, boolean validData);

    /** lower bound for the i-th pillar */
    double minValueAfter(int i, double[] data, boolean validData);

    /** upper bound for the i-th pillar */
    double maxValueAfter(int i, double[] data, boolean validData);

    /** update with new guess */
    void updateGuess(double[] data, double level, int i);

    /** upper bound for convergence loop */
    int maxIterations();

    /**
     * Guess for the whole curve: the values for pillars 1..n-1.
     *
     * @param data      current curve data
     * @param timesSize number of curve times
     * @param validData whether the current data is a valid previous curve
     */
    double[] globalGuess(double[] data, int timesSize, boolean validData);

    /** Whether the global guess needs the traits transform (always true here). */
    default boolean globalGuessNeedsTransform() {
        return true;
    }
}
