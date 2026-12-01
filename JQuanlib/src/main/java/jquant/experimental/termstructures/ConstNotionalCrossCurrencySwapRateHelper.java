package jquant.experimental.termstructures;

import jquant.Currency;
import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.instruments.ConstNotionalCrossCurrencyFixedVsFloatingSwap;
import jquant.instruments.Swap;
import jquant.pricingengines.swap.DiscountingConstNotionalCrossCurrencySwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Rate helper for bootstrapping fixed-versus-floating cross-currency par
 * swaps.
 *
 * <p>Since the swap is quoted at par, the FX spot cancels out and is not
 * required. The {@code collateralOnFixedLeg} flag determines which leg is
 * discounted using the provided collateral curve, while the other leg's
 * discount curve is the one being bootstrapped.
 *
 * <p>Port of QuantLib
 * {@code ql/experimental/termstructures/crosscurrencyratehelpers.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/crosscurrencyratehelpers.hpp
 */
public class ConstNotionalCrossCurrencySwapRateHelper
        extends CrossCurrencySwapRateHelperBase {
    private final Frequency fixedFrequency_;
    private final DayCounter fixedDayCount_;
    private final IborIndex floatIndex_;
    private final boolean collateralOnFixedLeg_;
    private final Optional<Boolean> useIndexedCoupons_;
    private final Optional<Frequency> floatPaymentFrequency_;
    private final StubIndexSelection floatStubIndexSelection_;

    private ConstNotionalCrossCurrencyFixedVsFloatingSwap xccySwap_;

    public ConstNotionalCrossCurrencySwapRateHelper(
            Handle<Quote> fixedRate,
            Period tenor,
            int fixingDays,
            Calendar calendar,
            BusinessDayConvention convention,
            boolean endOfMonth,
            Frequency fixedFrequency,
            DayCounter fixedDayCount,
            IborIndex floatIndex,
            Handle<YieldTermStructure> collateralCurve,
            boolean collateralOnFixedLeg) {
        this(fixedRate, tenor, fixingDays, calendar, convention, endOfMonth,
                fixedFrequency, fixedDayCount, floatIndex, collateralCurve,
                collateralOnFixedLeg, 0, Optional.empty(), Optional.empty(),
                new StubIndexSelection());
    }

    /** Official constructor. */
    public ConstNotionalCrossCurrencySwapRateHelper(
            Handle<Quote> fixedRate,
            Period tenor,
            int fixingDays,
            Calendar calendar,
            BusinessDayConvention convention,
            boolean endOfMonth,
            Frequency fixedFrequency,
            DayCounter fixedDayCount,
            IborIndex floatIndex,
            Handle<YieldTermStructure> collateralCurve,
            boolean collateralOnFixedLeg,
            int paymentLag,
            Optional<Boolean> useIndexedCoupons,
            Optional<Frequency> floatPaymentFrequency,
            StubIndexSelection floatStubIndexSelection) {
        super(fixedRate, tenor, fixingDays, calendar, convention, endOfMonth,
                collateralCurve, paymentLag);
        fixedFrequency_ = fixedFrequency;
        fixedDayCount_ = fixedDayCount;
        floatIndex_ = floatIndex;
        collateralOnFixedLeg_ = collateralOnFixedLeg;
        useIndexedCoupons_ = useIndexedCoupons == null
                ? Optional.empty() : useIndexedCoupons;
        floatPaymentFrequency_ = normalizedPaymentFrequency(
                floatPaymentFrequency);
        floatStubIndexSelection_ = CrossCurrencyRateHelperUtils
                .normalizeStubIndexSelection(floatStubIndexSelection);

        QL_REQUIRE(floatIndex_ != null, "floating index required");
        registerWith(floatIndex_);
        for (IborIndex candidate : floatStubIndexSelection_.indices())
            registerWith(candidate);

        initializeDates();
    }

    @Override
    protected void initializeDates() {
        double nominal = 1.0;
        // Both legs roll on the helper's calendar and convention. The floating
        // index supplies its fixing calendar for fixings, not for the accrual
        // schedule. Taking the roll convention or calendar from the index
        // would make the two legs diverge at a month-end roll and move the
        // implied pillar.
        Schedule fixedSch = CrossCurrencyRateHelperUtils.legSchedule(
                evaluationDate_, tenor_, new Period(fixedFrequency_),
                fixingDays_, calendar_, convention_, endOfMonth_);
        // An overnight index has no payment frequency of its own, so
        // floatingLegSchedule requires one to have been supplied.
        Schedule floatSch = CrossCurrencyRateHelperUtils.floatingLegSchedule(
                evaluationDate_, tenor_, fixingDays_, calendar_, convention_,
                endOfMonth_, floatIndex_, floatPaymentFrequency_);

        xccySwap_ = new ConstNotionalCrossCurrencyFixedVsFloatingSwap(
                Swap.Type.Payer,
                nominal,
                new Currency(),
                fixedSch,
                CrossCurrencyRateHelperUtils.SAMPLE_FIXED_RATE,
                fixedDayCount_,
                convention_,
                paymentLag_,
                calendar_,
                nominal,
                floatIndex_.currency(),
                floatSch,
                floatIndex_,
                0.0,
                convention_,
                paymentLag_,
                calendar_,
                false, false, null, false, 0, RateAveraging.Compound,
                useIndexedCoupons_.orElse(null),
                floatStubIndexSelection_);
        xccySwap_.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        floatIndex_.currency(), floatingLegDiscountHandle(),
                        new Currency(), fixedLegDiscountHandle(),
                        new Handle<>(new SimpleQuote(1.0), true), true,
                        null, null, null));

        initializeDatesFromLegs(xccySwap_.leg(0), xccySwap_.leg(1));
    }

    protected Handle<YieldTermStructure> fixedLegDiscountHandle() {
        return collateralOnFixedLeg_ ? collateralHandle_ : termStructureHandle_;
    }

    protected Handle<YieldTermStructure> floatingLegDiscountHandle() {
        return collateralOnFixedLeg_ ? termStructureHandle_ : collateralHandle_;
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(!termStructureHandle_.empty(), "term structure not set");
        QL_REQUIRE(!collateralHandle_.empty(),
                "collateral term structure not set");
        xccySwap_.deepUpdate();

        return xccySwap_.fairRate();
    }

    public ConstNotionalCrossCurrencyFixedVsFloatingSwap swap() {
        return xccySwap_;
    }
}
