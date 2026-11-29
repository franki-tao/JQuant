package jquant.termstructures.inflation;

import jquant.math.Array;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.LevenbergMarquardt;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.OptimizationMethod;
import jquant.math.optimization.Problem;
import jquant.math.optimization.SimpleCostFunction;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Global bootstrapper for inflation curves.
 *
 * <p>Port of the single-curve path of {@code GlobalBootstrap<Curve>} from
 * {@code ql/termstructures/globalbootstrap.hpp}.  In addition to the usual
 * pillars it supports additional dates, penalties and helpers; the inflation
 * curves in this batch only use the plain form.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/globalbootstrap.hpp
 */
public class InflationGlobalBootstrap {
    private InflationCurve ts_;
    /** {@code null} means "use the curve's accuracy". */
    private final Double accuracy_;
    private OptimizationMethod optimizer_;
    private EndCriteria endCriteria_;
    private List<InflationBootstrapHelper<?>> aliveInstruments_ = new ArrayList<>();
    private boolean initialized_ = false;
    private boolean validCurve_ = false;

    public InflationGlobalBootstrap() {
        this(null, null, null);
    }

    public InflationGlobalBootstrap(Double accuracy) {
        this(accuracy, null, null);
    }

    public InflationGlobalBootstrap(Double accuracy,
                                    OptimizationMethod optimizer,
                                    EndCriteria endCriteria) {
        this.accuracy_ = accuracy;
        this.optimizer_ = optimizer;
        this.endCriteria_ = endCriteria;
    }

    public void setup(InflationCurve ts) {
        ts_ = ts;
        for (InflationBootstrapHelper<?> helper : ts_.instruments()) {
            for (jquant.Quote quote : helper.notifications())
                ts_.termStructure().registerWith(quote);
            for (jquant.patterns.Observable observable : helper.notificationObservables())
                ts_.termStructure().registerWith(observable);
        }

        // setup optimizer and EndCriteria
        double accuracy = accuracy_ != null ? accuracy_ : ts_.accuracy();
        if (optimizer_ == null)
            optimizer_ = new LevenbergMarquardt(accuracy, accuracy, accuracy, false);
        if (endCriteria_ == null)
            endCriteria_ = new EndCriteria(1000, 10, accuracy, accuracy, accuracy);

        // do not initialize yet: instruments could be invalid here
        // but valid later when bootstrapping is actually required
    }

    private void initialize() {
        Date firstDate = ts_.traits().initialDate(ts_.termStructure());

        // set up alive instruments
        aliveInstruments_ = new ArrayList<>();
        for (InflationBootstrapHelper<?> helper : ts_.instruments())
            if (TimeUtils.greater(helper.pillarDate(), firstDate))
                aliveInstruments_.add(helper);

        // calculate dates and times
        List<Date> dates = new ArrayList<>();
        dates.add(firstDate);
        for (InflationBootstrapHelper<?> helper : aliveInstruments_)
            dates.add(helper.pillarDate());
        dates.sort(Comparator.comparingInt(Date::serialNumber));
        List<Date> unique = new ArrayList<>();
        for (Date date : dates)
            if (unique.isEmpty()
                    || !TimeUtils.equals(unique.get(unique.size() - 1), date))
                unique.add(date);
        dates = unique;

        // check if there are enough interpolation points
        int requiredPoints = ts_.interpolator().getRequiredPoints();
        QL_REQUIRE(dates.size() >= requiredPoints,
                "GlobalBootstrap: not enough curve points ("
                        + dates.size() + ") for interpolation requiring at least "
                        + requiredPoints);

        InflationCurveData curve = ts_.curveData();
        curve.dates_ = new ArrayList<>(dates);
        curve.times_ = new double[dates.size()];
        for (int i = 0; i < dates.size(); ++i)
            curve.times_[i] = ts_.timeFromReference(dates.get(i));

        // determine maxDate ensuring all instruments are covered
        curve.maxDate_ = dates.get(dates.size() - 1);
        for (InflationBootstrapHelper<?> helper : aliveInstruments_)
            if (TimeUtils.greater(helper.latestRelevantDate(), curve.maxDate_))
                curve.maxDate_ = helper.latestRelevantDate();

        // set initial guess only if the current curve cannot be used as guess
        if (!validCurve_ || curve.data_.length != dates.size()) {
            curve.data_ = new double[dates.size()];
            java.util.Arrays.fill(curve.data_,
                    ts_.traits().initialValue(ts_.termStructure()));
            validCurve_ = false;
        }
        initialized_ = true;
    }

    private Array setupCostFunction() {
        ts_.setCalculatedValue(true);

        // we might have to call initialize even if the curve is initialized
        // and not moving, just because helpers might be date relative and
        // change with evaluation date change.
        if (!initialized_ || ts_.moving())
            initialize();

        // setup helpers
        for (InflationBootstrapHelper<?> helper : aliveInstruments_) {
            QL_REQUIRE(helper.quote().getValue().isValid(),
                    "instrument (maturity: " + helper.maturityDate()
                            + ", pillar: " + helper.pillarDate()
                            + ") has an invalid quote");
            helper.setTermStructureUnchecked(ts_.termStructure());
        }

        // setup interpolation
        if (!validCurve_)
            ts_.rebuildInterpolation(ts_.interpolator(),
                    ts_.curveData().times_.length);

        // Initial guess: values for pillars 1..n-1.
        double[] values = ts_.traits().globalGuess(ts_.curveData().data_,
                ts_.curveData().times_.length, validCurve_);
        Array guess = new Array(values.length);
        for (int i = 0; i < values.length; ++i)
            guess.set(i, values[i]);
        return guess;
    }

    private void setCostFunctionArgument(Array x) {
        InflationCurveData curve = ts_.curveData();
        for (int i = 0; i < curve.times_.length - 1; ++i)
            ts_.traits().updateGuess(curve.data_, x.get(i), i + 1);
        ts_.rebuildInterpolation(ts_.interpolator(), curve.times_.length);
    }

    private Array evaluateCostFunction() {
        Array result = new Array(aliveInstruments_.size());
        for (int i = 0; i < aliveInstruments_.size(); ++i)
            result.set(i, aliveInstruments_.get(i).quoteError());
        return result;
    }

    public void calculate() {
        Array guess = setupCostFunction();

        NoConstraint noConstraint = new NoConstraint();

        SimpleCostFunction costFunction = new SimpleCostFunction(x -> {
            setCostFunctionArgument(x);
            return evaluateCostFunction();
        });

        Problem problem = new Problem(costFunction, noConstraint, guess);
        EndCriteria.Type endType = optimizer_.minimize(problem, endCriteria_);
        QL_REQUIRE(EndCriteria.succeeded(endType),
                "global bootstrap failed to minimize to required accuracy: " + endType);
        validCurve_ = true;
    }

    public void calculate(InflationCurve ts) {
        if (ts_ == null)
            setup(ts);
        calculate();
    }
}
