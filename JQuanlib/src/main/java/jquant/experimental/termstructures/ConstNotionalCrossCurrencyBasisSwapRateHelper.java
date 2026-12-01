package jquant.experimental.termstructures;

import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.instruments.ConstNotionalCrossCurrencyBasisSwap;
import jquant.pricingengines.swap.DiscountingConstNotionalCrossCurrencySwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Frequency;
import jquant.time.Period;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Rate helper for bootstrapping over constant-notional cross-currency basis
 * swaps.
 *
 * <p>Unlike marked-to-market cross-currency swaps, both notionals expressed in
 * base and quote currency remain constant throughout the lifetime of the swap.
 *
 * <p>Port of QuantLib
 * {@code ql/experimental/termstructures/crosscurrencyratehelpers.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/crosscurrencyratehelpers.hpp
 */
public class ConstNotionalCrossCurrencyBasisSwapRateHelper
        extends CrossCurrencyBasisSwapRateHelperBase {
    private ConstNotionalCrossCurrencyBasisSwap swap_;

    public ConstNotionalCrossCurrencyBasisSwapRateHelper(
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

    public ConstNotionalCrossCurrencyBasisSwapRateHelper(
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
            Optional<Boolean> useIndexedCoupons) {
        this(basis, tenor, fixingDays, calendar, convention, endOfMonth,
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency, isBasisOnFxBaseCurrencyLeg,
                paymentFrequency, paymentLag, quoteCurrencyPaymentFrequency,
                useIndexedCoupons, false, new StubIndexSelection(),
                new StubIndexSelection());
    }

    /** Official constructor. */
    public ConstNotionalCrossCurrencyBasisSwapRateHelper(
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
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency, isBasisOnFxBaseCurrencyLeg,
                paymentFrequency, paymentLag, quoteCurrencyPaymentFrequency,
                useIndexedCoupons, paymentLagOnNotionalExchanges,
                baseStubIndexSelection, quoteStubIndexSelection);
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
        swap_ = new ConstNotionalCrossCurrencyBasisSwap(
                1.0, baseCcyIdx_.currency(), baseCcySchedule_, baseCcyIdx_,
                0.0, 1.0,
                1.0, quoteCcyIdx_.currency(), quoteCcySchedule_, quoteCcyIdx_,
                0.0, 1.0,
                paymentLag_, paymentLag_, false, null, false, 0,
                RateAveraging.Compound,
                false, null, false, 0, RateAveraging.Compound,
                false, useIndexedCoupons_.orElse(null),
                paymentLagOnNotionalExchanges_, baseStubIndexSelection_,
                quoteStubIndexSelection_);
        swap_.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        quoteCcyIdx_.currency(), quoteCcyLegDiscountHandle(),
                        baseCcyIdx_.currency(), baseCcyLegDiscountHandle(),
                        new Handle<>(new SimpleQuote(1.0), true), true,
                        null, null, null));
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(!termStructureHandle_.empty(), "term structure not set");
        QL_REQUIRE(!collateralHandle_.empty(),
                "collateral term structure not set");

        double[] base = CrossCurrencyRateHelperUtils.npvbpsConstNotionalLeg(
                baseCcyIborLeg_, initialNotionalExchangeDate_,
                finalNotionalExchangeDate_, baseCcyLegDiscountHandle());
        double[] quote = CrossCurrencyRateHelperUtils.npvbpsConstNotionalLeg(
                quoteCcyIborLeg_, initialNotionalExchangeDate_,
                finalNotionalExchangeDate_, quoteCcyLegDiscountHandle());

        double bps = isBasisOnFxBaseCurrencyLeg_ ? -base[1] : quote[1];

        QL_REQUIRE(Math.abs(bps) > 0.0, "null BPS");

        return -(quote[0] - base[0]) / bps;
    }

    public ConstNotionalCrossCurrencyBasisSwap swap() {
        return swap_;
    }
}
