package jquant.instruments;

import jquant.CashFlow;
import jquant.Instrument;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.Coupon;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.IborCoupon;
import jquant.cashflows.IborLeg;
import jquant.indexes.IborIndex;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.pricingengines.swap.TreeVanillaSwapEngine;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Schedule;
import jquant.time.TimeUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Spot fixed-vs-ibor vanilla swap. The floating coupon is
 * {@code nominal * (forecastFixing + spread) * yearFraction}. As in
 * {@code IborCoupon}, the fixing is forecast over the coupon's estimation
 * period: at-par coupons end at the accrual end, indexed coupons at the index
 * maturity. It is not the quoted fair rate.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/vanillaswap.cpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/test-suite/swap.cpp
 */
public class VanillaSwap extends Instrument implements FixedVsFloatingSwap {
    public enum Type { Payer, Receiver }

    private final Type type_;
    private final double nominal_;
    private final Schedule fixedSchedule_;
    private final double fixedRate_;
    private final DayCounter fixedDayCount_;
    private final Schedule floatSchedule_;
    private final IborIndex iborIndex_;
    private final double spread_;
    private final DayCounter floatingDayCount_;
    private final BusinessDayConvention paymentConvention_;
    private final List<CashFlow> fixedLeg_;
    private final List<CashFlow> floatingLeg_;
    private double fairRate_ = Double.NaN;
    private double fairSpread_ = Double.NaN;
    private double fixedLegNpv_ = Double.NaN;
    private double floatingLegNpv_ = Double.NaN;
    private double fixedLegBps_ = Double.NaN;
    private double floatingLegBps_ = Double.NaN;

    public VanillaSwap(Type type,
                       double nominal,
                       Schedule fixedSchedule,
                       double fixedRate,
                       DayCounter fixedDayCount,
                       Schedule floatSchedule,
                       IborIndex iborIndex,
                       double spread,
                       DayCounter floatingDayCount) {
        this(type, nominal, fixedSchedule, fixedRate, fixedDayCount, floatSchedule,
                iborIndex, spread, floatingDayCount, Optional.empty(), Optional.empty());
    }

    /**
     * Constructor matching QuantLib's {@code VanillaSwap} including the
     * optional payment convention and the per-swap indexed/at-par coupon
     * override. As in the official class, a missing payment convention means
     * the floating schedule's convention, and a missing coupon override means
     * the global {@link IborCoupon.Settings} value.
     *
     * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/vanillaswap.cpp
     */
    public VanillaSwap(Type type,
                       double nominal,
                       Schedule fixedSchedule,
                       double fixedRate,
                       DayCounter fixedDayCount,
                       Schedule floatSchedule,
                       IborIndex iborIndex,
                       double spread,
                       DayCounter floatingDayCount,
                       Optional<BusinessDayConvention> paymentConvention,
                       Optional<Boolean> useIndexedCoupons) {
        type_ = type;
        nominal_ = nominal;
        fixedSchedule_ = fixedSchedule;
        fixedRate_ = fixedRate;
        fixedDayCount_ = fixedDayCount;
        floatSchedule_ = floatSchedule;
        iborIndex_ = iborIndex;
        spread_ = spread;
        floatingDayCount_ = floatingDayCount;
        paymentConvention_ = paymentConvention != null && paymentConvention.isPresent()
                ? paymentConvention.get()
                : floatSchedule.businessDayConvention();
        // As in FixedVsFloatingSwap, the fixed leg pays on the fixed calendar
        // using the swap payment convention (the floating schedule's
        // convention when none was passed).
        fixedLeg_ = new FixedRateLeg(fixedSchedule_)
                .withNotionals(nominal_)
                .withCouponRates(fixedRate_, fixedDayCount_)
                .withPaymentAdjustment(paymentConvention_)
                .withPaymentCalendar(fixedSchedule_.calendar())
                .leg();
        // As in ql/instruments/vanillaswap.cpp, the floating leg is built by
        // IborLeg so that each coupon carries a pricer and so that the
        // useIndexedCoupons override can reach the coupon estimation.
        floatingLeg_ = new IborLeg(floatSchedule, iborIndex)
                .withNotionals(nominal)
                .withPaymentDayCounter(floatingDayCount)
                .withPaymentAdjustment(paymentConvention_)
                .withPaymentCalendar(floatSchedule.calendar())
                .withSpreads(spread)
                .withIndexedCoupons(useIndexedCoupons != null
                        ? useIndexedCoupons : Optional.empty())
                .leg();
        registerWith(iborIndex_);
        for (CashFlow cashflow : fixedLeg_)
            registerWith(cashflow);
        for (CashFlow cashflow : floatingLeg_)
            registerWith(cashflow);
    }

