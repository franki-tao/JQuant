package jquant.termstructures.inflation;

import jquant.math.Function;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.math.solvers1d.Brent;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Universal piecewise-inflation-term-structure bootstrapper.
 *
 * <p>Port of {@code IterativeBootstrap<Curve>} from
 * {@code ql/termstructures/iterativebootstrap.hpp}.  The default constructor
 * parameters are used (accuracy from the curve, traits-provided bounds,
 * one attempt, no fallback).  Brent is used for both the first and the
 * subsequent iterations; the official finite-difference solver is only a
 * performance choice and returns the same root.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/iterativebootstrap.hpp
 */
public class InflationIterativeBootstrap {
    private InflationCurve ts_;
    private int n_ = 0;
    private boolean initialized_ = false;
    private boolean validCurve_ = false;
    private boolean loopRequired_ = false;
    private int firstAliveHelper_ = 0;
    private int alive_ = 0;

    private static final int maxAttempts_ = 1;
    private static final double maxFactor_ = 2.0;
    private static final double minFactor_ = 2.0;

    public void setup(InflationCurve ts) {
        ts_ = ts;
        n_ = ts.instruments().size();
        QL_REQUIRE(n_ > 0, "no bootstrap helpers given");
    }

    public void calculate() {
        if (ts_ == null)
            return;
        // we might have to call initialize even if the curve is initialized
        // and not moving, just because helpers might be date relative and
        // change with evaluation date change.
        if (!initialized_ || ts_.moving())
            initialize();

        // setup helpers
        for (int j = firstAliveHelper_; j < n_; ++j) {
            InflationBootstrapHelper<?> helper = ts_.instruments().get(j);
            QL_REQUIRE(helper.quote().getValue().isValid(),
                    "instrument (maturity: " + helper.maturityDate()
                            + ", pillar: " + helper.pillarDate()
                            + ") has an invalid quote");
            helper.setTermStructureUnchecked(ts_.termStructure());
        }

        InflationCurveData curve = ts_.curveData();
        double accuracy = ts_.accuracy();
        int maxIterations = ts_.traits().maxIterations() - 1;

        // there might be a valid curve state to use as guess
        boolean validData = validCurve_;
        double[] previousData = null;

        for (int iteration = 0; ; ++iteration) {
            if (loopRequired_ && validData)
                previousData = curve.data_.clone();

            double[] minValues = new double[alive_ + 1];
            double[] maxValues = new double[alive_ + 1];
            boolean[] minSet = new boolean[alive_ + 1];
            int[] attempts = new int[alive_ + 1];
            for (int i = 0; i <= alive_; i++)
                attempts[i] = 1;

            for (int i = 1, j = firstAliveHelper_; j < n_; ++i, ++j) { // pillar loop
                double min;
                double max;

                // bracket root and calculate guess
                if (!minSet[i]) {
                    // First attempt; we take min and max from traits
                    min = ts_.traits().minValueAfter(i, curve.data_, validData);
                    max = ts_.traits().maxValueAfter(i, curve.data_, validData);
                    minSet[i] = true;
                } else {
                    // Extending a previous attempt.  A negative min
                    // is enlarged; a positive one is shrunk towards 0.
                    min = minValues[i] < 0.0
                            ? minValues[i] * minFactor_ : minValues[i] / minFactor_;
                    // The opposite holds for the max.
                    max = maxValues[i] > 0.0
                            ? maxValues[i] * maxFactor_ : maxValues[i] / maxFactor_;
                }
                minValues[i] = min;
                maxValues[i] = max;

                double guess = ts_.traits().guess(i, curve.data_, validData);

                // adjust guess if needed
                if (guess >= max)
                    guess = max - (max - min) / 5.0;
                else if (guess <= min)
                    guess = min + (max - min) / 5.0;

                // extend interpolation if needed
                if (!validData) {
                    try { // extend interpolation a point at a time
                          // including the pillar to be bootstrapped
                        ts_.rebuildInterpolation(ts_.interpolator(), i + 1);
                    } catch (RuntimeException e) {
                        if (!isGlobal(ts_.interpolator()))
                            throw e; // no chance to fix it in a later iteration

                        // otherwise use Linear while the target
                        // interpolation is not usable yet
                        ts_.rebuildInterpolation(new Linear(), i + 1);
                    }
                }

                final int node = i;
                final boolean useValidData = validData;
                InflationBootstrapHelper<?> helper = ts_.instruments().get(j);
                Function error = (double x) -> {
                    ts_.traits().updateGuess(curve.data_, x, node);
                    if (useValidData)
                        ts_.rebuildInterpolation(ts_.interpolator(), curve.data_.length);
                    else {
                        try {
                            ts_.rebuildInterpolation(ts_.interpolator(), node + 1);
                        } catch (RuntimeException e) {
                            if (!isGlobal(ts_.interpolator()))
                                throw e;
                            ts_.rebuildInterpolation(new Linear(), node + 1);
                        }
                    }
                    return helper.quoteError();
                };

                Brent solver = new Brent();
                double root = guess;
                try {
                    root = solver.solve(error, accuracy, guess, min, max);
                } catch (RuntimeException e) {
                    if (validCurve_) {
                        // the previous curve state might have been a bad guess,
                        // so we retry without using it.
                        validCurve_ = initialized_ = false;
                        calculate();
                        return;
                    }

                    // If we have more attempts left on this iteration, try again.
                    // Note that the max and min bounds will be widened on retry.
                    if (attempts[i] < maxAttempts_) {
                        attempts[i]++;
                        i--;
                        j--;
                        continue;
                    }

                    QL_FAIL(ordinal(iteration + 1) + " iteration: failed "
                            + "at " + ordinal(i) + " alive instrument, "
                            + "pillar " + helper.pillarDate()
                            + ", maturity " + helper.maturityDate()
                            + ", reference date " + curve.dates_.get(0)
                            + ": " + e.getMessage());
                }

                // Brent leaves the final evaluation at the root; make sure
                // data and interpolation reflect it even if the solver
                // converged without a last call.
                ts_.traits().updateGuess(curve.data_, root, i);
                if (validData)
                    ts_.rebuildInterpolation(ts_.interpolator(), curve.data_.length);
                else
                    ts_.rebuildInterpolation(ts_.interpolator(), i + 1);
            }

            if (!loopRequired_)
                break;

            // exit condition
            double change = 0;
            if (validData) {
                for (int i = 1; i <= alive_; ++i)
                    change = Math.max(change, Math.abs(curve.data_[i] - previousData[i]));
                if (change <= accuracy) // convergence reached
                    break;
            }

            if (iteration == maxIterations)
                QL_FAIL("convergence not reached after " + iteration
                        + " iterations; last improvement " + change
                        + ", required accuracy " + accuracy);

            validData = true;
        }
        validCurve_ = true;
    }

