package jquant.termstructures.credit;

import jquant.math.Function;
import jquant.math.MathUtils;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.math.solvers1d.Brent;
import jquant.math.solvers1d.FiniteDifferenceNewtonSafe;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.Comparator;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Universal piecewise default-probability term-structure bootstrapper.
 *
 * <p>Port of {@code IterativeBootstrap<Curve>} from
 * {@code ql/termstructures/iterativebootstrap.hpp}, specialised for the
 * piecewise default-probability curves. It keeps the official retry and
 * widening logic, the fallback used by {@code dontThrow}, the two solvers
 * (Brent on the first pass, finite-difference Newton on later passes) and the
 * official diagnostics.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/iterativebootstrap.hpp
 */
public class DefaultProbabilityIterativeBootstrap {
    private final Double accuracy_;
    private final Double minValue_;
    private final Double maxValue_;
    private final int maxAttempts_;
    private final double maxFactor_;
    private final double minFactor_;
    private final boolean dontThrow_;
    private final int dontThrowSteps_;

    private PiecewiseDefaultCurve ts_;
    private int n_ = 0;
    private final Brent firstSolver_ = new Brent();
    private final FiniteDifferenceNewtonSafe solver_ =
            new FiniteDifferenceNewtonSafe();
    private boolean initialized_ = false;
    private boolean validCurve_ = false;
    private boolean loopRequired_ = false;
    private int firstAliveHelper_ = 0;
    private int alive_ = 0;

    public DefaultProbabilityIterativeBootstrap() {
        this(null, null, null, 1, 2.0, 2.0, false, 10,
                MathUtils.MAX_FUNCTION_EVALUATIONS);
    }

    public DefaultProbabilityIterativeBootstrap(Double accuracy,
                                                Double minValue,
                                                Double maxValue,
                                                int maxAttempts,
                                                double maxFactor,
                                                double minFactor) {
        this(accuracy, minValue, maxValue, maxAttempts, maxFactor, minFactor,
                false, 10, MathUtils.MAX_FUNCTION_EVALUATIONS);
    }

    public DefaultProbabilityIterativeBootstrap(Double accuracy,
                                                Double minValue,
                                                Double maxValue,
                                                int maxAttempts,
                                                double maxFactor,
                                                double minFactor,
                                                boolean dontThrow,
                                                int dontThrowSteps) {
        this(accuracy, minValue, maxValue, maxAttempts, maxFactor, minFactor,
                dontThrow, dontThrowSteps, MathUtils.MAX_FUNCTION_EVALUATIONS);
    }

    public DefaultProbabilityIterativeBootstrap(Double accuracy,
                                                Double minValue,
                                                Double maxValue,
                                                int maxAttempts,
                                                double maxFactor,
                                                double minFactor,
                                                boolean dontThrow,
                                                int dontThrowSteps,
                                                int maxEvaluations) {
        accuracy_ = accuracy;
        minValue_ = minValue;
        maxValue_ = maxValue;
        maxAttempts_ = maxAttempts;
        maxFactor_ = maxFactor;
        minFactor_ = minFactor;
        dontThrow_ = dontThrow;
        dontThrowSteps_ = dontThrowSteps;
        QL_REQUIRE(maxFactor_ >= 1.0,
                "Expected that maxFactor would be at least 1.0 but got "
                        + maxFactor_);
        QL_REQUIRE(minFactor_ >= 1.0,
                "Expected that minFactor would be at least 1.0 but got "
                        + minFactor_);
        firstSolver_.setMaxEvaluations(maxEvaluations);
        solver_.setMaxEvaluations(maxEvaluations);
    }

    public void setup(PiecewiseDefaultCurve ts) {
        ts_ = ts;
        n_ = ts.instruments_.size();
        QL_REQUIRE(n_ > 0, "no bootstrap helpers given");
        loopRequired_ = ts.interpolator_.global();

        // do not initialize yet: instruments could be invalid here
        // but valid later when bootstrapping is actually required
    }

