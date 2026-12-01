package jquant.experimental.fx;

import jquant.CashFlow;
import jquant.Currency;
import jquant.PricingEngine;
import jquant.cashflows.CashFlows;
import jquant.cashflows.FloatingRateCoupon;
import jquant.cashflows.IborLeg;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.indexes.OvernightIndex;
import jquant.instruments.CrossCurrencySwap;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Mark-to-market cross-currency basis swap.
 *
 * <p>A float-vs-float cross-currency basis swap in which the notional of one
 * leg (the resettable leg) is reset for each coupon period to track the
 * prevailing FX rate, while the other leg keeps a constant notional that is
 * exchanged at inception and maturity.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/mtmcrosscurrencybasisswap.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/mtmcrosscurrencybasisswap.hpp
 */
public class MtMCrossCurrencyBasisSwap extends CrossCurrencySwap {
    public enum Type {
        PayFxBaseCurrency,
        ReceiveFxBaseCurrency
    }

    private final Type type_;
    private final double fxBaseNominal_;
    private final Currency fxBaseCurrency_;
    private final Schedule fxBaseSchedule_;
    private final IborIndex fxBaseIndex_;
    private final double fxBaseSpread_;
    private final double fxBaseGearing_;
    private final StubIndexSelection fxBaseStubIndexSelection_;

    private final double fxQuoteNominal_;
    private final Currency fxQuoteCurrency_;
    private final Schedule fxQuoteSchedule_;
    private final IborIndex fxQuoteIndex_;
    private final double fxQuoteSpread_;
    private final double fxQuoteGearing_;
    private final StubIndexSelection fxQuoteStubIndexSelection_;

    private final boolean isFxBaseCurrencyLegResettable_;
    private final FxResetConvention fxResetConvention_;

    private final int fxBasePaymentLag_;
    private final int fxQuotePaymentLag_;
    private final BusinessDayConvention fxBasePaymentConvention_;
    private final BusinessDayConvention fxQuotePaymentConvention_;
    private final Optional<Boolean> useIndexedCoupons_;

    // OIS only
    private final boolean fxBaseCompoundSpread_;
    private final Integer fxBaseLookbackDays_;
    private final boolean fxBaseObservationShift_;
    private final int fxBaseLockoutDays_;
    private final RateAveraging fxBaseAveragingMethod_;
    private final boolean fxQuoteCompoundSpread_;
    private final Integer fxQuoteLookbackDays_;
    private final boolean fxQuoteObservationShift_;
    private final int fxQuoteLockoutDays_;
    private final RateAveraging fxQuoteAveragingMethod_;
    private final boolean telescopicValueDates_;

    private double fairFxBaseSpread_ = Double.NaN;
    private double fairFxQuoteSpread_ = Double.NaN;
    private List<Double> fxResetRates_ = new ArrayList<>();
    private List<Double> fxResetNotionals_ = new ArrayList<>();

    /** Convenience constructor with the official defaulted arguments. */
    public MtMCrossCurrencyBasisSwap(Type type,
                                     double fxBaseNominal, Currency fxBaseCurrency,
                                     Schedule fxBaseSchedule, IborIndex fxBaseIndex,
                                     double fxBaseSpread, double fxBaseGearing,
                                     double fxQuoteNominal, Currency fxQuoteCurrency,
                                     Schedule fxQuoteSchedule, IborIndex fxQuoteIndex,
                                     double fxQuoteSpread, double fxQuoteGearing,
                                     boolean isFxBaseCurrencyLegResettable) {
        this(type, fxBaseNominal, fxBaseCurrency, fxBaseSchedule, fxBaseIndex,
                fxBaseSpread, fxBaseGearing, fxQuoteNominal, fxQuoteCurrency,
                fxQuoteSchedule, fxQuoteIndex, fxQuoteSpread, fxQuoteGearing,
                isFxBaseCurrencyLegResettable, 0, null, 0, 0,
                BusinessDayConvention.FOLLOWING, BusinessDayConvention.FOLLOWING,
                false, null, false, 0, RateAveraging.Compound,
                false, null, false, 0, RateAveraging.Compound,
                false, Optional.empty(), new StubIndexSelection(),
                new StubIndexSelection());
    }

