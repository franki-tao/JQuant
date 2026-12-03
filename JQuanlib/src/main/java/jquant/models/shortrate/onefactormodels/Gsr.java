package jquant.models.shortrate.onefactormodels;

import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.math.Array;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.NoConstraint;
import jquant.models.ConstantParameter;
import jquant.models.Parameter;
import jquant.models.PiecewiseConstantParameter;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.processes.GsrProcess;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static jquant.math.CommonUtil.QL_REQUIRE;

//! One factor gsr model, formulation is in forward measure
/*! <p>Ported from QuantLib {@code ql/models/shortrate/onefactormodels/gsr.hpp/.cpp}.
    The official class multiply-inherits {@code Gaussian1dModel} and
    {@code CalibratedModel}; Java has no multiple inheritance, so this class
    extends {@code Gaussian1dModel} and owns the {@link Parameter} machinery
    directly (the official base class is not itself a calibrated model).
*/
public class Gsr extends Gaussian1dModel {

    private Parameter reversion_, sigma_;

    private List<Handle<Quote>> volatilities_ = new ArrayList<>();
    private List<Handle<Quote>> reversions_ = new ArrayList<>();
    private final List<Date> volstepdates_; // this is shared between vols,
                                            // adjusters and reversions in
                                            // case of piecewise reversions
    private final List<Double> volsteptimes_ = new ArrayList<>();

    private Observer volatilityObserver_;
    private Observer reversionObserver_;

