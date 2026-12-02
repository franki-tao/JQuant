package jquant.cashflows;

import jquant.indexes.EquityIndex;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.time.Date;

import java.util.HashSet;
import java.util.Set;

/**
 * Base class for equity cash-flow pricers.
 *
 * <p>Port of official {@code EquityCashFlowPricer} in
 * {@code ql/cashflows/equitycashflow.hpp}. The official class inherits
 * virtually from {@code Observer} and {@code Observable}; in Java both
 * interfaces are implemented directly.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/equitycashflow.hpp
 */
public abstract class EquityCashFlowPricer implements Observable, Observer {
    private final Set<Observable> registeredObservables = new HashSet<>();
    private final Set<Observer> observers = new HashSet<>();

    protected EquityIndex index_;
    protected Date baseDate_ = new Date(), fixingDate_ = new Date();
    protected boolean growthOnlyPayoff_;

    //! \name Interface
    //@{
    public abstract double price();

    public abstract void initialize(final EquityCashFlow cashFlow);
    //@}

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
    public void unregisterWith(Observable o) {
        if (o != null) {
            o.unregisterObserver(this);
            registeredObservables.remove(o);
        }
    }

    @Override
    public void unregisterWithAll() {
        for (Observable o : registeredObservables) {
            o.unregisterObserver(this);
        }
        registeredObservables.clear();
    }

    @Override
    public void registerObserver(Observer o) {
        observers.add(o);
    }

    @Override
    public void unregisterObserver(Observer o) {
        observers.remove(o);
    }

    @Override
    public void notifyObservers() {
        if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
            ObservableSettings.getInstance().registerDeferred(observers);
        } else {
            for (Observer observer : Set.copyOf(observers)) {
                try {
                    observer.update();
                } catch (Exception e) {
                    System.err.println("Error notifying observer: "
                            + e.getMessage());
                }
            }
        }
    }
}
