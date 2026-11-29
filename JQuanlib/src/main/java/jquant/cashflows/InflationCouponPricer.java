package jquant.cashflows;

import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.time.Date;

import java.util.HashSet;
import java.util.Set;

/**
 * Base inflation-coupon pricer.
 *
 * <p>Port of {@code InflationCouponPricer} from
 * {@code ql/cashflows/inflationcouponpricer.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/inflationcouponpricer.hpp
 */
public abstract class InflationCouponPricer implements Observer, Observable {

    private final Set<Observable> registeredObservables_ = new HashSet<>();
    private final Set<Observer> observers_ = new HashSet<>();

    protected Date paymentDate_;

    public abstract double swapletPrice();

    public abstract double swapletRate();

    public abstract double capletPrice(double effectiveCap);

    public abstract double capletRate(double effectiveCap);

    public abstract double floorletPrice(double effectiveFloor);

    public abstract double floorletRate(double effectiveFloor);

    public abstract void initialize(InflationCoupon coupon);

    @Override
    public void update() {
        notifyObservers();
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
    public void registerObserver(Observer o) {
        observers_.add(o);
    }

    @Override
    public void unregisterObserver(Observer o) {
        observers_.remove(o);
    }

    @Override
    public void notifyObservers() {
        if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
            ObservableSettings.getInstance().registerDeferred(observers_);
        } else {
            for (Observer observer : Set.copyOf(observers_)) {
                try {
                    observer.update();
                } catch (Exception e) {
                    System.err.println("Error notifying observer: " + e.getMessage());
                }
            }
        }
    }
}
