package jquant.instruments;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.InterestRate;
import jquant.cashflows.CompoundingMultipleResetsPricer;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.MultipleResetsCoupon;
import jquant.cashflows.SimpleCashFlow;
import jquant.indexes.IborIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Zero-coupon interest rate swap.
 *
 * <p>Quoted in terms of a known fixed cash flow or a fixed rate; the floating
 * leg pays a single cash flow determined by compounding the periodic index
 * fixings. Only the payment date is adjusted.
 *
 * <p>Port of official {@code ql/instruments/zerocouponswap.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/zerocouponswap.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/zerocouponswap.cpp
 */
public class ZeroCouponSwap extends Swap {

    private final Type type_;
    private final double baseNominal_;
    private final IborIndex iborIndex_;
    private final Date startDate_;
    private final Date maturityDate_;
    private Date paymentDate_;

    /**
     * Official private constructor
     * {@code ZeroCouponSwap(Type, Real, const Date&, const Date&,
     * shared_ptr<IborIndex>, const Calendar&, BusinessDayConvention,
     * Natural)}: builds the floating leg, the payment date and the payer
     * signs. The public fixing constructors below add the fixed cash flow.
     */
    private ZeroCouponSwap(Type type,
                           double baseNominal,
                           Date startDate,
                           Date maturityDate,
                           IborIndex iborIndex,
                           Calendar paymentCalendar,
                           BusinessDayConvention paymentConvention,
                           int paymentDelay) {
        // Official Swap(2).
        super(2);
        type_ = type;
        baseNominal_ = baseNominal;
        iborIndex_ = iborIndex;
        // Date is mutable in Java: store owned copies of the official values.
        startDate_ = startDate == null ? new Date() : startDate.copy();
        maturityDate_ = maturityDate == null ? new Date() : maturityDate.copy();

        // Official predicate kept exactly: zero nominal is allowed.
        QL_REQUIRE(!(baseNominal < 0.0), "base nominal cannot be negative");
        QL_REQUIRE(TimeUtils.less(startDate_, maturityDate_),
                "start date (" + startDate_
                        + ") later than or equal to maturity date ("
                        + maturityDate_ + ")");

        paymentDate_ = paymentCalendar.advance(maturityDate_, paymentDelay,
                TimeUnit.DAYS, paymentConvention);

        CashFlow floatingCoupon = compoundedSubPeriodicCoupon(paymentDate_,
                startDate_, maturityDate_, baseNominal_, iborIndex_);
        legs_.get(1).add(floatingCoupon);
        // Official registers with the floating cash flow.
        registerWith(floatingCoupon);

        switch (type_) {
            case Payer:
                payer_[0] = -1.0;
                payer_[1] = +1.0;
                break;
            case Receiver:
                payer_[0] = +1.0;
                payer_[1] = -1.0;
                break;
            default:
                QL_FAIL("unknown zero coupon swap type");
        }
    }

    /** Official {@code compoundedSubPeriodicCoupon} helper. */
    private static CashFlow compoundedSubPeriodicCoupon(
            final Date paymentDate,
            final Date startDate,
            final Date maturityDate,
            double nominal,
            final IborIndex index) {
        Schedule schedule = new MakeSchedule()
                .from(startDate)
                .to(maturityDate)
                .withTenor(index.tenor())
                .withCalendar(index.fixingCalendar())
                .withConvention(index.businessDayConvention())
                .backwards()
                .endOfMonth(index.endOfMonth())
                .toSchedule();
        // Official five-argument MultipleResetsCoupon with its default
        // gearing, spreads, reference dates, day counter and ex-coupon date.
        MultipleResetsCoupon floatCpn = new MultipleResetsCoupon(paymentDate,
                nominal, schedule, index.fixingDays(), index);
        floatCpn.setPricer(new CompoundingMultipleResetsPricer());
        return floatCpn;
    }

    /** Fixed-payment constructor with the official default arguments. */
    public ZeroCouponSwap(Type type,
                          double baseNominal,
                          Date startDate,
                          Date maturityDate,
                          double fixedPayment,
                          IborIndex iborIndex,
                          Calendar paymentCalendar) {
        this(type, baseNominal, startDate, maturityDate, fixedPayment,
                iborIndex, paymentCalendar, BusinessDayConvention.FOLLOWING, 0);
    }

    /** Fixed-payment constructor with the official payment convention default. */
    public ZeroCouponSwap(Type type,
                          double baseNominal,
                          Date startDate,
                          Date maturityDate,
                          double fixedPayment,
                          IborIndex iborIndex,
                          Calendar paymentCalendar,
                          BusinessDayConvention paymentConvention) {
        this(type, baseNominal, startDate, maturityDate, fixedPayment,
                iborIndex, paymentCalendar, paymentConvention, 0);
    }

    /** Full fixed-payment constructor. */
    public ZeroCouponSwap(Type type,
                          double baseNominal,
                          Date startDate,
                          Date maturityDate,
                          double fixedPayment,
                          IborIndex iborIndex,
                          Calendar paymentCalendar,
                          BusinessDayConvention paymentConvention,
                          int paymentDelay) {
        this(type, baseNominal, startDate, maturityDate, iborIndex,
                paymentCalendar, paymentConvention, paymentDelay);
        legs_.get(0).add(new SimpleCashFlow(fixedPayment, paymentDate_));
    }

    /** Fixed-rate constructor with the official default arguments. */
    public ZeroCouponSwap(Type type,
                          double baseNominal,
                          Date startDate,
                          Date maturityDate,
                          double fixedRate,
                          DayCounter fixedDayCounter,
                          IborIndex iborIndex,
                          Calendar paymentCalendar) {
        this(type, baseNominal, startDate, maturityDate, fixedRate,
                fixedDayCounter, iborIndex, paymentCalendar,
                BusinessDayConvention.FOLLOWING, 0);
    }

    /** Fixed-rate constructor with the official payment convention default. */
    public ZeroCouponSwap(Type type,
                          double baseNominal,
                          Date startDate,
                          Date maturityDate,
                          double fixedRate,
                          DayCounter fixedDayCounter,
                          IborIndex iborIndex,
                          Calendar paymentCalendar,
                          BusinessDayConvention paymentConvention) {
        this(type, baseNominal, startDate, maturityDate, fixedRate,
                fixedDayCounter, iborIndex, paymentCalendar, paymentConvention,
                0);
    }

    /** Full fixed-rate constructor. */
    public ZeroCouponSwap(Type type,
                          double baseNominal,
                          Date startDate,
                          Date maturityDate,
                          double fixedRate,
                          DayCounter fixedDayCounter,
                          IborIndex iborIndex,
                          Calendar paymentCalendar,
                          BusinessDayConvention paymentConvention,
                          int paymentDelay) {
        this(type, baseNominal, startDate, maturityDate, iborIndex,
                paymentCalendar, paymentConvention, paymentDelay);
        InterestRate interest = new InterestRate(fixedRate, fixedDayCounter,
                Compounding.Compounded, Frequency.ANNUAL);
        legs_.get(0).add(new FixedRateCoupon(paymentDate_, baseNominal_,
                interest, startDate_, maturityDate_));
    }

    //! "payer" or "receiver" refer to the fixed leg.
    public Type type() {
        return type_;
    }

    public double baseNominal() {
        return baseNominal_;
    }

    @Override
    public Date startDate() {
        return startDate_.copy();
    }

    @Override
    public Date maturityDate() {
        return maturityDate_.copy();
    }

    public IborIndex iborIndex() {
        return iborIndex_;
    }

    //! just one cash flow in each leg
    public List<CashFlow> fixedLeg() {
        return leg(0);
    }

    //! just one cash flow in each leg
    public List<CashFlow> floatingLeg() {
        return leg(1);
    }

    public double fixedPayment() {
        return fixedLeg().get(0).amount();
    }

    public double fixedLegNPV() {
        return legNPV(0);
    }

    public double floatingLegNPV() {
        return legNPV(1);
    }

    public double fairFixedPayment() {
        // Knowing that for the fair payment NPV = 0.0, where:
        // NPV = (discount at fixed amount pay date) * (payer\receiver * fixed amount)
        //     + (discount at float amount pay date) * (-payer\receiver * float amount)
        // we have:
        // fair amount = NPV float / discount at fixed amount pay date
        // with NPV float corrected for the payer sign.
        // Official Swap::payer(1) is true when the floating leg sign is negative.
        double scaling = payer(1) ? -1.0 : 1.0;
        return floatingLegNPV() / (endDiscounts(0) * scaling);
    }

    public double fairFixedRate(DayCounter dayCounter) {
        // Given the relation between the fixed payment (N^FIX) and the fixed rate (R),
        // N^FIX = N * [(1 + R)^T - 1],
        // the compound factor C = (1 + R)^T
        // can be equivalently expressed as
        // C = N^FIX / N + 1
        double compound = fairFixedPayment() / baseNominal_ + 1.0;
        // Official InterestRate::impliedRate defaults refStart and refEnd to
        // empty dates.
        return InterestRate.impliedRate(compound, dayCounter,
                Compounding.Compounded, Frequency.ANNUAL, startDate_,
                maturityDate_, new Date(), new Date()).rate();
    }
}