    /** Official constructor. */
    public MtMCrossCurrencyBasisSwap(Type type,
                                     double fxBaseNominal, Currency fxBaseCurrency,
                                     Schedule fxBaseSchedule, IborIndex fxBaseIndex,
                                     double fxBaseSpread, double fxBaseGearing,
                                     double fxQuoteNominal, Currency fxQuoteCurrency,
                                     Schedule fxQuoteSchedule, IborIndex fxQuoteIndex,
                                     double fxQuoteSpread, double fxQuoteGearing,
                                     boolean isFxBaseCurrencyLegResettable,
                                     int fxResetFixingDays,
                                     Calendar fxResetFixingCalendar,
                                     int fxBasePaymentLag, int fxQuotePaymentLag,
                                     BusinessDayConvention fxBasePaymentConvention,
                                     BusinessDayConvention fxQuotePaymentConvention,
                                     boolean fxBaseCompoundSpread,
                                     Integer fxBaseLookbackDays,
                                     boolean fxBaseObservationShift,
                                     int fxBaseLockoutDays,
                                     RateAveraging fxBaseAveragingMethod,
                                     boolean fxQuoteCompoundSpread,
                                     Integer fxQuoteLookbackDays,
                                     boolean fxQuoteObservationShift,
                                     int fxQuoteLockoutDays,
                                     RateAveraging fxQuoteAveragingMethod,
                                     boolean telescopicValueDates,
                                     Optional<Boolean> useIndexedCoupons,
                                     StubIndexSelection fxBaseStubIndexSelection,
                                     StubIndexSelection fxQuoteStubIndexSelection) {
        super(2);
        type_ = type;
        fxBaseNominal_ = fxBaseNominal;
        fxBaseCurrency_ = fxBaseCurrency;
        fxBaseSchedule_ = fxBaseSchedule;
        fxBaseIndex_ = fxBaseIndex;
        fxBaseSpread_ = fxBaseSpread;
        fxBaseGearing_ = fxBaseGearing;
        fxBaseStubIndexSelection_ = fxBaseStubIndexSelection;
        fxQuoteNominal_ = fxQuoteNominal;
        fxQuoteCurrency_ = fxQuoteCurrency;
        fxQuoteSchedule_ = fxQuoteSchedule;
        fxQuoteIndex_ = fxQuoteIndex;
        fxQuoteSpread_ = fxQuoteSpread;
        fxQuoteGearing_ = fxQuoteGearing;
        fxQuoteStubIndexSelection_ = fxQuoteStubIndexSelection;
        isFxBaseCurrencyLegResettable_ = isFxBaseCurrencyLegResettable;
        fxResetConvention_ = new FxResetConvention(
                fxResetFixingDays,
                fxResetFixingDays != 0
                        && (fxResetFixingCalendar == null || fxResetFixingCalendar.empty())
                        ? (isFxBaseCurrencyLegResettable_
                        ? fxBaseSchedule_.calendar() : fxQuoteSchedule_.calendar())
                        : fxResetFixingCalendar);
        fxBasePaymentLag_ = fxBasePaymentLag;
        fxQuotePaymentLag_ = fxQuotePaymentLag;
        fxBasePaymentConvention_ = fxBasePaymentConvention;
        fxQuotePaymentConvention_ = fxQuotePaymentConvention;
        useIndexedCoupons_ = useIndexedCoupons == null
                ? Optional.empty() : useIndexedCoupons;
        fxBaseCompoundSpread_ = fxBaseCompoundSpread;
        fxBaseLookbackDays_ = fxBaseLookbackDays;
        fxBaseObservationShift_ = fxBaseObservationShift;
        fxBaseLockoutDays_ = fxBaseLockoutDays;
        fxBaseAveragingMethod_ = fxBaseAveragingMethod;
        fxQuoteCompoundSpread_ = fxQuoteCompoundSpread;
        fxQuoteLookbackDays_ = fxQuoteLookbackDays;
        fxQuoteObservationShift_ = fxQuoteObservationShift;
        fxQuoteLockoutDays_ = fxQuoteLockoutDays;
        fxQuoteAveragingMethod_ = fxQuoteAveragingMethod;
        telescopicValueDates_ = telescopicValueDates;
        registerWith(fxBaseIndex_);
        registerWith(fxQuoteIndex_);
        initialize();
    }

