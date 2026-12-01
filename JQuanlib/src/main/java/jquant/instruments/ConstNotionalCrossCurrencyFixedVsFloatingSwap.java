package jquant.instruments;

import jquant.CashFlow;
import jquant.Currency;
import jquant.PricingEngine;
import jquant.cashflows.CashFlows;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.IborLeg;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.indexes.OvernightIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.DayCounter;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Cross-currency fixed-vs-floating swap.
 *
 * <p>Port of QuantLib
 * {@code ql/instruments/constnotionalcrosscurrencyfixedvsfloatingswap.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/constnotionalcrosscurrencyfixedvsfloatingswap.hpp
 */
public class ConstNotionalCrossCurrencyFixedVsFloatingSwap
        extends ConstNotionalCrossCurrencySwap {

    private final Swap.Type type_;

    private final double fixedNominal_;
    private final Currency fixedCurrency_;
    private final Schedule fixedSchedule_;
    private final double fixedRate_;
    private final DayCounter fixedDayCount_;
    private final BusinessDayConvention fixedPaymentBdc_;
    private final int fixedPaymentLag_;
    private final Calendar fixedPaymentCalendar_;

    private final double floatNominal_;
    private final Currency floatCurrency_;
    private final Schedule floatSchedule_;
    private final IborIndex floatIndex_;
    private final double floatSpread_;
    private final BusinessDayConvention floatPaymentBdc_;
    private final int floatPaymentLag_;
    private final Calendar floatPaymentCalendar_;
    private final boolean telescopicValueDates_;
    private final boolean floatCompoundSpread_;
    private final Integer floatLookbackDays_;
    private final boolean floatObservationShift_;
    private final int floatLockoutDays_;
    private final RateAveraging floatAveragingMethod_;
    private final Boolean useIndexedCoupons_;
    private final StubIndexSelection floatStubIndexSelection_;

    private double fairFixedRate_ = Double.NaN;
    private double fairSpread_ = Double.NaN;

    /** Official constructor with the default optional floating-leg arguments. */
    public ConstNotionalCrossCurrencyFixedVsFloatingSwap(
            Swap.Type type, double fixedNominal, Currency fixedCurrency,
            Schedule fixedSchedule, double fixedRate, DayCounter fixedDayCount,
            BusinessDayConvention fixedPaymentBdc, int fixedPaymentLag,
            Calendar fixedPaymentCalendar, double floatNominal,
            Currency floatCurrency, Schedule floatSchedule, IborIndex floatIndex,
            double floatSpread, BusinessDayConvention floatPaymentBdc,
            int floatPaymentLag, Calendar floatPaymentCalendar) {
        this(type, fixedNominal, fixedCurrency, fixedSchedule, fixedRate,
                fixedDayCount, fixedPaymentBdc, fixedPaymentLag,
                fixedPaymentCalendar, floatNominal, floatCurrency, floatSchedule,
                floatIndex, floatSpread, floatPaymentBdc, floatPaymentLag,
                floatPaymentCalendar, false, false, null, false, 0,
                RateAveraging.Compound, null, new StubIndexSelection());
    }

    /** Official constructor. */
    public ConstNotionalCrossCurrencyFixedVsFloatingSwap(
            Swap.Type type, double fixedNominal, Currency fixedCurrency,
            Schedule fixedSchedule, double fixedRate, DayCounter fixedDayCount,
            BusinessDayConvention fixedPaymentBdc, int fixedPaymentLag,
            Calendar fixedPaymentCalendar, double floatNominal,
            Currency floatCurrency, Schedule floatSchedule, IborIndex floatIndex,
            double floatSpread, BusinessDayConvention floatPaymentBdc,
            int floatPaymentLag, Calendar floatPaymentCalendar,
            boolean telescopicValueDates, boolean floatCompoundSpread,
            Integer floatLookbackDays, boolean floatObservationShift,
            int floatLockoutDays, RateAveraging floatAveragingMethod,
            Boolean useIndexedCoupons,
            StubIndexSelection floatStubIndexSelection) {
        super(2);
        type_ = type;
        fixedNominal_ = fixedNominal;
        fixedCurrency_ = fixedCurrency;
        fixedSchedule_ = fixedSchedule;
        fixedRate_ = fixedRate;
        fixedDayCount_ = fixedDayCount;
        fixedPaymentBdc_ = fixedPaymentBdc;
        fixedPaymentLag_ = fixedPaymentLag;
        fixedPaymentCalendar_ = fixedPaymentCalendar;
        floatNominal_ = floatNominal;
        floatCurrency_ = floatCurrency;
        floatSchedule_ = floatSchedule;
        floatIndex_ = floatIndex;
        floatSpread_ = floatSpread;
        floatPaymentBdc_ = floatPaymentBdc;
        floatPaymentLag_ = floatPaymentLag;
        floatPaymentCalendar_ = floatPaymentCalendar;
        telescopicValueDates_ = telescopicValueDates;
        floatCompoundSpread_ = floatCompoundSpread;
        floatLookbackDays_ = floatLookbackDays;
        floatObservationShift_ = floatObservationShift;
        floatLockoutDays_ = floatLockoutDays;
        floatAveragingMethod_ = floatAveragingMethod;
        useIndexedCoupons_ = useIndexedCoupons;
        floatStubIndexSelection_ = floatStubIndexSelection;

        // Build the float leg
        List<CashFlow> floatLeg;
        if (floatIndex_ instanceof OvernightIndex on) {
            floatLeg = new OvernightLeg(floatSchedule_, on)
                    .withNotionals(floatNominal_)
                    .withSpreads(floatSpread_)
                    .withPaymentAdjustment(floatPaymentBdc_)
                    .withPaymentLag(floatPaymentLag_)
                    .withLookbackDays(floatLookbackDays_)
                    .withCompoundingSpreadDaily(floatCompoundSpread_)
                    .withObservationShift(floatObservationShift_)
                    .withPaymentCalendar(floatPaymentCalendar_)
                    .withLockoutDays(floatLockoutDays_)
                    .withAveragingMethod(floatAveragingMethod_)
                    .withTelescopicValueDates(telescopicValueDates_)
                    .build();
        } else {
            floatLeg = new IborLeg(floatSchedule_, floatIndex_)
                    .withNotionals(floatNominal_)
                    .withSpreads(floatSpread_)
                    .withPaymentAdjustment(floatPaymentBdc_)
                    .withPaymentLag(floatPaymentLag_)
                    .withPaymentCalendar(floatPaymentCalendar_)
                    .withIndexedCoupons(Optional.ofNullable(useIndexedCoupons_))
                    .withStubIndexSelection(floatStubIndexSelection_)
                    .leg();
        }

        // Register with each floating rate coupon
        for (CashFlow cashflow : floatLeg)
            registerWith(cashflow);

        // Build the fixed rate leg
        List<CashFlow> fixedLeg = new FixedRateLeg(fixedSchedule_)
                .withNotionals(fixedNominal_)
                .withCouponRates(fixedRate_, fixedDayCount_)
                .withPaymentAdjustment(fixedPaymentBdc_)
                .withPaymentLag(fixedPaymentLag_)
                .withPaymentCalendar(fixedPaymentCalendar_)
                .leg();

        final jquant.time.Date earliestDate = TimeUtils.min(
                CashFlows.startDate(floatLeg), CashFlows.startDate(fixedLeg));
        final jquant.time.Date maturityDate = TimeUtils.max(
                CashFlows.maturityDate(floatLeg), CashFlows.maturityDate(fixedLeg));

        // Add notional exchanges on float leg
        ConstNotionalCrossCurrencySwap.addNotionalExchangesToLeg(
                floatLeg, floatPaymentCalendar_, earliestDate, maturityDate,
                floatPaymentBdc_, floatNominal_, 0);

        // Add notional exchanges on fixed leg
        ConstNotionalCrossCurrencySwap.addNotionalExchangesToLeg(
                fixedLeg, fixedPaymentCalendar_, earliestDate, maturityDate,
                fixedPaymentBdc_, fixedNominal_, 0);

        // Deriving from cross currency swap where:
        //   First leg should hold the pay flows
        //   Second leg should hold the receive flows
        payer_[0] = -1.0;
        payer_[1] = 1.0;
        switch (type_) {
            case Payer:
                legs_.set(0, fixedLeg);
                currencies_.set(0, fixedCurrency_);
                legs_.set(1, floatLeg);
                currencies_.set(1, floatCurrency_);
                break;
            case Receiver:
                legs_.set(1, fixedLeg);
                currencies_.set(1, fixedCurrency_);
                legs_.set(0, floatLeg);
                currencies_.set(0, floatCurrency_);
                break;
            default:
                QL_FAIL("Unknown cross currency fix float swap type");
        }
    }

    @Override
    public void setupArguments(PricingEngine.arguments a) {
        super.setupArguments(a);
        if (a instanceof ConstNotionalCrossCurrencyFixedVsFloatingSwap.arguments args) {
            args.fixedRate = fixedRate_;
            args.spread = floatSpread_;
        }
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);

        // Depending on the pricing engine used, we may have
        // ConstNotionalCrossCurrencyFixedVsFloatingSwap::results
        if (r instanceof ConstNotionalCrossCurrencyFixedVsFloatingSwap.results res) {
            fairFixedRate_ = res.fairFixedRate;
            fairSpread_ = res.fairSpread;
        } else {
            fairFixedRate_ = Double.NaN;
            fairSpread_ = Double.NaN;
        }

        // Calculate fair rate and spread if they are still Null here
        final double basisPoint = 1.0e-4;

        int idxFixed = type_ == Swap.Type.Payer ? 0 : 1;
        if (Double.isNaN(fairFixedRate_) && !Double.isNaN(legBPS_[idxFixed]))
            fairFixedRate_ = fixedRate_ - NPV_ / (legBPS_[idxFixed] / basisPoint);

        int idxFloat = type_ == Swap.Type.Payer ? 1 : 0;
        if (Double.isNaN(fairSpread_) && !Double.isNaN(legBPS_[idxFloat]))
            fairSpread_ = floatSpread_ - NPV_ / (legBPS_[idxFloat] / basisPoint);
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        fairFixedRate_ = Double.NaN;
        fairSpread_ = Double.NaN;
    }

    public Swap.Type type() {
        return type_;
    }

    public double fixedNominal() {
        return fixedNominal_;
    }

    public Currency fixedCurrency() {
        return fixedCurrency_;
    }

    public Schedule fixedSchedule() {
        return fixedSchedule_;
    }

    public double fixedRate() {
        return fixedRate_;
    }

    public DayCounter fixedDayCount() {
        return fixedDayCount_;
    }

    public BusinessDayConvention fixedPaymentBdc() {
        return fixedPaymentBdc_;
    }

    public int fixedPaymentLag() {
        return fixedPaymentLag_;
    }

    public Calendar fixedPaymentCalendar() {
        return fixedPaymentCalendar_;
    }

    public double floatNominal() {
        return floatNominal_;
    }

    public Currency floatCurrency() {
        return floatCurrency_;
    }

    public Schedule floatSchedule() {
        return floatSchedule_;
    }

    public StubIndexSelection floatStubIndexSelection() {
        return floatStubIndexSelection_;
    }

    public IborIndex floatIndex() {
        return floatIndex_;
    }

    public double floatSpread() {
        return floatSpread_;
    }

    public BusinessDayConvention floatPaymentBdc() {
        return floatPaymentBdc_;
    }

    public int floatPaymentLag() {
        return floatPaymentLag_;
    }

    public Calendar floatPaymentCalendar() {
        return floatPaymentCalendar_;
    }

    public boolean floatCompoundSpread() {
        return floatCompoundSpread_;
    }

    public Integer floatLookbackDays() {
        return floatLookbackDays_;
    }

    public int floatLockoutDays() {
        return floatLockoutDays_;
    }

    public RateAveraging floatAveragingMethod() {
        return floatAveragingMethod_;
    }

    public double fairRate() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairFixedRate_),
                "Fair fixed rate is not available");
        return fairFixedRate_;
    }

    public double fairSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairSpread_),
                "Fair spread is not available");
        return fairSpread_;
    }

    /** Arguments for fixed-vs-floating cross-currency swaps. */
    public static class arguments extends ConstNotionalCrossCurrencySwap.arguments {
        public double fixedRate = Double.NaN;
        public double spread = Double.NaN;

        @Override
        public void validate() {
            super.validate();
            QL_REQUIRE(!Double.isNaN(fixedRate), "Fixed rate cannot be null");
            QL_REQUIRE(!Double.isNaN(spread), "Spread cannot be null");
        }
    }

    /** Results for fixed-vs-floating cross-currency swaps. */
    public static class results extends ConstNotionalCrossCurrencySwap.results {
        public double fairFixedRate = Double.NaN;
        public double fairSpread = Double.NaN;

        @Override
        public void reset() {
            super.reset();
            fairFixedRate = Double.NaN;
            fairSpread = Double.NaN;
        }
    }
}
