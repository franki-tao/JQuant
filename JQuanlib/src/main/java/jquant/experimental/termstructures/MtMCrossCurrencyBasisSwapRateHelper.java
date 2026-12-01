package jquant.experimental.termstructures;

import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.experimental.fx.DiscountingMtMCrossCurrencyBasisSwapEngine;
import jquant.experimental.fx.MtMCrossCurrencyBasisSwap;
import jquant.indexes.IborIndex;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Frequency;
import jquant.time.Period;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Rate helper for bootstrapping over mark-to-market cross-currency basis swaps.
 *
 * <p>Helper for a cross-currency swap with resetting notional: at each
 * accrual-period boundary the notional on the MtM leg is reset to reflect
 * changes in the FX rate, reducing the counterparty and FX risk of the
 * structure.
 *
 * <p>Port of QuantLib
 * {@code ql/experimental/termstructures/crosscurrencyratehelpers.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/crosscurrencyratehelpers.hpp
 */
public class MtMCrossCurrencyBasisSwapRateHelper
        extends CrossCurrencyBasisSwapRateHelperBase {
    private final boolean isFxBaseCurrencyLegResettable_;
    private final int fxResetFixingDays_;
    private final Calendar fxResetFixingCalendar_;
    private MtMCrossCurrencyBasisSwap swap_;

    public MtMCrossCurrencyBasisSwapRateHelper(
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
            boolean isFxBaseCurrencyLegResettable) {
        this(basis, tenor, fixingDays, calendar, convention, endOfMonth,
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency, isBasisOnFxBaseCurrencyLeg,
                isFxBaseCurrencyLegResettable, Optional.empty(), 0,
                Optional.empty(), 0, null, Optional.empty(),
                new StubIndexSelection(), new StubIndexSelection());
    }

    /** Official constructor. */
    public MtMCrossCurrencyBasisSwapRateHelper(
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
            boolean isFxBaseCurrencyLegResettable,
            Optional<Frequency> paymentFrequency,
            int paymentLag,
            Optional<Frequency> quoteCurrencyPaymentFrequency,
            int fxResetFixingDays,
            Calendar fxResetFixingCalendar,
            Optional<Boolean> useIndexedCoupons,
            StubIndexSelection baseStubIndexSelection,
            StubIndexSelection quoteStubIndexSelection) {
        super(basis, tenor, fixingDays, calendar, convention, endOfMonth,
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency, isBasisOnFxBaseCurrencyLeg,
                paymentFrequency, paymentLag, quoteCurrencyPaymentFrequency,
                useIndexedCoupons, false, baseStubIndexSelection,
                quoteStubIndexSelection);
        isFxBaseCurrencyLegResettable_ = isFxBaseCurrencyLegResettable;
        fxResetFixingDays_ = fxResetFixingDays;
        // Official Calendar() is an empty (uninitialized) calendar, not
        // NullCalendar.
        fxResetFixingCalendar_ = fxResetFixingCalendar != null
                ? fxResetFixingCalendar : new Calendar() {
                };
        initializeDates();
    }

    @Override
    protected void initializeDates() {
        super.initializeDates();
        buildSwap();
    }

    private void buildSwap() {
        // The exposed swap mirrors the helper's par convention: unit
        // notionals, zero spreads and spot FX = 1, so that its fair spread on
        // the basis leg reproduces the helper quote. It pays the base-currency
        // leg.
        swap_ = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                1.0, baseCcyIdx_.currency(), baseCcySchedule_, baseCcyIdx_,
                0.0, 1.0,
                1.0, quoteCcyIdx_.currency(), quoteCcySchedule_, quoteCcyIdx_,
                0.0, 1.0,
                isFxBaseCurrencyLegResettable_, fxResetFixingDays_,
                fxResetFixingCalendar_, paymentLag_, paymentLag_,
                convention_, convention_, false, null, false, 0,
                RateAveraging.Compound,
                false, null, false, 0, RateAveraging.Compound,
                false, useIndexedCoupons_,
                baseStubIndexSelection_, quoteStubIndexSelection_);
        swap_.setPricingEngine(
                new DiscountingMtMCrossCurrencyBasisSwapEngine(
                        quoteCcyIdx_.currency(), quoteCcyLegDiscountHandle(),
                        baseCcyIdx_.currency(), baseCcyLegDiscountHandle(),
                        new Handle<>(new SimpleQuote(1.0), true),
                        Optional.of(true), null, null, null));
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(!termStructureHandle_.empty(), "term structure not set");
        QL_REQUIRE(!collateralHandle_.empty(),
                "collateral term structure not set");

        swap_.deepUpdate();
        if (isBasisOnFxBaseCurrencyLeg_)
            return swap_.fairFxBaseSpread();
        return swap_.fairFxQuoteSpread();
    }

    // ------------------------------------------------------------------
    // Inspectors
    // ------------------------------------------------------------------
    /** The underlying par swap: unit notionals, zero spreads, spot FX = 1. */
    public MtMCrossCurrencyBasisSwap swap() {
        return swap_;
    }

    /** Number of business days from an FX value date to its fixing date. */
    public int fxResetFixingDays() {
        return fxResetFixingDays_;
    }

    /** The calendar used to determine FX fixing dates. */
    public Calendar fxResetFixingCalendar() {
        return fxResetFixingCalendar_;
    }
}