    private void initialize() {
        // Base-currency leg
        if (fxBaseIndex_ instanceof OvernightIndex on) {
            legs_.set(0, new OvernightLeg(fxBaseSchedule_, on)
                    .withNotionals(fxBaseNominal_)
                    .withSpreads(fxBaseSpread_)
                    .withGearings(fxBaseGearing_)
                    .withPaymentAdjustment(fxBasePaymentConvention_)
                    .withPaymentCalendar(fxBaseSchedule_.calendar())
                    .withPaymentLag(fxBasePaymentLag_)
                    .withCompoundingSpreadDaily(fxBaseCompoundSpread_)
                    .withLookbackDays(fxBaseLookbackDays_)
                    .withObservationShift(fxBaseObservationShift_)
                    .withLockoutDays(fxBaseLockoutDays_)
                    .withAveragingMethod(fxBaseAveragingMethod_)
                    .withTelescopicValueDates(telescopicValueDates_)
                    .build());
        } else {
            legs_.set(0, new IborLeg(fxBaseSchedule_, fxBaseIndex_)
                    .withNotionals(fxBaseNominal_)
                    .withSpreads(fxBaseSpread_)
                    .withGearings(fxBaseGearing_)
                    .withPaymentAdjustment(fxBasePaymentConvention_)
                    .withPaymentCalendar(fxBaseSchedule_.calendar())
                    .withPaymentLag(fxBasePaymentLag_)
                    .withIndexedCoupons(useIndexedCoupons_)
                    .withStubIndexSelection(fxBaseStubIndexSelection_)
                    .leg());
        }
        payer_[0] = paysFxBaseCurrency() ? -1.0 : +1.0;
        currencies_.set(0, fxBaseCurrency_);

        // Quote-currency leg
        if (fxQuoteIndex_ instanceof OvernightIndex on) {
            legs_.set(1, new OvernightLeg(fxQuoteSchedule_, on)
                    .withNotionals(fxQuoteNominal_)
                    .withSpreads(fxQuoteSpread_)
                    .withGearings(fxQuoteGearing_)
                    .withPaymentAdjustment(fxQuotePaymentConvention_)
                    .withPaymentCalendar(fxQuoteSchedule_.calendar())
                    .withPaymentLag(fxQuotePaymentLag_)
                    .withCompoundingSpreadDaily(fxQuoteCompoundSpread_)
                    .withLookbackDays(fxQuoteLookbackDays_)
                    .withObservationShift(fxQuoteObservationShift_)
                    .withLockoutDays(fxQuoteLockoutDays_)
                    .withAveragingMethod(fxQuoteAveragingMethod_)
                    .withTelescopicValueDates(telescopicValueDates_)
                    .build());
        } else {
            legs_.set(1, new IborLeg(fxQuoteSchedule_, fxQuoteIndex_)
                    .withNotionals(fxQuoteNominal_)
                    .withSpreads(fxQuoteSpread_)
                    .withGearings(fxQuoteGearing_)
                    .withPaymentAdjustment(fxQuotePaymentConvention_)
                    .withPaymentCalendar(fxQuoteSchedule_.calendar())
                    .withPaymentLag(fxQuotePaymentLag_)
                    .withIndexedCoupons(useIndexedCoupons_)
                    .withStubIndexSelection(fxQuoteStubIndexSelection_)
                    .leg());
        }
        payer_[1] = -payer_[0];
        currencies_.set(1, fxQuoteCurrency_);

        Date earliestDate = TimeUtils.min(
                CashFlows.startDate(legs_.get(0)), CashFlows.startDate(legs_.get(1)));
        Date maturityDate = TimeUtils.max(
                CashFlows.maturityDate(legs_.get(0)), CashFlows.maturityDate(legs_.get(1)));

        // The resettable leg's coupons are replaced by FX-resetting
        // equivalents, whose notional is the constant-leg notional converted
        // at each period's reset, and the netted notional exchanges of a
        // mark-to-market leg are added: the first notional at inception, the
        // reset difference at each period boundary, and the last notional at
        // maturity.  The FX rates the flows convert at are attached later by
        // the pricing engine.
        QL_REQUIRE(!Double.isNaN(constantLegNotional()),
                "Constant leg notional cannot be null");
        QL_REQUIRE(constantLegNotional() != 0.0,
                "Constant leg notional cannot be zero");

        int resettingLegNo = resettingLegIndex();
        Schedule resettingSchedule = resettingLegNo == 0
                ? fxBaseSchedule_ : fxQuoteSchedule_;
        BusinessDayConvention paymentConvention = resettingLegNo == 0
                ? fxBasePaymentConvention_ : fxQuotePaymentConvention_;
        Calendar paymentCalendar = resettingSchedule.calendar();

        List<CashFlow> resettingLeg = new ArrayList<>(
                2 * legs_.get(resettingLegNo).size() + 1);
        Optional<FxReset> previousReset = Optional.empty();
        for (CashFlow cashFlow : legs_.get(resettingLegNo)) {
            QL_REQUIRE(cashFlow instanceof FloatingRateCoupon,
                    "unexpected non-coupon cash flow on the resettable leg");
            FloatingRateCoupon coupon = (FloatingRateCoupon) cashFlow;
            FxReset reset = fxResetConvention_.reset(coupon.accrualStartDate());
            // An interim exchange establishes the new notional at the current
            // accrual period's FX value date.  Coupon payment lag does not
            // apply to notional exchanges.  The initial exchange is made on
            // the effective date, adjusted with the leg's payment convention.
            Date exchangeDate = previousReset.isPresent()
                    ? reset.valueDate()
                    : paymentCalendar.adjust(earliestDate, paymentConvention);
            resettingLeg.add(new FxResetNotionalExchange(
                    exchangeDate, constantLegNotional(), previousReset,
                    Optional.of(reset)));
            resettingLeg.add(new FxResetCoupon(
                    coupon, constantLegNotional(), reset));
            previousReset = Optional.of(reset);
        }
        resettingLeg.add(new FxResetNotionalExchange(
                paymentCalendar.adjust(maturityDate, paymentConvention),
                constantLegNotional(), previousReset, Optional.empty()));
        sortLegByDate(resettingLeg);
        legs_.set(resettingLegNo, resettingLeg);

        // Only the constant-notional leg gets the inception/maturity exchange flows.
        if (resettingLegNo != 0)
            addNotionalExchangesToLeg(
                    legs_.get(0), fxBaseSchedule_.calendar(), earliestDate,
                    maturityDate, fxBasePaymentConvention_, fxBaseNominal_, 0);

        if (resettingLegNo != 1)
            addNotionalExchangesToLeg(
                    legs_.get(1), fxQuoteSchedule_.calendar(), earliestDate,
                    maturityDate, fxQuotePaymentConvention_, fxQuoteNominal_, 0);

        for (List<CashFlow> leg : legs_) {
            for (CashFlow cashFlow : leg)
                registerWith(cashFlow);
        }
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        super.setupArguments(args);
        QL_REQUIRE(args instanceof MtMCrossCurrencyBasisSwap.arguments,
                "wrong argument type");

        MtMCrossCurrencyBasisSwap.arguments arguments =
                (MtMCrossCurrencyBasisSwap.arguments) args;
        arguments.resettingLegIndex = resettingLegIndex();
        arguments.constantLegIndex = constantLegIndex();
        arguments.fxResetFixingDays = fxResetConvention_.fixingDays();
        arguments.fxResetFixingCalendar = fxResetConvention_.fixingCalendar();
        arguments.fxBaseSpread = fxBaseSpread_;
        arguments.fxQuoteSpread = fxQuoteSpread_;
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);