    public Type type() {
        return type_;
    }

    /** Official {@code Swap::numberOfLegs()}: a vanilla swap has two legs. */
    public int numberOfLegs() {
        return 2;
    }

    /** Official {@code FixedVsFloatingSwap::type()} view of this swap. */
    @Override
    public Swap.Type swapType() {
        return type_ == Type.Payer ? Swap.Type.Payer : Swap.Type.Receiver;
    }

    public double fixedRate() {
        return fixedRate_;
    }

    @Override
    public double spread() {
        return spread_;
    }

    @Override
    public DayCounter fixedDayCount() {
        return fixedDayCount_;
    }

    /** Fixed leg coupons, as {@code FixedVsFloatingSwap::fixedLeg()} in QuantLib. */
    @Override
    public List<CashFlow> fixedLeg() {
        return List.copyOf(fixedLeg_);
    }

    public double nominal() {
        return nominal_;
    }

    @Override
    public IborIndex iborIndex() {
        return iborIndex_;
    }

    @Override
    public DayCounter floatingDayCount() {
        return floatingDayCount_;
    }

    @Override
    public BusinessDayConvention paymentConvention() {
        return paymentConvention_;
    }

    @Override
    public Schedule fixedSchedule() {
        return fixedSchedule_;
    }

    @Override
    public Schedule floatingSchedule() {
        return floatSchedule_;
    }

    public Date startDate() {
        return fixedSchedule_.startDate();
    }

    public Date maturityDate() {
        return fixedSchedule_.endDate();
    }

    /** Floating leg coupons, as {@code VanillaSwap::floatingLeg()} in QuantLib. */
    public List<CashFlow> floatingLeg() {
        return List.copyOf(floatingLeg_);
    }

    /**
     * End of the estimation period of the last floating coupon, mirroring
     * {@code IborCoupon::fixingEndDate()}. This can fall after the fixed
     * maturity when the ibor date is rolled and the fixed leg is not.
     */
    public Date lastFloatingFixingEnd() {
        return ((IborCoupon) floatingLeg_.get(floatingLeg_.size() - 1)).fixingEndDate();
    }

    /**
     * Mirrors {@code Swap::deepUpdate()}: clears the cached amounts of the
     * floating coupons so that their forecast uses the current curve.
     */
    public void deepUpdate() {
        for (CashFlow cashflow : floatingLeg_)
            cashflow.update();
        calculated_ = false;
    }

