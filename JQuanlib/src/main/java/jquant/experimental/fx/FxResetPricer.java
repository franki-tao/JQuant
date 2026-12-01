package jquant.experimental.fx;

import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;

import java.util.HashSet;
import java.util.Set;

/**
 * Interface for obtaining the rate of an FX-reset observation.
 *
 * <p>Official {@code FxResetPricer} is both an {@link Observer} and an
 * {@link Observable}; the Java port keeps the same observer bookkeeping so
 * that curve or quote relinks propagate to coupons that use the pricer.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/fxresetcashflows.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.hpp
 */
public abstract class FxResetPricer implements Observer, Observable {
    private final Set<Observer> observers_ = new HashSet<>();
    private final Set<Observable> registeredObservables_ = new HashSet<>();

    public abstract double fxRate(final FxReset reset);

    @Override
    public void registerObserver(Observer o) {
        observers_.add(o);
    }

    @Override
    public void unregisterObserver(Observer o) {
        observers_.remove(o);
    }

    @Override
    public void notifyObservers() {
        if (!ObservableSettings.getInstance().isUpdatesEnabled())
            ObservableSettings.getInstance().registerDeferred(observers_);
        else
            for (Observer observer : Set.copyOf(observers_))
                observer.update();
    }

    @Override
    public void registerWith(Observable observable) {
        if (observable != null) {
            observable.registerObserver(this);
            registeredObservables_.add(observable);
        }
    }

    @Override
    public void unregisterWith(Observable observable) {
        if (observable != null) {
            observable.unregisterObserver(this);
            registeredObservables_.remove(observable);
        }
    }

    @Override
    public void unregisterWithAll() {
        for (Observable observable : registeredObservables_)
            observable.unregisterObserver(this);
        registeredObservables_.clear();
    }

    @Override
    public void update() {
        notifyObservers();
    }
}
