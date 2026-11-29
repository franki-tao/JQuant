package jquant.termstructures.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bootstrap helper whose dates are relative to the global evaluation date.
 *
 * <p>Port of {@code RelativeDateBootstrapHelper<TS>} from
 * {@code ql/termstructures/bootstraphelper.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/bootstraphelper.hpp
 */
public abstract class RelativeDateInflationBootstrapHelper<T extends InflationTermStructure>
        extends InflationBootstrapHelper<T> implements Observer {
    private final Set<Observable> registeredObservables = new HashSet<>();

    protected Date evaluationDate_;
    protected boolean updateDates_;

    protected RelativeDateInflationBootstrapHelper(Handle<Quote> quote) {
        this(quote, true);
    }

    protected RelativeDateInflationBootstrapHelper(Handle<Quote> quote, boolean updateDates) {
        super(quote);
        updateDates_ = updateDates;
        if (updateDates) {
            registerWith(Settings.instance.evaluationDate());
            evaluationDate_ = Settings.instance.evaluationDate().Date().copy();
        }
    }

    @Override
    public void update() {
        Date currentEvaluationDate = Settings.instance.evaluationDate().Date();
        if (updateDates_ && TimeUtils.neq(evaluationDate_, currentEvaluationDate)) {
            evaluationDate_ = currentEvaluationDate.copy();
            initializeDates();
        }
    }

    @Override
    public List<Observable> notificationObservables() {
        if (!updateDates_)
            return List.of();
        return List.of(Settings.instance.evaluationDate());
    }

    protected abstract void initializeDates();

    @Override
    public void registerWith(Observable observable) {
        if (observable != null) {
            observable.registerObserver(this);
            registeredObservables.add(observable);
        }
    }

    @Override
    public void unregisterWith(Observable observable) {
        if (observable != null) {
            observable.unregisterObserver(this);
            registeredObservables.remove(observable);
        }
    }

    public void unregisterWithAll() {
        for (Observable observable : registeredObservables)
            observable.unregisterObserver(this);
        registeredObservables.clear();
    }
}