    // constant mean reversion
    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               final List<Double> volatilities,
               final double reversion,
               final double T) {
        super(termStructure);
        volstepdates_ = new ArrayList<>(volstepdates);

        QL_REQUIRE(!termStructure.empty(), "yield term structure handle is empty");

        volatilities_ = new ArrayList<>(volatilities.size());
        for (int i = 0; i < volatilities.size(); ++i)
            volatilities_.add(new Handle<>(new SimpleQuote(volatilities.get(i)), true));
        reversions_ = new ArrayList<>(1);
        reversions_.add(new Handle<>(new SimpleQuote(reversion), true));

        initialize(T);
    }

    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               final List<Double> volatilities,
               final double reversion) {
        this(termStructure, volstepdates, volatilities, reversion, 60.0);
    }

    // piecewise mean reversion (with same step dates as volatilities)
    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               final List<Double> volatilities,
               final List<Double> reversions,
               final double T) {
        super(termStructure);
        volstepdates_ = new ArrayList<>(volstepdates);

        QL_REQUIRE(!termStructure.empty(), "yield term structure handle is empty");

        volatilities_ = new ArrayList<>(volatilities.size());
        for (int i = 0; i < volatilities.size(); ++i)
            volatilities_.add(new Handle<>(new SimpleQuote(volatilities.get(i)), true));
        reversions_ = new ArrayList<>(reversions.size());
        for (int i = 0; i < reversions.size(); ++i)
            reversions_.add(new Handle<>(new SimpleQuote(reversions.get(i)), true));

        initialize(T);
    }

    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               final List<Double> volatilities,
               final List<Double> reversions) {
        this(termStructure, volstepdates, volatilities, reversions, 60.0);
    }

    // constant mean reversion with floating model data
    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               List<Handle<Quote>> volatilities,
               final Handle<Quote> reversion,
               final double T) {
        super(termStructure);
        volatilities_ = new ArrayList<>(volatilities);
        reversions_ = new ArrayList<>(1);
        reversions_.add(reversion);
        volstepdates_ = new ArrayList<>(volstepdates);

        QL_REQUIRE(!termStructure.empty(), "yield term structure handle is empty");
        initialize(T);
    }

    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               List<Handle<Quote>> volatilities,
               final Handle<Quote> reversion) {
        this(termStructure, volstepdates, volatilities, reversion, 60.0);
    }

    // piecewise mean reversion with floating model data
    // (the reversions parameter is a Collection rather than a List only to
    // give this official overload a distinct Java erasure from the
    // vector<Real> overload above)
    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               List<Handle<Quote>> volatilities,
               Collection<Handle<Quote>> reversions,
               final double T) {
        super(termStructure);
        volatilities_ = new ArrayList<>(volatilities);
        reversions_ = new ArrayList<>(reversions);
        volstepdates_ = new ArrayList<>(volstepdates);

        QL_REQUIRE(!termStructure.empty(), "yield term structure handle is empty");
        initialize(T);
    }

    public Gsr(final Handle<YieldTermStructure> termStructure,
               List<Date> volstepdates,
               List<Handle<Quote>> volatilities,
               Collection<Handle<Quote>> reversions) {
        this(termStructure, volstepdates, volatilities, reversions, 60.0);
    }

    public double numeraireTime() {
        return ((GsrProcess) stateProcess_).getForwardMeasureTime();
    }

    public void numeraireTime(final double T) {
        ((GsrProcess) stateProcess_).setForwardMeasureTime(T);
    }

    public Array reversion() {
        return reversion_.params();
    }

    public Array volatility() {
        return sigma_.params();
    }

    // calibration constraints

    // fixed reversions, only volatilities are free
    public List<Boolean> FixedReversions() {
        List<Boolean> res = new ArrayList<>(java.util.Collections.nCopies(
                reversions_.size(), true));
        res.addAll(java.util.Collections.nCopies(volatilities_.size(), false));
        return res;
    }

    // fixed volatilities, only reversions are free
    public List<Boolean> FixedVolatilities() {
        List<Boolean> res = new ArrayList<>(java.util.Collections.nCopies(
                reversions_.size(), false));
        res.addAll(java.util.Collections.nCopies(volatilities_.size(), true));
        return res;
    }

    public List<Boolean> MoveVolatility(final int i) {
        QL_REQUIRE(i < volatilities_.size(),
                "volatility with index " + i + " does not exist (0..."
                        + (volatilities_.size() - 1) + ")");
        List<Boolean> res = new ArrayList<>(java.util.Collections.nCopies(
                reversions_.size() + volatilities_.size(), true));
        res.set(reversions_.size() + i, false);
        return res;
    }

    public List<Boolean> MoveReversion(final int i) {
        QL_REQUIRE(i < reversions_.size(),
                "reversion with index " + i + " does not exist (0..."
                        + (reversions_.size() - 1) + ")");
        List<Boolean> res = new ArrayList<>(java.util.Collections.nCopies(
                reversions_.size() + volatilities_.size(), true));
        res.set(i, false);
        return res;
    }

    @Override
    protected double numeraireImpl(final double t, final double y,
                                   final Handle<YieldTermStructure> yts) {
        calculate();

        GsrProcess p = (GsrProcess) stateProcess_;

        if (t == 0)
            return empty(yts)
                    ? termStructure().currentLink().discount(p.getForwardMeasureTime(), true)
                    : yts.currentLink().discount(p.getForwardMeasureTime());
        return zerobond(p.getForwardMeasureTime(), t, y, yts);
    }

    @Override
    protected double zerobondImpl(final double T, final double t, final double y,
                                  final Handle<YieldTermStructure> yts) {
        calculate();

        if (t == 0.0)
            return empty(yts) ? termStructure().currentLink().discount(T, true)
                    : yts.currentLink().discount(T, true);

        GsrProcess p = (GsrProcess) stateProcess_;

        double x = y * stateProcess_.stdDeviation(0.0, 0.0, t)
                + stateProcess_.expectation(0.0, 0.0, t);
        double gtT = p.G(t, T, x);

        double d = empty(yts)
                ? termStructure().currentLink().discount(T, true)
                / termStructure().currentLink().discount(t, true)
                : yts.currentLink().discount(T, true) / yts.currentLink().discount(t, true);

        return d * Math.exp(-x * gtT - 0.5 * p.y(t) * gtT * gtT);
    }

    @Override
    protected void generateArguments() {
        ((GsrProcess) stateProcess_).flushCache();
        ((GsrProcess) stateProcess_).setVols(sigma_.params());
        ((GsrProcess) stateProcess_).setReversions(reversion_.params());
        notifyObservers();
    }

    @Override
    public void update() {
        if (stateProcess_ != null) {
            ((GsrProcess) stateProcess_).flushCache();
            stateProcess_.notifyObservers();
        }
        super.update();
    }

    @Override
    protected void performCalculations() {
        super.performCalculations();
        updateTimes();
    }

    private void updateTimes() {
        volsteptimes_.clear();
        int j = 0;
        for (Date date : volstepdates_) {
            volsteptimes_.add(termStructure().currentLink().timeFromReference(date));
            if (j == 0)
                QL_REQUIRE(volsteptimes_.get(0) > 0.0, "volsteptimes must be positive ("
                        + volsteptimes_.get(0) + ")");
            else
                QL_REQUIRE(volsteptimes_.get(j) > volsteptimes_.get(j - 1),
                        "volsteptimes must be strictly increasing ("
                                + volsteptimes_.get(j - 1) + "@" + (j - 1) + ", "
                                + volsteptimes_.get(j) + "@" + j + ")");
            j++;
        }
        if (stateProcess_ != null) {
            ((GsrProcess) stateProcess_).flushCache();
            ((GsrProcess) stateProcess_).setTimes(new Array(toArray(volsteptimes_)));
        }
    }

    private void updateVolatility() {
        for (int i = 0; i < sigma_.size(); i++) {
            sigma_.setParam(i, volatilities_.get(i).currentLink().value());
        }
        ((GsrProcess) stateProcess_).setVols(sigma_.params());
        update();
    }

    private void updateReversion() {
        for (int i = 0; i < reversion_.size(); i++) {
            reversion_.setParam(i, reversions_.get(i).currentLink().value());
        }
        ((GsrProcess) stateProcess_).setReversions(reversion_.params());
        update();
    }

    private void initialize(final double T) {
        updateTimes();

        QL_REQUIRE(volatilities_.size() == volsteptimes_.size() + 1,
                "there must be n+1 volatilities ("
                        + volatilities_.size() + ") for n volatility step times ("
                        + volsteptimes_.size() + ")");

        QL_REQUIRE(reversions_.size() == 1
                        || reversions_.size() == volsteptimes_.size() + 1,
                "there must be 1 or n+1 reversions ("
                        + reversions_.size() + ") for n volatility step times ("
                        + volsteptimes_.size() + ")");
        Constraint noConstraint = new NoConstraint();
        if (reversions_.size() == 1) {
            reversion_ = new ConstantParameter(reversions_.get(0).currentLink().value(),
                    noConstraint);
        } else {
            reversion_ = new PiecewiseConstantParameter(volsteptimes_, noConstraint);
            for (int i = 0; i < reversion_.size(); i++) {
                reversion_.setParam(i, reversions_.get(i).currentLink().value());
            }
        }

        sigma_ = new PiecewiseConstantParameter(volsteptimes_, noConstraint);
        for (int i = 0; i < sigma_.size(); i++) {
            sigma_.setParam(i, volatilities_.get(i).currentLink().value());
        }

        stateProcess_ = new GsrProcess(
                new Array(toArray(volsteptimes_)), sigma_.params(),
                reversion_.params(), T);

        registerWith(termStructure().get());

        // registering with stateProcess_ is not necessary (the Gsr model
        // itself manages it) and in fact would lead to an infinite
        // notification loop

        volatilityObserver_ = new QuoteObserver(this, true);
        reversionObserver_ = new QuoteObserver(this, false);

        for (Handle<Quote> reversion : reversions_)
            reversionObserver_.registerWith(reversion.get());

        for (Handle<Quote> volatility : volatilities_)
            volatilityObserver_.registerWith(volatility.get());
    }

    private static double[] toArray(final List<Double> values) {
        double[] result = new double[values.size()];
        for (int i = 0; i < values.size(); ++i)
            result[i] = values.get(i);
        return result;
    }

    private static boolean empty(final Handle<YieldTermStructure> h) {
        return h == null || h.empty();
    }

    private static final class QuoteObserver implements Observer {
        private final Gsr model_;
        private final boolean volatility_;
        private final Set<Observable> registered_ = new HashSet<>();

        QuoteObserver(final Gsr model, final boolean volatility) {
            model_ = model;
            volatility_ = volatility;
        }

        @Override
        public void registerWith(final Observable observable) {
            if (observable != null) {
                observable.registerObserver(this);
                registered_.add(observable);
            }
        }

        @Override
        public void unregisterWithAll() {
            for (Observable observable : registered_)
                observable.unregisterObserver(this);
            registered_.clear();
        }

        @Override
        public void unregisterWith(final Observable observable) {
            if (observable != null) {
                observable.unregisterObserver(this);
                registered_.remove(observable);
            }
        }

        @Override
        public void update() {
            if (volatility_)
                model_.updateVolatility();
            else
                model_.updateReversion();
        }
    }
}
