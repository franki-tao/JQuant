package jquant.instruments;

import jquant.CashFlow;
import jquant.Currency;
import jquant.PricingEngine;
import jquant.cashflows.CashFlows;
import jquant.cashflows.IborLeg;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.indexes.OvernightIndex;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Cross-currency basis swap.
 *
 * <p>The first leg holds the pay currency cashflows and the second leg holds
 * the receive currency cashflows.
 *
 * <p>Port of QuantLib
 * {@code ql/instruments/constnotionalcrosscurrencybasisswap.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/constnotionalcrosscurrencybasisswap.hpp
 */
public class ConstNotionalCrossCurrencyBasisSwap
        extends ConstNotionalCrossCurrencySwap {

    private final double payNominal_;
    private final Currency payCurrency_;
    private final Schedule paySchedule_;
    private final IborIndex payIndex_;
    private final double paySpread_;
    private final double payGearing_;

    private final double recNominal_;
    private final Currency recCurrency_;
    private final Schedule recSchedule_;
    private final IborIndex recIndex_;
    private final double recSpread_;
    private final double recGearing_;

    private final int payPaymentLag_;
    private final int recPaymentLag_;
    private final Boolean useIndexedCoupons_;
    private final boolean paymentLagOnNotionalExchanges_;
    private final StubIndexSelection payStubIndexSelection_;
    private final StubIndexSelection recStubIndexSelection_;

    // OIS only
    private final boolean payCompoundSpread_;
    private final Integer payLookbackDays_;
    private final boolean payObservationShift_;
    private final int payLockoutDays_;
    private final RateAveraging payAveragingMethod_;
    private final boolean recCompoundSpread_;
    private final Integer recLookbackDays_;
    private final boolean recObservationShift_;
    private final int recLockoutDays_;
    private final RateAveraging recAveragingMethod_;
    private final boolean telescopicValueDates_;

    private double fairPaySpread_ = Double.NaN;
    private double fairRecSpread_ = Double.NaN;

    /** Official constructor with the default optional arguments. */
    public ConstNotionalCrossCurrencyBasisSwap(
            double payNominal, Currency payCurrency, Schedule paySchedule,
            IborIndex payIndex, double paySpread, double payGearing,
            double recNominal, Currency recCurrency, Schedule recSchedule,
            IborIndex recIndex, double recSpread, double recGearing) {
        this(payNominal, payCurrency, paySchedule, payIndex, paySpread,
                payGearing, recNominal, recCurrency, recSchedule, recIndex,
                recSpread, recGearing, 0, 0, false, null, false, 0,
                RateAveraging.Compound, false, null, false, 0,
                RateAveraging.Compound, false, null, false,
                new StubIndexSelection(), new StubIndexSelection());
    }

    /** Official constructor. */
    public ConstNotionalCrossCurrencyBasisSwap(
            double payNominal, Currency payCurrency, Schedule paySchedule,
            IborIndex payIndex, double paySpread, double payGearing,
            double recNominal, Currency recCurrency, Schedule recSchedule,
            IborIndex recIndex, double recSpread, double recGearing,
            int payPaymentLag, int recPaymentLag, boolean payCompoundSpread,
            Integer payLookbackDays, boolean payObservationShift,
            int payLockoutDays, RateAveraging payAveragingMethod,
            boolean recCompoundSpread, Integer recLookbackDays,
            boolean recObservationShift, int recLockoutDays,
            RateAveraging recAveragingMethod, boolean telescopicValueDates,
            Boolean useIndexedCoupons, boolean paymentLagOnNotionalExchanges,
            StubIndexSelection payStubIndexSelection,
            StubIndexSelection recStubIndexSelection) {
        super(2);
        payNominal_ = payNominal;
        payCurrency_ = payCurrency;
        paySchedule_ = paySchedule;
        payIndex_ = payIndex;
        paySpread_ = paySpread;
        payGearing_ = payGearing;
        recNominal_ = recNominal;
        recCurrency_ = recCurrency;
        recSchedule_ = recSchedule;
        recIndex_ = recIndex;
        recSpread_ = recSpread;
        recGearing_ = recGearing;
        payPaymentLag_ = payPaymentLag;
        recPaymentLag_ = recPaymentLag;
        useIndexedCoupons_ = useIndexedCoupons;
        paymentLagOnNotionalExchanges_ = paymentLagOnNotionalExchanges;
        payStubIndexSelection_ = payStubIndexSelection;
        recStubIndexSelection_ = recStubIndexSelection;
        payCompoundSpread_ = payCompoundSpread;
        payLookbackDays_ = payLookbackDays;
        payObservationShift_ = payObservationShift;
        payLockoutDays_ = payLockoutDays;
        payAveragingMethod_ = payAveragingMethod;
        recCompoundSpread_ = recCompoundSpread;
        recLookbackDays_ = recLookbackDays;
        recObservationShift_ = recObservationShift;
        recLockoutDays_ = recLockoutDays;
        recAveragingMethod_ = recAveragingMethod;
        telescopicValueDates_ = telescopicValueDates;
        registerWith(payIndex_);
        registerWith(recIndex_);
        initialize();
    }

    private void initialize() {
        // Pay leg
        if (payIndex_ instanceof OvernightIndex on) {
            // ON leg
            legs_.set(0, new OvernightLeg(paySchedule_, on)
                    .withNotionals(payNominal_)
                    .withSpreads(paySpread_)
                    .withGearings(payGearing_)
                    .withPaymentLag(payPaymentLag_)
                    .withCompoundingSpreadDaily(payCompoundSpread_)
                    .withLookbackDays(payLookbackDays_)
                    .withObservationShift(payObservationShift_)
                    .withLockoutDays(payLockoutDays_)
                    .withAveragingMethod(payAveragingMethod_)
                    .withTelescopicValueDates(telescopicValueDates_)
                    .build());
        } else {
            // Ibor leg
            legs_.set(0, new IborLeg(paySchedule_, payIndex_)
                    .withNotionals(payNominal_)
                    .withSpreads(paySpread_)
                    .withGearings(payGearing_)
                    .withPaymentLag(payPaymentLag_)
                    .withIndexedCoupons(Optional.ofNullable(useIndexedCoupons_))
                    .withStubIndexSelection(payStubIndexSelection_)
                    .leg());
        }
        payer_[0] = -1.0;
        currencies_.set(0, payCurrency_);

        // Receive leg
        if (recIndex_ instanceof OvernightIndex on) {
            // ON leg
            legs_.set(1, new OvernightLeg(recSchedule_, on)
                    .withNotionals(recNominal_)
                    .withSpreads(recSpread_)
                    .withGearings(recGearing_)
                    .withPaymentLag(recPaymentLag_)
                    .withCompoundingSpreadDaily(recCompoundSpread_)
                    .withLookbackDays(recLookbackDays_)
                    .withObservationShift(recObservationShift_)
                    .withLockoutDays(recLockoutDays_)
                    .withAveragingMethod(recAveragingMethod_)
                    .withTelescopicValueDates(telescopicValueDates_)
                    .build());
        } else {
            // Ibor leg
            legs_.set(1, new IborLeg(recSchedule_, recIndex_)
                    .withNotionals(recNominal_)
                    .withSpreads(recSpread_)
                    .withGearings(recGearing_)
                    .withPaymentLag(recPaymentLag_)
                    .withIndexedCoupons(Optional.ofNullable(useIndexedCoupons_))
                    .withStubIndexSelection(recStubIndexSelection_)
                    .leg());
        }
        payer_[1] = +1.0;
        currencies_.set(1, recCurrency_);

        final jquant.time.Date earliestDate = TimeUtils.min(
                CashFlows.startDate(legs_.get(0)),
                CashFlows.startDate(legs_.get(1)));
        final jquant.time.Date maturityDate = TimeUtils.max(
                CashFlows.maturityDate(legs_.get(0)),
                CashFlows.maturityDate(legs_.get(1)));

        // Add notional exchanges on payLeg
        ConstNotionalCrossCurrencySwap.addNotionalExchangesToLeg(
                legs_.get(0), paySchedule_.calendar(), earliestDate,
                maturityDate, paySchedule_.businessDayConvention(),
                payNominal_, paymentLagOnNotionalExchanges_ ? payPaymentLag_ : 0);

        // Add notional exchanges on recLeg
        ConstNotionalCrossCurrencySwap.addNotionalExchangesToLeg(
                legs_.get(1), recSchedule_.calendar(), earliestDate,
                maturityDate, recSchedule_.businessDayConvention(),
                recNominal_, paymentLagOnNotionalExchanges_ ? recPaymentLag_ : 0);

        // Register the instrument with all cashflows on each leg.
        for (int legNo = 0; legNo < 2; legNo++) {
            for (CashFlow cashflow : legs_.get(legNo))
                registerWith(cashflow);
        }
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        super.setupArguments(args);

        // Returns here if e.g. args is ConstNotionalCrossCurrencySwap::arguments
        // which is the case if the pricing engine is a
        // ConstNotionalCrossCurrencySwap::engine.
        if (!(args instanceof ConstNotionalCrossCurrencyBasisSwap.arguments arguments))
            return;

        arguments.paySpread = paySpread_;
        arguments.recSpread = recSpread_;
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);

        if (r instanceof ConstNotionalCrossCurrencyBasisSwap.results results) {
            fairPaySpread_ = results.fairPaySpread;
            fairRecSpread_ = results.fairRecSpread;
        } else {
            fairPaySpread_ = Double.NaN;
            fairRecSpread_ = Double.NaN;
        }

        /* Calculate the fair pay and receive spreads if they are null */
        final double basisPoint = 1.0e-4;
        if (Double.isNaN(fairPaySpread_) && !Double.isNaN(legBPS_[0]))
            fairPaySpread_ = paySpread_ - NPV_ / (legBPS_[0] / basisPoint);
        if (Double.isNaN(fairRecSpread_) && !Double.isNaN(legBPS_[1]))
            fairRecSpread_ = recSpread_ - NPV_ / (legBPS_[1] / basisPoint);
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        fairPaySpread_ = Double.NaN;
        fairRecSpread_ = Double.NaN;
    }

    public double payNominal() {
        return payNominal_;
    }

    public Currency payCurrency() {
        return payCurrency_;
    }

    public Schedule paySchedule() {
        return paySchedule_;
    }

    public IborIndex payIndex() {
        return payIndex_;
    }

    public double paySpread() {
        return paySpread_;
    }

    public double payGearing() {
        return payGearing_;
    }

    public double recNominal() {
        return recNominal_;
    }

    public Currency recCurrency() {
        return recCurrency_;
    }

    public Schedule recSchedule() {
        return recSchedule_;
    }

    public IborIndex recIndex() {
        return recIndex_;
    }

    public double recSpread() {
        return recSpread_;
    }

    public double recGearing() {
        return recGearing_;
    }

    public StubIndexSelection payStubIndexSelection() {
        return payStubIndexSelection_;
    }

    public StubIndexSelection recStubIndexSelection() {
        return recStubIndexSelection_;
    }

    public double fairPaySpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairPaySpread_),
                "Fair pay spread is not available");
        return fairPaySpread_;
    }

    public double fairRecSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairRecSpread_),
                "Fair pay spread is not available");
        return fairRecSpread_;
    }

    /** Arguments for cross-currency basis swaps. */
    public static class arguments extends ConstNotionalCrossCurrencySwap.arguments {
        public double paySpread = Double.NaN;
        public double recSpread = Double.NaN;

        @Override
        public void validate() {
            super.validate();
            QL_REQUIRE(!Double.isNaN(paySpread), "Pay spread cannot be null");
            QL_REQUIRE(!Double.isNaN(recSpread), "Rec spread cannot be null");
        }
    }

    /** Results for cross-currency basis swaps. */
    public static class results extends ConstNotionalCrossCurrencySwap.results {
        public double fairPaySpread = Double.NaN;
        public double fairRecSpread = Double.NaN;

        @Override
        public void reset() {
            super.reset();
            fairPaySpread = Double.NaN;
            fairRecSpread = Double.NaN;
        }
    }
}