        if (r instanceof MtMCrossCurrencyBasisSwap.results results) {
            fairFxBaseSpread_ = results.fairFxBaseSpread;
            fairFxQuoteSpread_ = results.fairFxQuoteSpread;
            fxResetRates_ = new ArrayList<>(results.fxResetRates);
            fxResetNotionals_ = new ArrayList<>(results.fxResetNotionals);
        } else {
            fairFxBaseSpread_ = Double.NaN;
            fairFxQuoteSpread_ = Double.NaN;
            fxResetRates_.clear();
            fxResetNotionals_.clear();
        }

        final double basisPoint = 1.0e-4;
        if (Double.isNaN(fairFxBaseSpread_) && !Double.isNaN(legBPS_[0])) {
            QL_REQUIRE(legBPS_[0] != 0.0,
                    "cannot calculate fair FX-base spread: null leg BPS");
            fairFxBaseSpread_ = fxBaseSpread_ - NPV_ / (legBPS_[0] / basisPoint);
        }
        if (Double.isNaN(fairFxQuoteSpread_) && !Double.isNaN(legBPS_[1])) {
            QL_REQUIRE(legBPS_[1] != 0.0,
                    "cannot calculate fair FX-quote spread: null leg BPS");
            fairFxQuoteSpread_ = fxQuoteSpread_ - NPV_ / (legBPS_[1] / basisPoint);
        }
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        fairFxBaseSpread_ = Double.NaN;
        fairFxQuoteSpread_ = Double.NaN;
        fxResetRates_.clear();
        fxResetNotionals_.clear();
    }

    // ------------------------------------------------------------------
    // Inspectors
    // ------------------------------------------------------------------
    public Type type() {
        return type_;
    }

    public boolean paysFxBaseCurrency() {
        return type_ == Type.PayFxBaseCurrency;
    }

    public double fxBaseNominal() {
        return fxBaseNominal_;
    }

    public Currency fxBaseCurrency() {
        return fxBaseCurrency_;
    }

    public Schedule fxBaseSchedule() {
        return fxBaseSchedule_;
    }

    public IborIndex fxBaseIndex() {
        return fxBaseIndex_;
    }

    public double fxBaseSpread() {
        return fxBaseSpread_;
    }

    public double fxBaseGearing() {
        return fxBaseGearing_;
    }

    public StubIndexSelection fxBaseStubIndexSelection() {
        return fxBaseStubIndexSelection_;
    }

    public StubIndexSelection fxQuoteStubIndexSelection() {
        return fxQuoteStubIndexSelection_;
    }

    public double fxQuoteNominal() {
        return fxQuoteNominal_;
    }

    public Currency fxQuoteCurrency() {
        return fxQuoteCurrency_;
    }

    public Schedule fxQuoteSchedule() {
        return fxQuoteSchedule_;
    }

    public IborIndex fxQuoteIndex() {
        return fxQuoteIndex_;
    }

    public double fxQuoteSpread() {
        return fxQuoteSpread_;
    }

    public double fxQuoteGearing() {
        return fxQuoteGearing_;
    }

    public double payNominal() {
        return paysFxBaseCurrency() ? fxBaseNominal_ : fxQuoteNominal_;
    }

    public Currency payCurrency() {
        return paysFxBaseCurrency() ? fxBaseCurrency_ : fxQuoteCurrency_;
    }

    public Schedule paySchedule() {
        return paysFxBaseCurrency() ? fxBaseSchedule_ : fxQuoteSchedule_;
    }

    public IborIndex payIndex() {
        return paysFxBaseCurrency() ? fxBaseIndex_ : fxQuoteIndex_;
    }

    public double paySpread() {
        return paysFxBaseCurrency() ? fxBaseSpread_ : fxQuoteSpread_;
    }

    public double payGearing() {
        return paysFxBaseCurrency() ? fxBaseGearing_ : fxQuoteGearing_;
    }

    public double recNominal() {
        return paysFxBaseCurrency() ? fxQuoteNominal_ : fxBaseNominal_;
    }

    public Currency recCurrency() {
        return paysFxBaseCurrency() ? fxQuoteCurrency_ : fxBaseCurrency_;
    }

    public Schedule recSchedule() {
        return paysFxBaseCurrency() ? fxQuoteSchedule_ : fxBaseSchedule_;
    }

    public IborIndex recIndex() {
        return paysFxBaseCurrency() ? fxQuoteIndex_ : fxBaseIndex_;
    }

    public double recSpread() {
        return paysFxBaseCurrency() ? fxQuoteSpread_ : fxBaseSpread_;
    }

    public double recGearing() {
        return paysFxBaseCurrency() ? fxQuoteGearing_ : fxBaseGearing_;
    }

    /** True if the base-currency (first) leg is the resettable leg. */
    public boolean isFxBaseCurrencyLegResettable() {
        return isFxBaseCurrencyLegResettable_;
    }

    public int resettingLegIndex() {
        return isFxBaseCurrencyLegResettable_ ? 0 : 1;
    }

    public int constantLegIndex() {
        return isFxBaseCurrencyLegResettable_ ? 1 : 0;
    }

    public List<CashFlow> resettingLeg() {
        return legs_.get(resettingLegIndex());
    }

    public List<CashFlow> constantLeg() {
        return legs_.get(constantLegIndex());
    }

    /** Notional of the constant leg, in its own currency. */
    public double constantLegNotional() {
        return isFxBaseCurrencyLegResettable_ ? fxQuoteNominal_ : fxBaseNominal_;
    }

    public int fxResetFixingDays() {
        return fxResetConvention_.fixingDays();
    }

    public Calendar fxResetFixingCalendar() {
        return fxResetConvention_.fixingCalendar();
    }

    public BusinessDayConvention fxBasePaymentConvention() {
        return fxBasePaymentConvention_;
    }

    public BusinessDayConvention fxQuotePaymentConvention() {
        return fxQuotePaymentConvention_;
    }

    /** FX rates used to determine the resettable coupon notionals. */
    public List<Double> fxResetRates() {
        calculate();
        return fxResetRates_;
    }

    /** Notionals of the resettable coupons, in resetting-leg currency. */
    public List<Double> fxResetNotionals() {
        calculate();
        return fxResetNotionals_;
    }

    public double fairFxBaseSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairFxBaseSpread_),
                "Fair FX-base spread is not available");
        return fairFxBaseSpread_;
    }

    public double fairFxQuoteSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairFxQuoteSpread_),
                "Fair FX-quote spread is not available");
        return fairFxQuoteSpread_;
    }

    public double fairPaySpread() {
        return paysFxBaseCurrency() ? fairFxBaseSpread() : fairFxQuoteSpread();
    }

    public double fairRecSpread() {
        return paysFxBaseCurrency() ? fairFxQuoteSpread() : fairFxBaseSpread();
    }

    // ------------------------------------------------------------------
    // Arguments, results and engine (official nested classes).
    // ------------------------------------------------------------------
    public static class arguments extends CrossCurrencySwap.arguments {
        /** Index of the resettable leg. */
        public Integer resettingLegIndex = null;
        /** Index of the constant-notional leg whose notional is converted at reset. */
        public Integer constantLegIndex = null;
        /** Convention for the FX fixing and its associated spot value date. */
        public int fxResetFixingDays = 0;
        public Calendar fxResetFixingCalendar;
        public double fxBaseSpread = Double.NaN;
        public double fxQuoteSpread = Double.NaN;

        @Override
        public void validate() {
            super.validate();
            QL_REQUIRE(resettingLegIndex != null,
                    "Resetting leg index cannot be null");
            QL_REQUIRE(constantLegIndex != null,
                    "Constant leg index cannot be null");
            QL_REQUIRE(resettingLegIndex < legs.size(),
                    "Resetting leg index (" + resettingLegIndex + ") out of range");
            QL_REQUIRE(constantLegIndex < legs.size(),
                    "Constant leg index (" + constantLegIndex + ") out of range");
            QL_REQUIRE(!resettingLegIndex.equals(constantLegIndex),
                    "Resetting leg and constant leg must be different");
            QL_REQUIRE(!Double.isNaN(fxBaseSpread),
                    "FX-base spread cannot be null");
            QL_REQUIRE(!Double.isNaN(fxQuoteSpread),
                    "FX-quote spread cannot be null");
        }
    }

    public static class results extends CrossCurrencySwap.results {
        public double fairFxBaseSpread = Double.NaN;
        public double fairFxQuoteSpread = Double.NaN;
        public List<Double> fxResetRates = new ArrayList<>();
        public List<Double> fxResetNotionals = new ArrayList<>();

        @Override
        public void reset() {
            super.reset();
            fairFxBaseSpread = Double.NaN;
            fairFxQuoteSpread = Double.NaN;
            fxResetRates.clear();
            fxResetNotionals.clear();
        }
    }

    /** Base class for MtM cross-currency basis swap engines. */
    public static abstract class engine implements PricingEngine {
        protected final MtMCrossCurrencyBasisSwap.arguments arguments_ =
                new MtMCrossCurrencyBasisSwap.arguments();
        protected final MtMCrossCurrencyBasisSwap.results results_ =
                new MtMCrossCurrencyBasisSwap.results();
        private final Set<Observer> observers_ = new HashSet<>();

        @Override
        public MtMCrossCurrencyBasisSwap.arguments getArguments() {
            return arguments_;
        }

        @Override
        public MtMCrossCurrencyBasisSwap.results getResults() {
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
