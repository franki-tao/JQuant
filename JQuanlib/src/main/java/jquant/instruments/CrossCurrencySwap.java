package jquant.instruments;

import jquant.CashFlow;
import jquant.Currency;
import jquant.PricingEngine;
import jquant.cashflows.SimpleCashFlow;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Generic cross-currency swap.
 *
 * <p>This base class adds leg currencies and in-currency leg results to the
 * standard swap interface.
 *
 * <p>Port of QuantLib {@code ql/instruments/crosscurrencyswap.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/crosscurrencyswap.hpp
 */
public class CrossCurrencySwap extends Swap {

    protected final List<Currency> currencies_ = new ArrayList<>();
    private double[] inCcyLegNPV_;
    private double[] inCcyLegBPS_;
    private double[] npvDateDiscounts_;

    /** First leg is paid and the second is received. */
    public CrossCurrencySwap(final List<CashFlow> firstLeg,
                             final Currency firstLegCcy,
                             final List<CashFlow> secondLeg,
                             final Currency secondLegCcy) {
        super(firstLeg, secondLeg);
        inCcyLegNPV_ = new double[2];
        inCcyLegBPS_ = new double[2];
        npvDateDiscounts_ = new double[2];
        currencies_.add(firstLegCcy);
        currencies_.add(secondLegCcy);
    }

    /** Multi-leg constructor with leg currencies. */
    public CrossCurrencySwap(final List<List<CashFlow>> legs,
                             final List<Boolean> payer,
                             final List<Currency> currencies) {
        super(legs, toPrimitive(payer));
        currencies_.addAll(currencies);
        inCcyLegNPV_ = new double[legs.size()];
        inCcyLegBPS_ = new double[legs.size()];
        npvDateDiscounts_ = new double[legs.size()];
        QL_REQUIRE(payer.size() == currencies_.size(), "Size mismatch "
                + "between payer (" + payer.size() + ") and currencies ("
                + currencies_.size() + ")");
    }

    /** Official {@code std::vector<bool>} mapped to a boolean array. */
    private static boolean[] toPrimitive(List<Boolean> payer) {
        boolean[] flags = new boolean[payer.size()];
        for (int i = 0; i < flags.length; ++i)
            flags[i] = payer.get(i);
        return flags;
    }

    /** Constructor used by derived classes that build their legs themselves. */
    protected CrossCurrencySwap(int legs) {
        super(legs);
        for (int i = 0; i < legs; ++i)
            currencies_.add(new Currency());
        inCcyLegNPV_ = new double[legs];
        inCcyLegBPS_ = new double[legs];
        npvDateDiscounts_ = new double[legs];
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        super.setupArguments(args);
        QL_REQUIRE(args instanceof CrossCurrencySwap.arguments,
                "The arguments are not of type cross currency swap");
        ((CrossCurrencySwap.arguments) args)
                .currencies = new ArrayList<>(currencies_);
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);
        QL_REQUIRE(r instanceof CrossCurrencySwap.results,
                "The results are not of type cross currency swap");
        CrossCurrencySwap.results results = (CrossCurrencySwap.results) r;

        if (results.inCcyLegNPV != null && results.inCcyLegNPV.length > 0) {
            QL_REQUIRE(results.inCcyLegNPV.length == inCcyLegNPV_.length,
                    "Wrong number of in currency leg NPVs returned by engine");
            inCcyLegNPV_ = results.inCcyLegNPV.clone();
        } else {
            Arrays.fill(inCcyLegNPV_, Double.NaN);
        }

        if (results.inCcyLegBPS != null && results.inCcyLegBPS.length > 0) {
            QL_REQUIRE(results.inCcyLegBPS.length == inCcyLegBPS_.length,
                    "Wrong number of in currency leg BPSs returned by engine");
            inCcyLegBPS_ = results.inCcyLegBPS.clone();
        } else {
            Arrays.fill(inCcyLegBPS_, Double.NaN);
        }

        if (results.npvDateDiscounts != null
                && results.npvDateDiscounts.length > 0) {
            QL_REQUIRE(results.npvDateDiscounts.length == npvDateDiscounts_.length,
                    "Wrong number of npv date discounts returned by engine");
            npvDateDiscounts_ = results.npvDateDiscounts.clone();
        } else {
            Arrays.fill(npvDateDiscounts_, Double.NaN);
        }
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        Arrays.fill(inCcyLegBPS_, 0.0);
        Arrays.fill(inCcyLegNPV_, 0.0);
        Arrays.fill(npvDateDiscounts_, 0.0);
    }

    public Currency legCurrency(int j) {
        QL_REQUIRE(j < legs_.size(), "leg# " + j + " doesn't exist!");
        return currencies_.get(j);
    }

    public double inCcyLegBPS(int j) {
        QL_REQUIRE(j < legs_.size(), "leg# " + j + " doesn't exist!");
        calculate();
        return inCcyLegBPS_[j];
    }

    public double inCcyLegNPV(int j) {
        QL_REQUIRE(j < legs_.size(), "leg #" + j + " doesn't exist!");
        calculate();
        return inCcyLegNPV_[j];
    }

    public double npvDateDiscounts(int j) {
        QL_REQUIRE(j < legs_.size(), "leg #" + j + " doesn't exist!");
        calculate();
        return npvDateDiscounts_[j];
    }

    /*! Official {@code CrossCurrencySwap::addNotionalExchangesToLeg}. */
    protected static void addNotionalExchangesToLeg(
            List<CashFlow> leg,
            final Calendar calendar,
            Date earliestDate,
            Date maturityDate,
            BusinessDayConvention legBdc,
            double nominal,
            int paymentLag) {
        // By default principal exchanges settle on the effective and maturity
        // dates: the payment lag belongs to coupon payments only, and the
        // dates are adjusted with the leg's payment convention.  A non-zero
        // paymentLag instead lags both exchanges like the coupons, so the
        // final exchange settles together with the final coupon and the
        // initial exchange falls on the lagged settlement date.  (advance()
        // with zero days reduces to adjust(), so the default keeps the
        // effective/maturity behaviour.)
        // Initial notional exchange
        Date aDate = calendar.advance(earliestDate, paymentLag,
                TimeUnit.DAYS, legBdc);
        leg.add(0, new SimpleCashFlow(-nominal, aDate));

        // Final notional exchange
        aDate = calendar.advance(maturityDate, paymentLag,
                TimeUnit.DAYS, legBdc);
        leg.add(new SimpleCashFlow(nominal, aDate));

        // A lagged final coupon can pay after the maturity-date exchange.
        sortLegByDate(leg);
    }

    /*! Official {@code CrossCurrencySwap::sortLegByDate} (stable sort). */
    protected static void sortLegByDate(List<CashFlow> leg) {
        leg.sort((a, b) -> {
            Date da = a.date();
            Date db = b.date();
            if (TimeUtils.equals(da, db))
                return 0;
            return TimeUtils.less(da, db) ? -1 : 1;
        });
    }

    /** Arguments for cross-currency swap engines. */
    public static class arguments extends DiscountingMultiLegSwapEngine.arguments {
        public List<Currency> currencies = new ArrayList<>();

        @Override
        public void validate() {
            super.validate();
            QL_REQUIRE(legs.size() == currencies.size(),
                    "Number of legs is not equal to number of currencies");
        }
    }

    /** Results for cross-currency swap engines. */
    public static class results extends DiscountingMultiLegSwapEngine.results {
        public double[] inCcyLegNPV;
        public double[] inCcyLegBPS;
        public double[] npvDateDiscounts;

        public results() {
            additionalResults = new java.util.HashMap<>();
        }

        @Override
        public void reset() {
            super.reset();
            inCcyLegNPV = null;
            inCcyLegBPS = null;
            npvDateDiscounts = null;
        }
    }

    /**
     * Base class for cross-currency swap pricing engines. Official
     * {@code CrossCurrencySwap::engine}.
     */
    public static abstract class engine implements PricingEngine {
        protected final CrossCurrencySwap.arguments arguments_ =
                new CrossCurrencySwap.arguments();
        protected final CrossCurrencySwap.results results_ =
                new CrossCurrencySwap.results();
        private final Set<Observer> observers_ = new HashSet<>();

        @Override
        public CrossCurrencySwap.arguments getArguments() {
            return arguments_;
        }

        @Override
        public CrossCurrencySwap.results getResults() {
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