    public double fairRate() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairRate_), "result not available");
        return fairRate_;
    }

    public double fairSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairSpread_), "result not available");
        return fairSpread_;
    }

    public double fixedLegNPV() {
        calculate();
        return fixedLegNpv_;
    }

    public double floatingLegNPV() {
        calculate();
        return floatingLegNpv_;
    }

    public double fixedLegBPS() {
        calculate();
        return fixedLegBps_;
    }

    public double floatingLegBPS() {
        calculate();
        return floatingLegBps_;
    }

    /** Official {@code Swap::legBPS(Size)}: leg 0 is fixed, leg 1 floating. */
    public double legBPS(int j) {
        calculate();
        QL_REQUIRE(j == 0 || j == 1, "leg index out of range");
        double bps = j == 0 ? fixedLegBps_ : floatingLegBps_;
        QL_REQUIRE(!Double.isNaN(bps), "result not available");
        return bps;
    }

    /**
     * Official {@code Swap::isExpired()}: the swap is expired when every
     * cash flow on both legs has occurred, as seen from the current settings
     * evaluation date.
     */
    @Override
    public boolean isExpired() {
        Date today = new Date();
        for (CashFlow cashflow : fixedLeg_) {
            if (!cashflow.hasOccurred(today, Optional.empty()))
                return false;
        }
        for (CashFlow cashflow : floatingLeg_) {
            if (!cashflow.hasOccurred(today, Optional.empty()))
                return false;
        }
        return true;
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        fixedLegBps_ = floatingLegBps_ = 0.0;
        fixedLegNpv_ = floatingLegNpv_ = 0.0;
        fairRate_ = Double.NaN;
        fairSpread_ = Double.NaN;
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        QL_REQUIRE(args instanceof DiscountingSwapEngine.arguments, "wrong argument type");
        DiscountingSwapEngine.arguments arguments = (DiscountingSwapEngine.arguments) args;
        arguments.fixedRate = fixedRate_;
        arguments.nominal = nominal_;
        arguments.payerSign = type_ == Type.Payer ? 1.0 : -1.0;
        arguments.fixedResetDates = new ArrayList<>();
        arguments.fixedPayDates = new ArrayList<>();
        arguments.fixedYearFractions = new ArrayList<>();
        // As in FixedVsFloatingSwap, the fixed leg pays on the fixed calendar
        // using the swap payment convention (the floating schedule's
        // convention when none was passed).
        int fixedPeriods = fixedSchedule_.size() - 1;
        for (int i = 0; i < fixedPeriods; i++) {
            Date start = fixedSchedule_.date(i);
            Date end = fixedSchedule_.date(i + 1);
            arguments.fixedResetDates.add(start);
            arguments.fixedPayDates.add(fixedSchedule_.calendar().adjust(end, paymentConvention_));
            arguments.fixedYearFractions.add(fixedDayCount_.yearFraction(start, end, new Date(), new Date()));
        }
        arguments.floatingLeg = new ArrayList<>(floatingLeg_);
        arguments.floatingNominalAccruals = new ArrayList<>();
        // Make sure each coupon reads the current curve before it caches its
        // amount; the helper links its curve without observation so that
        // bootstrapping does not create a notification cycle.
        for (CashFlow cashflow : floatingLeg_) {
            cashflow.update();
            Coupon coupon = (Coupon) cashflow;
            arguments.floatingNominalAccruals.add(nominal_ * coupon.accrualPeriod());
        }
        // The tree engine's discretization reads the live swap's legs; as in
        // the official VanillaSwap arguments, hand it this swap.
        if (args instanceof TreeVanillaSwapEngine.arguments)
            ((TreeVanillaSwapEngine.arguments) args).swap = this;
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);
        QL_REQUIRE(r instanceof DiscountingSwapEngine.results, "wrong result type");
        DiscountingSwapEngine.results results = (DiscountingSwapEngine.results) r;
        fairRate_ = results.fairRate;
        fixedLegNpv_ = results.fixedLegNpv;
        floatingLegNpv_ = results.floatingLegNpv;
        fixedLegBps_ = results.fixedLegBPS;
        floatingLegBps_ = results.floatingLegBPS;

        // As in FixedVsFloatingSwap::fetchResults, fall back on the leg BPS
        // when the engine leaves a fair value unavailable.  A zero BPS means
        // the result is not available: do not divide by zero.
        double basisPoint = 1.0e-4;
        if (Double.isNaN(fairRate_) && !Double.isNaN(fixedLegBps_) && fixedLegBps_ != 0.0)
            fairRate_ = fixedRate_ - NPV_ / (fixedLegBps_ / basisPoint);
        if (Double.isNaN(fairSpread_) && !Double.isNaN(floatingLegBps_) && floatingLegBps_ != 0.0)
            fairSpread_ = spread_ - NPV_ / (floatingLegBps_ / basisPoint);
    }
}
