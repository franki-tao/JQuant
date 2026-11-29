package jquant.experimental.inflation;

import jquant.math.Function;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.math.solvers1d.Brent;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Piecewise year-on-year inflation volatility term structure.
 *
 * <p>We use a flat smile for bootstrapping at constant strike.  The
 * sequential iterative bootstrap reproduces the official
 * {@code IterativeBootstrap} semantics with the official
 * {@code YoYInflationVolatilityTraits}: the value at the base date is the
 * base level, the first guess is 0.005 and later guesses are 0.002, and
 * consecutive pillars are constrained to be within 0.02 of each other.
 *
 * <p>Port of {@code PiecewiseYoYOptionletVolatilityCurve} from
 * {@code ql/experimental/inflation/piecewiseyoyoptionletvolatility.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/piecewiseyoyoptionletvolatility.hpp
 */
public class PiecewiseYoYOptionletVolatilityCurve
        extends InterpolatedYoYOptionletVolatilityCurve {

    private final List<YoYOptionletHelper> instruments_ = new ArrayList<>();
    private final double accuracy_;
    private boolean calculated_ = false;
    private boolean validCurve_ = false;

    public PiecewiseYoYOptionletVolatilityCurve(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            Frequency frequency,
            boolean indexIsInterpolated,
            double minStrike,
            double maxStrike,
            double baseYoYVolatility,
            List<YoYOptionletHelper> instruments) {
        this(settlementDays, cal, bdc, dc, lag, frequency,
                indexIsInterpolated, minStrike, maxStrike,
                baseYoYVolatility, instruments, 1.0e-12, new Linear());
    }

    public PiecewiseYoYOptionletVolatilityCurve(
            int settlementDays,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            Period lag,
            Frequency frequency,
            boolean indexIsInterpolated,
            double minStrike,
            double maxStrike,
            double baseYoYVolatility,
            List<YoYOptionletHelper> instruments,
            double accuracy,
            Interpolator interpolator) {
        super(settlementDays, cal, bdc, dc, lag, frequency,
                indexIsInterpolated, minStrike, maxStrike,
                baseYoYVolatility, interpolator);
        QL_REQUIRE(instruments != null && !instruments.isEmpty(),
                "no bootstrap helpers given");
        instruments_.addAll(instruments);
        accuracy_ = accuracy;
    }

    /** Forces a re-bootstrap, as the official {@code recalculate()}. */
    public void recalculate() {
        calculated_ = false;
        calculate();
        notifyObservers();
    }

    private void calculate() {
        if (!calculated_) {
            calculated_ = true; // prevent infinite recursion in bootstrapping
            try {
                performCalculations();
            } catch (RuntimeException e) {
                calculated_ = false;
                throw e;
            }
        }
    }

    private void performCalculations() {
        List<YoYOptionletHelper> helpers = new ArrayList<>(instruments_);
        helpers.sort(Comparator.comparing(
                h -> h.pillarDate().serialNumber()));
        instruments_.clear();
        instruments_.addAll(helpers);

        int n = helpers.size();
        Date firstDate = super.baseDate();
        QL_REQUIRE(TimeUtils.greater(helpers.get(n - 1).pillarDate(), firstDate),
                "all instruments expired");

        int firstAliveHelper = 0;
        while (!TimeUtils.greater(helpers.get(firstAliveHelper).pillarDate(),
                firstDate))
            ++firstAliveHelper;
        int alive = n - firstAliveHelper;
        int nodes = alive + 1;
        QL_REQUIRE(nodes >= interpolator_.getRequiredPoints(),
                "not enough alive instruments: " + alive + " provided, "
                        + (interpolator_.getRequiredPoints() - 1) + " required");

        // calculate dates and times
        dates_.clear();
        times_.clear();
        dates_.add(firstDate);
        times_.add(timeFromReference(firstDate));

        Date maxDate = firstDate;
        for (int i = 1, j = firstAliveHelper; j < n; ++i, ++j) {
            YoYOptionletHelper helper = helpers.get(j);
            Date pillar = helper.pillarDate();
            dates_.add(pillar);
            times_.add(timeFromReference(pillar));
            // check for duplicated pillars
            QL_REQUIRE(!TimeUtils.equals(dates_.get(i - 1), pillar),
                    "more than one instrument with pillar " + pillar);

            Date latestRelevantDate = helper.latestRelevantDate();
            // check that the helper is really extending the curve
            QL_REQUIRE(TimeUtils.greater(latestRelevantDate, maxDate),
                    (j + 1) + " instrument (pillar: " + pillar
                            + ") has latestRelevantDate ("
                            + latestRelevantDate + ") before or equal to"
                            + " previous instrument's latestRelevantDate ("
                            + maxDate + ")");
            maxDate = TimeUtils.max(pillar, latestRelevantDate);
        }

        // set initial guess only if the current curve cannot be used as guess
        if (!validCurve_ || data_.size() != alive + 1) {
            data_.clear();
            for (int i = 0; i <= alive; i++)
                data_.add(baseLevel());
            validCurve_ = false;
        }

        // setup helpers
        for (int j = firstAliveHelper; j < n; ++j) {
            YoYOptionletHelper helper = helpers.get(j);
            QL_REQUIRE(helper.quote().currentLink().isValid(),
                    "instrument (maturity: " + helper.latestDate()
                            + ", pillar: " + helper.pillarDate()
                            + ") has an invalid quote");
            helper.setTermStructure(this);
        }

        // there might be a valid curve state to use as guess
        boolean validData = validCurve_;

        for (int i = 1, j = firstAliveHelper; j < n; ++i, ++j) {
            double min = Math.max(0.0, data_.get(i - 1) - 0.02); // vol cannot be negative
            double max = data_.get(i - 1) + 0.02;

            double guess = validData ? data_.get(i) : (i == 1 ? 0.005 : 0.002);

            // adjust guess if needed
            if (guess >= max)
                guess = max - (max - min) / 5.0;
            else if (guess <= min)
                guess = min + (max - min) / 5.0;

            // extend interpolation if needed
            if (!validData)
                rebuildInterpolation(i + 1);

            final int node = i;
            final boolean useValidData = validData;
            YoYOptionletHelper helper = helpers.get(j);
            Function error = (double x) -> {
                data_.set(node, x);
                if (useValidData)
                    rebuildInterpolation(data_.size());
                else
                    rebuildInterpolation(node + 1);
                return helper.quoteError();
            };

            Brent solver = new Brent();
            double root;
            try {
                root = solver.solve(error, accuracy_, guess, min, max);
            } catch (RuntimeException e) {
                QL_FAIL("failed at " + ordinal(i) + " alive instrument,"
                        + " pillar " + helper.pillarDate()
                        + ", maturity " + helper.latestDate()
                        + ", reference date " + dates_.get(0)
                        + ": " + e.getMessage());
                return;
            }

            // Brent leaves the final evaluation at the root; make sure data
            // and interpolation reflect it even if the solver converged
            // without a last call.
            data_.set(i, root);
            if (validData)
                rebuildInterpolation(data_.size());
            else
                rebuildInterpolation(i + 1);
        }
        validCurve_ = true;
    }

    private void rebuildInterpolation(int size) {
        double[] x = new double[size];
        double[] y = new double[size];
        for (int i = 0; i < size; i++) {
            x[i] = times_.get(i);
            y[i] = data_.get(i);
        }
        interpolation_ = interpolator_.interpolate(x, y);
    }

    @Override
    public Date baseDate() {
        calculate();
        return super.baseDate();
    }

    @Override
    public Date maxDate() {
        calculate();
        return super.maxDate();
    }

    @Override
    public List<Double> times() {
        calculate();
        return times_;
    }

    @Override
    public List<Date> dates() {
        calculate();
        return dates_;
    }

    @Override
    public List<Double> data() {
        calculate();
        return data_;
    }

    @Override
    public void update() {
        calculated_ = false;
        super.update();
    }

    private static String ordinal(int n) {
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
