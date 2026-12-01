package jquant.instruments;

import jquant.Currency;
import jquant.Instrument;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * FX Forward instrument: an agreement to exchange a specified amount of one
 * currency for another at a future date at a predetermined exchange rate.
 *
 * <p>Port of QuantLib {@code ql/instruments/fxforward.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/fxforward.hpp
 */
public class FxForward extends Instrument {

    private final double sourceNominal_;
    private final Currency sourceCurrency_;
    private final double targetNominal_;
    private final Currency targetCurrency_;
    private final Date maturityDate_;
    private final boolean paySourceCurrency_;
    private final int settlementDays_;
    private final Calendar paymentCalendar_;

    private double fairForwardRate_ = Double.NaN;
    private double npvSourceCurrency_ = Double.NaN;
    private double npvTargetCurrency_ = Double.NaN;

    /** Official constructor using nominal amounts. */
    public FxForward(double sourceNominal,
                     Currency sourceCurrency,
                     double targetNominal,
                     Currency targetCurrency,
                     Date maturityDate,
                     boolean paySourceCurrency,
                     int settlementDays,
                     Calendar paymentCalendar) {
        sourceNominal_ = sourceNominal;
        sourceCurrency_ = sourceCurrency;
        targetNominal_ = targetNominal;
        targetCurrency_ = targetCurrency;
        maturityDate_ = maturityDate.copy();
        paySourceCurrency_ = paySourceCurrency;
        settlementDays_ = settlementDays;
        paymentCalendar_ = (paymentCalendar == null || paymentCalendar.empty())
                ? new NullCalendar() : paymentCalendar;
        QL_REQUIRE(!sourceCurrency.empty(), "source currency must not be empty");
        QL_REQUIRE(!targetCurrency.empty(), "target currency must not be empty");
        QL_REQUIRE(!sourceCurrency.equals(targetCurrency),
                "source and target currencies must be different");
        QL_REQUIRE(sourceNominal > 0.0, "source nominal must be positive");
        QL_REQUIRE(targetNominal > 0.0, "target nominal must be positive");
    }

    /** Official constructor with the default settlement arguments. */
    public FxForward(double sourceNominal,
                     Currency sourceCurrency,
                     double targetNominal,
                     Currency targetCurrency,
                     Date maturityDate,
                     boolean paySourceCurrency,
                     int settlementDays) {
        this(sourceNominal, sourceCurrency, targetNominal, targetCurrency,
                maturityDate, paySourceCurrency, settlementDays, null);
    }

    /** Official constructor with the default settlement arguments. */
    public FxForward(double sourceNominal,
                     Currency sourceCurrency,
                     double targetNominal,
                     Currency targetCurrency,
                     Date maturityDate,
                     boolean paySourceCurrency) {
        this(sourceNominal, sourceCurrency, targetNominal, targetCurrency,
                maturityDate, paySourceCurrency, 2, null);
    }

    /** Official constructor using an exchange rate. */
    public FxForward(double sourceNominal,
                     Currency sourceCurrency,
                     Currency targetCurrency,
                     double forwardRate,
                     Date maturityDate,
                     boolean paySourceCurrency,
                     int settlementDays,
                     Calendar paymentCalendar) {
        sourceNominal_ = sourceNominal;
        sourceCurrency_ = sourceCurrency;
        targetNominal_ = sourceNominal * forwardRate;
        targetCurrency_ = targetCurrency;
        maturityDate_ = maturityDate.copy();
        paySourceCurrency_ = paySourceCurrency;
        settlementDays_ = settlementDays;
        paymentCalendar_ = (paymentCalendar == null || paymentCalendar.empty())
                ? new NullCalendar() : paymentCalendar;
        QL_REQUIRE(!sourceCurrency.empty(), "source currency must not be empty");
        QL_REQUIRE(!targetCurrency.empty(), "target currency must not be empty");
        QL_REQUIRE(!sourceCurrency.equals(targetCurrency),
                "source and target currencies must be different");
        QL_REQUIRE(sourceNominal > 0.0, "source nominal must be positive");
        QL_REQUIRE(forwardRate > 0.0, "forward rate must be positive");
    }

    /** Official constructor with the default settlement arguments. */
    public FxForward(double sourceNominal,
                     Currency sourceCurrency,
                     Currency targetCurrency,
                     double forwardRate,
                     Date maturityDate,
                     boolean paySourceCurrency,
                     int settlementDays) {
        this(sourceNominal, sourceCurrency, targetCurrency, forwardRate,
                maturityDate, paySourceCurrency, settlementDays, null);
    }

    /** Official constructor with the default settlement arguments. */
    public FxForward(double sourceNominal,
                     Currency sourceCurrency,
                     Currency targetCurrency,
                     double forwardRate,
                     Date maturityDate,
                     boolean paySourceCurrency) {
        this(sourceNominal, sourceCurrency, targetCurrency, forwardRate,
                maturityDate, paySourceCurrency, 2, null);
    }

    public double sourceNominal() {
        return sourceNominal_;
    }

    public Currency sourceCurrency() {
        return sourceCurrency_;
    }

    public double targetNominal() {
        return targetNominal_;
    }

    public Currency targetCurrency() {
        return targetCurrency_;
    }

    public Date maturityDate() {
        return maturityDate_;
    }

    public boolean paySourceCurrency() {
        return paySourceCurrency_;
    }

    /** Contracted forward rate (target currency per unit of source currency). */
    public double forwardRate() {
        return targetNominal_ / sourceNominal_;
    }

    public int settlementDays() {
        return settlementDays_;
    }

    public Calendar settlementCalendar() {
        return paymentCalendar_;
    }

    /** Settlement date (computed from evaluation date + settlementDays). */
    public Date settlementDate() {
        return paymentCalendar_.advance(
                Settings.instance.evaluationDate().Date(),
                settlementDays_, TimeUnit.DAYS);
    }

    @Override
    public boolean isExpired() {
        return TimeUtils.less(maturityDate_,
                Settings.instance.evaluationDate().Date());
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        QL_REQUIRE(args instanceof FxForward.arguments, "wrong argument type");
        arguments arguments = (arguments) args;
        arguments.sourceNominal = sourceNominal_;
        arguments.sourceCurrency = sourceCurrency_;
        arguments.targetNominal = targetNominal_;
        arguments.targetCurrency = targetCurrency_;
        arguments.maturityDate = maturityDate_.copy();
        arguments.paySourceCurrency = paySourceCurrency_;
        arguments.settlementDate = settlementDate();
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);
        QL_REQUIRE(r instanceof FxForward.results, "wrong result type");
        results results = (results) r;
        fairForwardRate_ = results.fairForwardRate;
        npvSourceCurrency_ = results.npvSourceCurrency;
        npvTargetCurrency_ = results.npvTargetCurrency;
    }

    public double fairForwardRate() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairForwardRate_),
                "fair forward rate not available");
        return fairForwardRate_;
    }

    public double npvSourceCurrency() {
        calculate();
        QL_REQUIRE(!Double.isNaN(npvSourceCurrency_),
                "NPV in source currency not available");
        return npvSourceCurrency_;
    }

    public double npvTargetCurrency() {
        calculate();
        QL_REQUIRE(!Double.isNaN(npvTargetCurrency_),
                "NPV in target currency not available");
        return npvTargetCurrency_;
    }

    /** Arguments for the FX Forward pricing engine. */
    public static class arguments implements PricingEngine.arguments {
        public double sourceNominal = Double.NaN;
        public Currency sourceCurrency = new Currency();
        public double targetNominal = Double.NaN;
        public Currency targetCurrency = new Currency();
        public Date maturityDate = new Date();
        public boolean paySourceCurrency = true;
        public Date settlementDate = new Date();

        @Override
        public void validate() {
            QL_REQUIRE(!Double.isNaN(sourceNominal), "source nominal not set");
            QL_REQUIRE(!Double.isNaN(targetNominal), "target nominal not set");
            QL_REQUIRE(!sourceCurrency.empty(), "source currency not set");
            QL_REQUIRE(!targetCurrency.empty(), "target currency not set");
            QL_REQUIRE(!TimeUtils.equals(maturityDate, new Date()),
                    "maturity date not set");
            QL_REQUIRE(!TimeUtils.equals(settlementDate, new Date()),
                    "settlement date not set");
        }
    }

    /** Results for the FX Forward pricing engine. */
    public static class results extends Instrument.results {
        public double fairForwardRate = Double.NaN;
        public double npvSourceCurrency = Double.NaN;
        public double npvTargetCurrency = Double.NaN;

        public results() {
            additionalResults = new HashMap<>();
        }

        @Override
        public void reset() {
            super.reset();
            fairForwardRate = Double.NaN;
            npvSourceCurrency = Double.NaN;
            npvTargetCurrency = Double.NaN;
        }
    }

    /**
     * Base class for FX Forward pricing engines. Official
     * {@code FxForward::engine}.
     */
    public static abstract class engine implements PricingEngine {
        protected final FxForward.arguments arguments_ = new FxForward.arguments();
        protected final FxForward.results results_ = new FxForward.results();
        private final Set<Observer> observers_ = new HashSet<>();

        @Override
        public FxForward.arguments getArguments() {
            return arguments_;
        }

        @Override
        public FxForward.results getResults() {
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