    private void initialize() {
        List<InflationBootstrapHelper<?>> instruments =
                new ArrayList<>(ts_.instruments());
        // ensure helpers are sorted
        instruments.sort(Comparator.comparing(
                h -> h.pillarDate().serialNumber()));
        // write the sorted order back so that the pillar loop matches
        @SuppressWarnings("unchecked")
        List<InflationBootstrapHelper<?>> live =
                (List<InflationBootstrapHelper<?>>) ts_.instruments();
        live.clear();
        live.addAll(instruments);

        // skip expired helpers
        Date firstDate = ts_.traits().initialDate(ts_.termStructure());
        QL_REQUIRE(TimeUtils.greater(instruments.get(n_ - 1).pillarDate(), firstDate),
                "all instruments expired");
        firstAliveHelper_ = 0;
        while (!TimeUtils.greater(instruments.get(firstAliveHelper_).pillarDate(),
                firstDate))
            ++firstAliveHelper_;
        alive_ = n_ - firstAliveHelper_;
        int nodes = alive_ + 1;
        int requiredPoints = ts_.interpolator().getRequiredPoints();
        QL_REQUIRE(nodes >= requiredPoints,
                "not enough alive instruments: " + alive_
                        + " provided, " + (requiredPoints - 1) + " required");

        // calculate dates and times
        InflationCurveData curve = ts_.curveData();
        curve.dates_ = new ArrayList<>(alive_ + 1);
        curve.times_ = new double[alive_ + 1];
        curve.dates_.add(firstDate);
        curve.times_[0] = ts_.timeFromReference(firstDate);

        Date maxDate = firstDate;
        // pillar counter: i, helper counter: j
        for (int i = 1, j = firstAliveHelper_; j < n_; ++i, ++j) {
            InflationBootstrapHelper<?> helper = instruments.get(j);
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
                            + ") has latestRelevantDate (" + latestRelevantDate
                            + ") before or equal to previous instrument's "
                            + "latestRelevantDate (" + maxDate + ")");
            maxDate = TimeUtils.max(pillar, latestRelevantDate);

            // when a pillar date is before the last relevant date the
            // convergence loop is required even if the interpolator is local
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
                curve.data_[i] = ts_.traits().initialValue(ts_.termStructure());
            validCurve_ = false;
        }
        initialized_ = true;
    }

    private static boolean isGlobal(Interpolator interpolator) {
        return interpolator.global();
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
