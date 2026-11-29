package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.math.interpolations.impl.Interpolator;
import jquant.patterns.Observable;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.calendars.NullCalendar;

import java.util.ArrayList;
import java.util.List;

/**
 * Piecewise default-probability term structure.
 *
 * <p>This term structure is bootstrapped on a number of credit instruments
 * passed as a list of {@link DefaultProbabilityHelper} instances. Their
 * maturities mark the boundaries of the interpolated segments.
 *
 * <p>Port of {@code PiecewiseDefaultCurve<Traits, Interpolator, Bootstrap>}
 * from {@code ql/termstructures/credit/piecewisedefaultcurve.hpp}. Java has
 * no template multiple inheritance, so the traits object selects both the
 * bootstrap traits and the evaluation formulas of the corresponding official
 * interpolated curve; the interpolator and bootstrap are constructor
 * arguments.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/piecewisedefaultcurve.hpp
 */
public class PiecewiseDefaultCurve
        extends DefaultProbabilityTermStructure {
    DefaultProbabilityTraits traits_;
    Interpolator interpolator_;
    final DefaultProbabilityCurveData curve_ =
            new DefaultProbabilityCurveData();
    final List<DefaultProbabilityHelper> instruments_ = new ArrayList<>();
    double accuracy_;
    DefaultProbabilityIterativeBootstrap bootstrap_;
    private boolean calculated_ = false;
    private boolean frozen_ = false;

    public PiecewiseDefaultCurve(DefaultProbabilityTraits traits,
                                 Interpolator interpolator,
                                 Date referenceDate,
                                 List<DefaultProbabilityHelper> instruments,
                                 DayCounter dayCounter) {
        this(traits, interpolator, referenceDate, instruments, dayCounter,
                new ArrayList<>(), new ArrayList<>(), null);
    }

    public PiecewiseDefaultCurve(DefaultProbabilityTraits traits,
                                 Interpolator interpolator,
                                 Date referenceDate,
                                 List<DefaultProbabilityHelper> instruments,
                                 DayCounter dayCounter,
                                 DefaultProbabilityIterativeBootstrap bootstrap) {
        this(traits, interpolator, referenceDate, instruments, dayCounter,
                new ArrayList<>(), new ArrayList<>(), bootstrap);
    }

    public PiecewiseDefaultCurve(DefaultProbabilityTraits traits,
                                 Interpolator interpolator,
                                 Date referenceDate,
                                 List<DefaultProbabilityHelper> instruments,
                                 DayCounter dayCounter,
                                 List<Handle<Quote>> jumps,
                                 List<Date> jumpDates,
                                 DefaultProbabilityIterativeBootstrap bootstrap) {
        super(referenceDate, new NullCalendar(), dayCounter, jumps, jumpDates);
        initialize(traits, interpolator, instruments, bootstrap);
    }

    public PiecewiseDefaultCurve(DefaultProbabilityTraits traits,
                                 Interpolator interpolator,
                                 int settlementDays,
                                 Calendar calendar,
                                 List<DefaultProbabilityHelper> instruments,
                                 DayCounter dayCounter) {
        this(traits, interpolator, settlementDays, calendar, instruments,
                dayCounter, new ArrayList<>(), new ArrayList<>(), null);
    }

    public PiecewiseDefaultCurve(DefaultProbabilityTraits traits,
                                 Interpolator interpolator,
                                 int settlementDays,
                                 Calendar calendar,
                                 List<DefaultProbabilityHelper> instruments,
                                 DayCounter dayCounter,
                                 List<Handle<Quote>> jumps,
                                 List<Date> jumpDates,
                                 DefaultProbabilityIterativeBootstrap bootstrap) {
        super(settlementDays, calendar, dayCounter, jumps, jumpDates);
        initialize(traits, interpolator, instruments, bootstrap);
    }

    private void initialize(DefaultProbabilityTraits traits,
                            Interpolator interpolator,
                            List<DefaultProbabilityHelper> instruments,
                            DefaultProbabilityIterativeBootstrap bootstrap) {
        if (instruments != null)
            instruments_.addAll(instruments);
        traits_ = traits;
        interpolator_ = interpolator;
        accuracy_ = 1.0e-12;
        bootstrap_ = bootstrap != null
                ? bootstrap : new DefaultProbabilityIterativeBootstrap();

        for (DefaultProbabilityHelper helper : instruments_) {
            for (Quote quote : helper.notifications())
                registerWith(quote);
            for (Observable observable : helper.notificationObservables())
                registerWith(observable);
        }

        bootstrap_.setup(this);
    }

    @Override
    public Date maxDate() {
        calculate();
        return curve_.maxDate_;
    }

    boolean moving() {
        return moving_;
    }

    public List<Double> times() {
        calculate();
        List<Double> result = new ArrayList<>(curve_.times_.length);
        for (double time : curve_.times_)
            result.add(time);
        return result;
    }

    public List<Date> dates() {
        calculate();
        return new ArrayList<>(curve_.dates_);
    }

    public List<Double> data() {
        calculate();
        List<Double> result = new ArrayList<>(curve_.data_.length);
        for (double value : curve_.data_)
            result.add(value);
        return result;
    }

    @Override
    protected double survivalProbabilityImpl(double t) {
        calculate();
        return traits_.survivalProbabilityImpl(t, curve_);
    }

    @Override
    protected double defaultDensityImpl(double t) {
        calculate();
        return traits_.defaultDensityImpl(t, curve_);
    }

    @Override
    protected double hazardRateImpl(double t) {
        calculate();
        return traits_.hazardRateImpl(t, this, curve_);
    }

    /**
     * Forces a re-bootstrap, as the official
     * {@code LazyObject::recalculate()}.
     */
    public void recalculate() {
        boolean wasFrozen = frozen_;
        calculated_ = frozen_ = false;
        try {
            calculate();
        } catch (RuntimeException e) {
            frozen_ = wasFrozen;
            notifyObservers();
            throw e;
        }
        frozen_ = wasFrozen;
        notifyObservers();
    }

    /** Lazy calculation, as the official {@code LazyObject::calculate()}. */
    void calculate() {
        if (!calculated_ && !frozen_) {
            calculated_ = true; // prevent infinite recursion in bootstrapping
            try {
                bootstrap_.calculate();
            } catch (RuntimeException e) {
                calculated_ = false;
                throw e;
            }
        }
    }

    /**
     * Official {@code PiecewiseDefaultCurve::update()}: forward the first
     * notification and invalidate the calculated values.
     */
    @Override
    public void update() {
        if (calculated_) {
            // set to false early to prevent infinite recursion
            calculated_ = false;
            if (!frozen_)
                notifyObservers();
        }
        if (moving_)
            updated_ = false;
    }
}
