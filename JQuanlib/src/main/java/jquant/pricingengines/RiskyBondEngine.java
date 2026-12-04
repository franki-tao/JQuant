package jquant.pricingengines;

import jquant.CashFlow;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.cashflows.CashFlows;
import jquant.cashflows.Coupon;
import jquant.instruments.Bond;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.HashSet;
import java.util.Set;

/**
 * Risky pricing engine for bonds.
 *
 * <p>The value of each cash flow is contingent to survival: coupons and
 * redemption are weighted by the survival probability, while recovery is paid
 * at the middle of each coupon period. Faithful port of
 * {@code ql/pricingengines/bond/riskybondengine.{hpp,cpp}}.
 *
 * <p>The engine stores the supplied handles as-is and observes their Links,
 * so relinking a shared {@link jquant.RelinkableHandle} notifies the bond.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/bond/riskybondengine.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/bond/riskybondengine.cpp
 */
public class RiskyBondEngine implements PricingEngine {
    private final Handle<DefaultProbabilityTermStructure> defaultTS_;
    private final double recoveryRate_;
    private final Handle<YieldTermStructure> yieldTS_;
    private final Bond.arguments arguments_ = new Bond.arguments();
    private final Bond.results results_ = new Bond.results();
    private final Set<Observer> observers_ = new HashSet<>();

    public RiskyBondEngine(Handle<DefaultProbabilityTermStructure> defaultTS,
                           double recoveryRate,
                           Handle<YieldTermStructure> yieldTS) {
        defaultTS_ = defaultTS;
        recoveryRate_ = recoveryRate;
        yieldTS_ = yieldTS;
        final Observer linkObserver = new Observer() {
            @Override
            public void registerWith(Observable observable) {
            }

            @Override
            public void unregisterWithAll() {
            }

            @Override
            public void unregisterWith(Observable observable) {
            }

            @Override
            public void update() {
                notifyObservers();
            }
        };
        defaultTS_.get().registerObserver(linkObserver);
        yieldTS_.get().registerObserver(linkObserver);
    }

    /** Official {@code defaultTS()}: the stored Handle (same Link). */
    public Handle<DefaultProbabilityTermStructure> defaultTS() {
        return defaultTS_;
    }

    public double recoveryRate() {
        return recoveryRate_;
    }

    /** Official {@code yieldTS()}: the stored Handle (same Link). */
    public Handle<YieldTermStructure> yieldTS() {
        return yieldTS_;
    }

    @Override
    public arguments getArguments() {
        return arguments_;
    }

    @Override
    public results getResults() {
        return results_;
    }

    @Override
    public void reset() {
        results_.value = Double.NaN;
        results_.errorEstimate = Double.NaN;
        results_.valuationDate = new Date();
        results_.settlementValue = Double.NaN;
        if (results_.additionalResults != null)
            results_.additionalResults.clear();
    }

    @Override
    public void calculate() {
        Date npvDate = yieldTS_.currentLink().referenceDate();
        Date settlementDate = arguments_.settlementDate;
        Date startDate = CashFlows.startDate(arguments_.cashflows);
        Date d1 = TimeUtils.max(npvDate, startDate);

        double npv = 0.0;
        double settlementValue = 0.0;
        for (CashFlow cf : arguments_.cashflows) {
            Date d2 = cf.date();
            if (TimeUtils.greater(d2, npvDate)) {
                double weightedCouponAmount = cf.amount()
                        * defaultTS_.currentLink().survivalProbability(d2);
                npv += weightedCouponAmount
                        * yieldTS_.currentLink().discount(d2);
                if (TimeUtils.greater(d2, settlementDate))
                    settlementValue += weightedCouponAmount
                            * yieldTS_.currentLink().discount(d2);

                if (cf instanceof Coupon coupon) {
                    Date defaultDate = new Date(d1.serialNumber()
                            + (d2.serialNumber() - d1.serialNumber()) / 2);
                    double weightedRecovery = coupon.nominal() * recoveryRate_
                            * (defaultTS_.currentLink().survivalProbability(d1)
                            - defaultTS_.currentLink().survivalProbability(d2));
                    npv += weightedRecovery
                            * yieldTS_.currentLink().discount(defaultDate);
                    if (TimeUtils.greater(d2, settlementDate))
                        settlementValue += weightedRecovery
                                * yieldTS_.currentLink().discount(defaultDate);

                    d1 = d2;
                }
            }
        }

        results_.value = npv;
        results_.settlementValue = settlementValue
                / yieldTS_.currentLink().discount(settlementDate);
        results_.valuationDate = npvDate;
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
            for (Observer observer : Set.copyOf(observers_))
                observer.update();
        }
    }
}