    public void calculate() {
        if (ts_ == null)
            return;

        // The JQuant helpers are not observable; refresh their relative
        // dates/engines before (re)initialisation, as the official
        // notification mechanism would have done.
        for (int j = 0; j < n_; ++j)
            ts_.instruments_.get(j).update();

        // we might have to call initialize even if the curve is initialized
        // and not moving, just because helpers might be date relative and
        // change with evaluation date change.
        if (!initialized_ || ts_.moving())
            initialize();

        // setup helpers
        for (int j = firstAliveHelper_; j < n_; ++j) {
            DefaultProbabilityHelper helper = ts_.instruments_.get(j);
            // check for valid quote
            QL_REQUIRE(helper.quote().getValue().isValid(),
                    ordinal(j + 1) + " instrument (maturity: "
                            + helper.maturityDate() + ", pillar: "
                            + helper.pillarDate() + ") has an invalid quote");
            helper.setTermStructure(ts_);
        }

        DefaultProbabilityCurveData curve = ts_.curve_;
        double[] times = curve.times_;
        double[] data = curve.data_;
        double accuracy = accuracy_ != null ? accuracy_ : ts_.accuracy_;

        int maxIterations = ts_.traits_.maxIterations() - 1;

        // there might be a valid curve state to use as guess
        boolean validData = validCurve_;
        double[] previousData = null;

        for (int iteration = 0; ; ++iteration) {
            if (loopRequired_ && validData)
                previousData = data.clone();

            // Store min value and max value at each pillar so that we can
            // expand the search if necessary.
            double[] minValues = new double[alive_ + 1];
            double[] maxValues = new double[alive_ + 1];
            boolean[] minSet = new boolean[alive_ + 1];
            int[] attempts = new int[alive_ + 1];
            for (int i = 0; i <= alive_; i++)
                attempts[i] = 1;

            int i = 1;
            int j = firstAliveHelper_;
            while (j < n_) { // pillar loop

                double min;
                double max;

                // bracket root and calculate guess
                if (!minSet[i]) {
                    // First attempt; we take min and max either from the
                    // explicit constructor parameter or from the traits
                    min = minValue_ != null ? minValue_
                            : ts_.traits_.minValueAfter(i, ts_, validData);
                    max = maxValue_ != null ? maxValue_
                            : ts_.traits_.maxValueAfter(i, ts_, validData);
                    minSet[i] = true;
                } else {
                    // Extending a previous attempt.  A negative min is
                    // enlarged; a positive one is shrunk towards 0.
                    min = minValues[i] < 0.0
                            ? minValues[i] * minFactor_
                            : minValues[i] / minFactor_;
                    // The opposite holds for the max.
                    max = maxValues[i] > 0.0
                            ? maxValues[i] * maxFactor_
                            : maxValues[i] / maxFactor_;
                }
                minValues[i] = min;
                maxValues[i] = max;

                double guess = ts_.traits_.guess(i, ts_, validData);

                // adjust guess if needed
                if (guess >= max)
                    guess = max - (max - min) / 5.0;
                else if (guess <= min)
                    guess = min + (max - min) / 5.0;

                // extend interpolation if needed
                if (!validData) {
                    try { // extend interpolation a point at a time
                          // including the pillar to be bootstrapped
                        curve.rebuildInterpolation(ts_.interpolator_, i + 1);
                    } catch (RuntimeException e) {
                        if (!ts_.interpolator_.global())
                            throw e; // no chance to fix it in a later iteration

                        // otherwise use Linear while the target
                        // interpolation is not usable yet
                        curve.rebuildInterpolation(new Linear(), i + 1);
                    }
                }

                final int node = i;
                final boolean useValidData = validData;
                DefaultProbabilityHelper helper = ts_.instruments_.get(j);
                Function error = (double x) -> {
                    ts_.traits_.updateGuess(data, x, node);
                    updateInterpolation(curve, node, useValidData);
                    return helper.quoteError();
                };
                try {
                    if (validData)
                        solver_.solve(error, accuracy, guess, min, max);
                    else
                        firstSolver_.solve(error, accuracy, guess, min, max);
                } catch (RuntimeException e) {
                    if (validCurve_) {
                        // the previous curve state might have been a bad
                        // guess, so we retry without using it.
                        // This would be tricky to do here (we're inside
                        // multiple nested loops, we need to re-initialize),
                        // so we invalidate the curve, make a recursive call
                        // and then exit.
                        validCurve_ = initialized_ = false;
                        calculate();
                        return;
                    }

                    // If we have more attempts left on this iteration, try
                    // again.  Note that the max and min bounds will be
                    // widened on the retry.
                    if (attempts[i] < maxAttempts_) {
                        attempts[i]++;
                        continue;
                    }

                    if (dontThrow_) {
                        // Use the fallback value
                        data[i] = dontThrowFallback(error, min, max,
                                dontThrowSteps_);

                        // Remember to update the interpolation. If we don't
                        // and we are on the last "i", we will still have the
                        // last attempted value in the solver being used in
                        // the interpolation.
                        updateInterpolation(curve, node, useValidData);
                    } else {
                        QL_FAIL(ordinal(iteration + 1) + " iteration: failed "
                                + "at " + ordinal(i) + " alive instrument, "
                                + "pillar " + helper.pillarDate()
                                + ", maturity " + helper.maturityDate()
                                + ", reference date " + curve.dates_.get(0)
                                + ": " + e.getMessage());
                    }
                }

                ++i;
                ++j;
            }

            if (!loopRequired_)
                break;

            // exit condition
            double change = 0;
            if (validData) {
                for (int k = 1; k <= alive_; ++k)
                    change = Math.max(change,
                            Math.abs(data[k] - previousData[k]));
                if (change <= accuracy) // convergence reached
                    break;
            }

            // If we hit the max number of iterations and dontThrow is true,
            // just use what we have
            if (iteration == maxIterations) {
                if (dontThrow_) {
                    break;
                } else {
                    QL_FAIL("convergence not reached after " + iteration
                            + " iterations; last improvement " + change
                            + ", required accuracy " + accuracy);
                }
            }

            validData = true;
        }
        validCurve_ = true;
    }

