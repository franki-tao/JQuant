package jquant.experimental.termstructures;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.patterns.Observable;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Base class for cross-currency basis swap rate helpers.
 *
 * <p>Port of QuantLib
 * {@code ql/experimental/termstructures/crosscurrencyratehelpers.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/crosscurrencyratehelpers.hpp
 */
public abstract class CrossCurrencyBasisSwapRateHelperBase
        extends CrossCurrencySwapRateHelperBase {
    protected IborIndex baseCcyIdx_;
    protected IborIndex quoteCcyIdx_;
    protected boolean isFxBaseCurrencyCollateralCurrency_;
    protected boolean isBasisOnFxBaseCurrencyLeg_;
    protected Optional<Frequency> paymentFrequency_;
    protected Optional<Frequency> quoteCcyPaymentFrequency_;
    protected Optional<Boolean> useIndexedCoupons_;
    protected StubIndexSelection baseStubIndexSelection_;
    protected StubIndexSelection quoteStubIndexSelection_;

    protected Schedule baseCcySchedule_;
    protected Schedule quoteCcySchedule_;
    protected List<CashFlow> baseCcyIborLeg_ = new ArrayList<>();
    protected List<CashFlow> quoteCcyIborLeg_ = new ArrayList<>();

    protected CrossCurrencyBasisSwapRateHelperBase(
            Handle<Quote> basis,
            Period tenor,
            int fixingDays,
            Calendar calendar,
            BusinessDayConvention convention,
            boolean endOfMonth,
            IborIndex baseCurrencyIndex,
            IborIndex quoteCurrencyIndex,
            Handle<YieldTermStructure> collateralCurve,
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg) {
        this(basis, tenor, fixingDays, calendar, convention, endOfMonth,
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency, isBasisOnFxBaseCurrencyLeg,
                Optional.empty(), 0, Optional.empty(), Optional.empty(), false,
                new StubIndexSelection(), new StubIndexSelection());
    }

    protected CrossCurrencyBasisSwapRateHelperBase(
            Handle<Quote> basis,
            Period tenor,
            int fixingDays,
            Calendar calendar,
            BusinessDayConvention convention,
            boolean endOfMonth,
            IborIndex baseCurrencyIndex,
            IborIndex quoteCurrencyIndex,
            Handle<YieldTermStructure> collateralCurve,
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg,
            Optional<Frequency> paymentFrequency,
            int paymentLag,
            Optional<Frequency> quoteCurrencyPaymentFrequency,
            Optional<Boolean> useIndexedCoupons,
            boolean paymentLagOnNotionalExchanges,
            StubIndexSelection baseStubIndexSelection,
            StubIndexSelection quoteStubIndexSelection) {
        super(basis, tenor, fixingDays, calendar, convention, endOfMonth,
                collateralCurve, paymentLag, paymentLagOnNotionalExchanges);
        baseCcyIdx_ = baseCurrencyIndex;
        quoteCcyIdx_ = quoteCurrencyIndex;
        isFxBaseCurrencyCollateralCurrency_ = isFxBaseCurrencyCollateralCurrency;
        isBasisOnFxBaseCurrencyLeg_ = isBasisOnFxBaseCurrencyLeg;
        paymentFrequency_ = normalizedPaymentFrequency(paymentFrequency);
        quoteCcyPaymentFrequency_ = normalizedPaymentFrequency(
                quoteCurrencyPaymentFrequency);
        useIndexedCoupons_ = useIndexedCoupons == null
                ? Optional.empty() : useIndexedCoupons;
        baseStubIndexSelection_ = CrossCurrencyRateHelperUtils
                .normalizeStubIndexSelection(baseStubIndexSelection);
        quoteStubIndexSelection_ = CrossCurrencyRateHelperUtils
                .normalizeStubIndexSelection(quoteStubIndexSelection);

        registerWith(baseCcyIdx_);
        registerWith(quoteCcyIdx_);
        for (IborIndex candidate : baseStubIndexSelection_.indices())
            registerWith(candidate);
        for (IborIndex candidate : quoteStubIndexSelection_.indices())
            registerWith(candidate);
        // initializeDates() is called by the concrete helper once its own
        // fields have been set (Java would otherwise dispatch to the subclass
        // override from this constructor).
    }

    @Override
    protected void initializeDates() {
        baseCcySchedule_ = CrossCurrencyRateHelperUtils.floatingLegSchedule(
                evaluationDate_, tenor_, fixingDays_, calendar_, convention_,
                endOfMonth_, baseCcyIdx_, paymentFrequency_);
        baseCcyIborLeg_ = CrossCurrencyRateHelperUtils.buildFloatingLeg(
                baseCcySchedule_, baseCcyIdx_, paymentLag_, useIndexedCoupons_,
                baseStubIndexSelection_);

        // If no quote-currency payment frequency was given, fall back to the
        // base-currency payment frequency (which may itself be unset, in which
        // case the quote-currency leg uses its own index tenor).
        Optional<Frequency> effectiveQuoteCcyFreq =
                quoteCcyPaymentFrequency_.isPresent()
                        ? quoteCcyPaymentFrequency_ : paymentFrequency_;
        quoteCcySchedule_ = CrossCurrencyRateHelperUtils.floatingLegSchedule(
                evaluationDate_, tenor_, fixingDays_, calendar_, convention_,
                endOfMonth_, quoteCcyIdx_, effectiveQuoteCcyFreq);
        quoteCcyIborLeg_ = CrossCurrencyRateHelperUtils.buildFloatingLeg(
                quoteCcySchedule_, quoteCcyIdx_, paymentLag_, useIndexedCoupons_,
                quoteStubIndexSelection_);

        initializeDatesFromLegs(baseCcyIborLeg_, quoteCcyIborLeg_);
    }

    protected Handle<YieldTermStructure> baseCcyLegDiscountHandle() {
        return isFxBaseCurrencyCollateralCurrency_
                ? collateralHandle_ : termStructureHandle_;
    }

    protected Handle<YieldTermStructure> quoteCcyLegDiscountHandle() {
        return isFxBaseCurrencyCollateralCurrency_
                ? termStructureHandle_ : collateralHandle_;
    }

    @Override
    public List<Observable> notificationObservables() {
        List<Observable> result = new ArrayList<>(
                super.notificationObservables());
        result.add(collateralHandle_.get());
        if (baseCcyIdx_ != null)
            result.add(baseCcyIdx_);
        if (quoteCcyIdx_ != null)
            result.add(quoteCcyIdx_);
        for (IborIndex candidate : baseStubIndexSelection_.indices())
            result.add(candidate);
        for (IborIndex candidate : quoteStubIndexSelection_.indices())
            result.add(candidate);
        return result;
    }
}
