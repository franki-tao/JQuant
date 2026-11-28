package jquant.instruments;

import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.time.Date;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/**
 * Claim associated to a default event.
 *
 * <p>Port of {@code ql/instruments/claim.hpp}: a claim is both an observable
 * (its amount can depend on a reference security) and an observer forwarding
 * the changes of that security.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/claim.hpp
 */
public abstract class Claim implements Observable, Observer {
    private final Set<Observable> registeredObservables = new HashSet<>();
    private final Set<Observer> observers = new HashSet<>();

    public abstract double amount(Date defaultDate, double notional, double recoveryRate);

    @Override
    public void update() {
        notifyObservers();
    }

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

    @Override
    public void unregisterWithAll() {
        for (Observable observable : registeredObservables)
            observable.unregisterObserver(this);
        registeredObservables.clear();
    }

    @Override
    public void registerObserver(Observer observer) {
        observers.add(observer);
    }

    @Override
    public void unregisterObserver(Observer observer) {
        observers.remove(observer);
    }

    @Override
    public void notifyObservers() {
        if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
            ObservableSettings.getInstance().registerDeferred(observers);
        } else {
            for (Observer observer : new ArrayList<>(observers)) {
                try {
                    observer.update();
                } catch (Exception e) {
                    System.err.println("Error notifying observer: " + e.getMessage());
                }
            }
        }
    }
}