    private void updateInterpolation(DefaultProbabilityCurveData curve,
                                     int node, boolean validData) {
        if (validData) {
            curve.rebuildInterpolation(ts_.interpolator_, curve.data_.length);
        } else {
            try {
                curve.rebuildInterpolation(ts_.interpolator_, node + 1);
            } catch (RuntimeException e) {
                if (!ts_.interpolator_.global())
                    throw e;
                curve.rebuildInterpolation(new Linear(), node + 1);
            }
        }
    }

    private void initialize() {
        // ensure helpers are sorted
        ts_.instruments_.sort(Comparator.comparing(
                h -> h.pillarDate().serialNumber()));

        // skip expired helpers
        Date firstDate = ts_.traits_.initialDate(ts_);
        QL_REQUIRE(TimeUtils.greater(ts_.instruments_.get(n_ - 1).pillarDate(),
                firstDate), "all instruments expired");
        firstAliveHelper_ = 0;
        while (!TimeUtils.greater(
                ts_.instruments_.get(firstAliveHelper_).pillarDate(),
                firstDate))
            ++firstAliveHelper_;
        alive_ = n_ - firstAliveHelper_;
        int nodes = alive_ + 1;
        int requiredPoints = ts_.interpolator_.getRequiredPoints();
        QL_REQUIRE(nodes >= requiredPoints,
                "not enough alive instruments: " + alive_
                        + " provided, " + (requiredPoints - 1) + " required");

        // calculate dates and times
        DefaultProbabilityCurveData curve = ts_.curve_;
        curve.dates_ = new java.util.ArrayList<>(alive_ + 1);
        curve.times_ = new double[alive_ + 1];
        curve.dates_.add(firstDate);
        curve.times_[0] = ts_.timeFromReference(firstDate);

        Date maxDate = firstDate;
        // pillar counter: i
        // helper counter: j
        for (int i = 1, j = firstAliveHelper_; j < n_; ++i, ++j) {
            DefaultProbabilityHelper helper = ts_.instruments_.get(j);
            Date pillar = helper.pillarDate();
            curve.dates_.add(pillar);
            curve.times_[i] = ts_.timeFromReference(pillar);
            // check for duplicated pillars
            QL_REQUIRE(!TimeUtils.equals(curve.dates_.get(i - 1), pillar),
                    "more than one instrument with pillar " + pillar);

            Date latestRelevantDate = helper.latestRelevantDate();
            // check that the helper is really extending the curve, i.e. that
            // pillar-sorted helpers are also sorted by latestRelevantDate
            QL_REQUIRE(TimeUtils.greater(latestRelevantDate, maxDate),
                    ordinal(j + 1) + " instrument (pillar: " + pillar
                            + ") has latestRelevantDate ("
                            + latestRelevantDate + ") before or equal to "
                            + "previous instrument's latestRelevantDate ("
                            + maxDate + ")");
            maxDate = TimeUtils.max(pillar, latestRelevantDate);

            // when a pillar date is before the last relevant date the
            // convergence loop is required even if the Interpolator is local
            if (TimeUtils.less(pillar, latestRelevantDate))
                loopRequired_ = true;
        }
        curve.maxDate_ = maxDate;

        // set initial guess only if the current curve cannot be used as guess
        if (!validCurve_ || curve.data_.length != alive_ + 1) {
            // data_[0] is the only relevant item, but reasonable numbers
            // might be needed for the whole data vector because, e.g., of
            // interpolation's early checks
            curve.data_ = new double[alive_ + 1];
            for (int i = 0; i <= alive_; i++)
                curve.data_[i] = ts_.traits_.initialValue(ts_);
            validCurve_ = false;
        }
        initialized_ = true;
    }

    static double dontThrowFallback(Function error,
                                    double xMin, double xMax, int steps) {
        QL_REQUIRE(xMin < xMax, "Expected xMin to be less than xMax");

        // Set the initial value of the result to xMin and store the absolute
        // bootstrap error at xMin
        double result = xMin;
        double absError = Math.abs(error.value(xMin));
        double minError = absError;

        // Step out to xMax
        double stepSize = (xMax - xMin) / steps;
        for (int i = 0; i < steps; i++) {
            // Get absolute bootstrap error at updated x value
            xMin += stepSize;
            absError = Math.abs(error.value(xMin));

            // If this absolute bootstrap error is less than the minimum,
            // update result and minError
            if (absError < minError) {
                result = xMin;
                minError = absError;
            }
        }

        return result;
    }

    static String ordinal(int n) {
        switch (n % 10) {
            case 1:
                if (n % 100 != 11)
                    return n + "st";
                break;
            case 2:
                if (n % 100 != 12)
                    return n + "nd";
                break;
            case 3:
                if (n % 100 != 13)
                    return n + "rd";
                break;
            default:
                break;
        }
        return n + "th";
    }
}
