package jquant.instruments;

import jquant.CashFlow;
import jquant.Currency;
import jquant.PricingEngine;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Generic constant-notional cross-currency swap.
 *
 * <p>The notional amounts are constant and exchanged at inception and
 * maturity. The first leg holds the pay currency cashflows and the second leg
 * holds the receive currency cashflows.
 *
 * <p>Port of QuantLib
 * {@code ql/instruments/constnotionalcrosscurrencyswap.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/constnotionalcrosscurrencyswap.hpp
 */
public class ConstNotionalCrossCurrencySwap extends CrossCurrencySwap {

    /** Inherited two-leg constructor. */
    public ConstNotionalCrossCurrencySwap(final List<CashFlow> firstLeg,
                                          final Currency firstLegCcy,
                                          final List<CashFlow> secondLeg,
                                          final Currency secondLegCcy) {
        super(firstLeg, firstLegCcy, secondLeg, secondLegCcy);
    }

    /** Inherited multi-leg constructor. */
    public ConstNotionalCrossCurrencySwap(final List<List<CashFlow>> legs,
                                          final List<Boolean> payer,
                                          final List<Currency> currencies) {
        super(legs, payer, currencies);
    }

    /** Inherited constructor used by derived classes that build their legs. */
    protected ConstNotionalCrossCurrencySwap(int legs) {
        super(legs);
    }

    /** Arguments for constant-notional cross-currency swap engines. */
    public static class arguments extends CrossCurrencySwap.arguments {
    }

    /** Results for constant-notional cross-currency swap engines. */
    public static class results extends CrossCurrencySwap.results {
        public results() {
            additionalResults = new HashMap<>();
        }
    }

    /**
     * Base class for constant-notional cross-currency swap engines. Official
     * {@code ConstNotionalCrossCurrencySwap::engine}.
     */
    public static abstract class engine implements PricingEngine {
        protected final ConstNotionalCrossCurrencySwap.arguments arguments_ =
                new ConstNotionalCrossCurrencySwap.arguments();
        protected final ConstNotionalCrossCurrencySwap.results results_ =
                new ConstNotionalCrossCurrencySwap.results();
        private final Set<Observer> observers_ = new HashSet<>();

        @Override
        public ConstNotionalCrossCurrencySwap.arguments getArguments() {
            return arguments_;
        }

        @Override
        public ConstNotionalCrossCurrencySwap.results getResults() {
            return results_;
        }

        @Override
        public void reset() {
            results_.reset();
        }

        /** Official {@code registerWith(handle)}: forward notifications. */
        protected void registerObservable(Observable observable) {
            observable.registerObserver(new Observer() {
                @Override
                public void registerWith(Observable observed) {
                }

                @Override
                public void unregisterWithAll() {
                }

                @Override
                public void unregisterWith(Observable observed) {
                }

                @Override
                public void update() {
                    notifyObservers();
                }
            });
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
            if (!ObservableSettings.getInstance().isUpdatesEnabled())
                ObservableSettings.getInstance().registerDeferred(observers_);
            else
                for (Observer observer : Set.copyOf(observers_))
                    observer.update();
        }
    }
}
