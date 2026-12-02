package jquant.instruments;

import jquant.CashFlow;
import jquant.cashflows.EquityCashFlow;
import jquant.cashflows.IborLeg;
import jquant.cashflows.OvernightLeg;
import jquant.indexes.EquityIndex;
import jquant.indexes.IborIndex;
import jquant.indexes.InterestRateIndex;
import jquant.indexes.OvernightIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Equity total return swap.
 *
 * <p>It exchanges a total return of an equity index for a set of floating cash
 * flows linked to either Ibor or overnight index. With equity payment frequency
 * {@code Once}, the equity leg future value (FV) is
 * <pre>
 * FV^equity = N [ I(t, T_M) / I(T_0) - 1 ]
 * </pre>
 * where {@code N} is the swap notional, {@code I(T_0)} is the value of the
 * equity index on the start date and {@code I(t, T_M)} is the value of the
 * equity index at maturity. For periodic equity payments, the cash flow for
 * each equity period is
 * <pre>
 * C_i = N [ I(T_i) / I(T_{i-1}) - 1 ]
 * </pre>
 * where {@code T_{i-1}} and {@code T_i} are consecutive equity period
 * boundaries and {@code I(T_i)} is the equity index level at that boundary.
 * Each period uses the same fixed notional {@code N}; returns are not
 * accumulated into the notional. Each cash flow is paid on its period end date,
 * adjusted for the payment convention and delay. The floating leg payments are
 * linked to either an Ibor or an overnight index. In case of an overnight index
 * the interest rate fixings are compounded over the accrual period.
 *
 * <p>Port of official {@code ql/instruments/equitytotalreturnswap.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/equitytotalreturnswap.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/equitytotalreturnswap.cpp
 */
public class EquityTotalReturnSwap extends Swap {

    private final EquityIndex equityIndex_;
    private final InterestRateIndex interestRateIndex_;
    private final Type type_;
    private final double nominal_;
    private final Schedule schedule_;
    private final DayCounter dayCounter_;
    private final double margin_;
    private final double gearing_;
    private final Calendar paymentCalendar_;
    private final BusinessDayConvention paymentConvention_;
    private final int paymentDelay_;
    private final Frequency equityPaymentFrequency_;

    private EquityTotalReturnSwap(EquityIndex equityIndex,
                                  InterestRateIndex interestRateIndex,
                                  Type type,
                                  double nominal,
                                  Schedule schedule,
                                  DayCounter dayCounter,
                                  double margin,
                                  double gearing,
                                  Calendar paymentCalendar,
                                  BusinessDayConvention paymentConvention,
                                  int paymentDelay,
                                  Frequency equityPaymentFrequency) {
        super(2);
        equityIndex_ = equityIndex;
        interestRateIndex_ = interestRateIndex;
        type_ = type;
        nominal_ = nominal;
        schedule_ = schedule.copy();
        dayCounter_ = dayCounter;
        margin_ = margin;
        gearing_ = gearing;
        paymentCalendar_ = paymentCalendar != null ? paymentCalendar
                : new Calendar() { };
        paymentConvention_ = paymentConvention;
        paymentDelay_ = paymentDelay;
        equityPaymentFrequency_ = equityPaymentFrequency;

        QL_REQUIRE(!(nominal_ < 0.0), "Nominal cannot be negative");

        legs_.set(0, createEquityLeg(schedule_, equityIndex_, nominal_,
                equityPaymentFrequency_, paymentCalendar_, paymentConvention_,
                paymentDelay_));
        for (CashFlow cashFlow : legs_.get(0))
            registerWith(cashFlow);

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
                QL_FAIL("unknown equity total return swap type");
        }
    }

    //! Construct a swap with Ibor funding.
    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 IborIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar,
                                 BusinessDayConvention paymentConvention,
                                 int paymentDelay,
                                 Frequency equityPaymentFrequency) {
        this(equityIndex, interestRateIndex, type, nominal, schedule,
                dayCounter, margin, gearing, paymentCalendar, paymentConvention,
                paymentDelay, equityPaymentFrequency);
        legs_.set(1, createInterestLegIbor(schedule_, interestRateIndex,
                nominal_, dayCounter_, margin_, gearing_, paymentCalendar_,
                paymentConvention_, paymentDelay_));
        for (CashFlow cashFlow : legs_.get(1))
            registerWith(cashFlow);
    }

    //! Construct a swap with Ibor funding; equity payments default to Once.
    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 IborIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar,
                                 BusinessDayConvention paymentConvention,
                                 int paymentDelay) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, paymentCalendar, paymentConvention,
                paymentDelay, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 IborIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar,
                                 BusinessDayConvention paymentConvention) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, paymentCalendar, paymentConvention,
                0, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 IborIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, paymentCalendar,
                BusinessDayConvention.UNADJUSTED, 0, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 IborIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, new Calendar() { },
                BusinessDayConvention.UNADJUSTED, 0, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 IborIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, 1.0, new Calendar() { },
                BusinessDayConvention.UNADJUSTED, 0, Frequency.ONCE);
    }

    //! Construct a swap with overnight funding.
    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 OvernightIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar,
                                 BusinessDayConvention paymentConvention,
                                 int paymentDelay,
                                 Frequency equityPaymentFrequency) {
        this(equityIndex, interestRateIndex, type, nominal, schedule,
                dayCounter, margin, gearing, paymentCalendar, paymentConvention,
                paymentDelay, equityPaymentFrequency);
        legs_.set(1, createInterestLegOvernight(schedule_, interestRateIndex,
                nominal_, dayCounter_, margin_, gearing_, paymentCalendar_,
                paymentConvention_, paymentDelay_));
        for (CashFlow cashFlow : legs_.get(1))
            registerWith(cashFlow);
    }

    //! Construct a swap with overnight funding; equity payments default to Once.
    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 OvernightIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar,
                                 BusinessDayConvention paymentConvention,
                                 int paymentDelay) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, paymentCalendar, paymentConvention,
                paymentDelay, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 OvernightIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar,
                                 BusinessDayConvention paymentConvention) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, paymentCalendar, paymentConvention,
                0, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 OvernightIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing,
                                 Calendar paymentCalendar) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, paymentCalendar,
                BusinessDayConvention.UNADJUSTED, 0, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 OvernightIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin,
                                 double gearing) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, gearing, new Calendar() { },
                BusinessDayConvention.UNADJUSTED, 0, Frequency.ONCE);
    }

    public EquityTotalReturnSwap(Type type,
                                 double nominal,
                                 Schedule schedule,
                                 EquityIndex equityIndex,
                                 OvernightIndex interestRateIndex,
                                 DayCounter dayCounter,
                                 double margin) {
        this(type, nominal, schedule, equityIndex, interestRateIndex,
                dayCounter, margin, 1.0, new Calendar() { },
                BusinessDayConvention.UNADJUSTED, 0, Frequency.ONCE);
    }

    //! \name Inspectors
    //@{
    public Type type() {
        return type_;
    }

    //! Frequency of equity settlements; Once denotes payment at maturity.
    public Frequency equityPaymentFrequency() {
        return equityPaymentFrequency_;
    }

    public double nominal() {
        return nominal_;
    }

    public EquityIndex equityIndex() {
        return equityIndex_;
    }

    public InterestRateIndex interestRateIndex() {
        return interestRateIndex_;
    }

    public Schedule schedule() {
        return schedule_;
    }

    public DayCounter dayCounter() {
        return dayCounter_;
    }

    public double margin() {
        return margin_;
    }

    public double gearing() {
        return gearing_;
    }

    public Calendar paymentCalendar() {
        return paymentCalendar_;
    }

    public BusinessDayConvention paymentConvention() {
        return paymentConvention_;
    }

    public int paymentDelay() {
        return paymentDelay_;
    }

    public List<CashFlow> equityLeg() {
        return leg(0);
    }

    public List<CashFlow> interestRateLeg() {
        return leg(1);
    }

    //@}

    //! \name Results
    //@{
    public double equityLegNPV() {
        return legNPV(0);
    }

    public double interestRateLegNPV() {
        return legNPV(1);
    }

    public double fairMargin() {
        // Knowing that for the fair margin NPV = 0.0, where:
        // NPV = NPV Equity Leg + [NPV Floating Leg + margin * BPS / 10000]
        // hence,
        // fair margin = - [NPV Equity Leg + NPV Floating Leg] / BPS * 10000
        final double basisPoint = 1.0e-4;
        double interestLegBps = legBPS(1) / basisPoint;
        double exMarginInterestLegNpv =
                interestRateLegNPV() - margin() * interestLegBps;
        return -(equityLegNPV() + exMarginInterestLegNpv) / interestLegBps;
    }
    //@}

    private static List<CashFlow> createEquityLeg(
            final Schedule schedule,
            final EquityIndex equityIndex,
            double nominal,
            Frequency equityPaymentFrequency,
            final Calendar paymentCalendar,
            BusinessDayConvention paymentConvention,
            int paymentDelay) {
        QL_REQUIRE(schedule.size() >= 2,
                "Schedule must contain at least two dates");

        Calendar cal = paymentCalendar;
        if (cal.empty()) {
            QL_REQUIRE(!schedule.calendar().empty(),
                    "Calendar in schedule cannot be empty");
            cal = schedule.calendar();
        }

        final boolean endOfMonth =
                schedule.hasEndOfMonth() && schedule.endOfMonth();
        List<CashFlow> leg = new ArrayList<>();

        if (equityPaymentFrequency == Frequency.ONCE) {
            addCashFlow(leg, nominal, equityIndex, schedule.startDate(),
                    schedule.endDate(), cal, paymentConvention, paymentDelay,
                    endOfMonth);
        } else {
            QL_REQUIRE(equityPaymentFrequency != Frequency.NO_FREQUENCY
                            && equityPaymentFrequency != Frequency.OTHER_FREQUENCY,
                    "unsupported equity payment frequency: "
                            + equityPaymentFrequency);
            final Period tenor = new Period(equityPaymentFrequency);
            DateGenerationRule rule = DateGenerationRule.BACKWARD;
            if (schedule.hasRule()
                    && (schedule.rule() == DateGenerationRule.FORWARD
                    || schedule.rule() == DateGenerationRule.BACKWARD))
                rule = schedule.rule();
            final BusinessDayConvention terminationConvention =
                    schedule.hasTerminationDateBusinessDayConvention()
                            ? schedule.terminationDateBusinessDayConvention()
                            : schedule.businessDayConvention();
            final Schedule equitySchedule = new Schedule(
                    schedule.startDate(), schedule.endDate(), tenor,
                    schedule.calendar(), schedule.businessDayConvention(),
                    terminationConvention, rule, endOfMonth,
                    new Date(), new Date());
            for (int i = 1; i < equitySchedule.size(); ++i) {
                QL_REQUIRE(TimeUtils.greater(equitySchedule.date(i),
                                equitySchedule.date(i - 1)),
                        "Equity schedule dates must be strictly increasing");
                addCashFlow(leg, nominal, equityIndex,
                        equitySchedule.date(i - 1), equitySchedule.date(i),
                        cal, paymentConvention, paymentDelay, endOfMonth);
            }
        }
        return leg;
    }

    private static void addCashFlow(List<CashFlow> leg,
                                    double nominal,
                                    EquityIndex equityIndex,
                                    Date startDate,
                                    Date endDate,
                                    Calendar cal,
                                    BusinessDayConvention paymentConvention,
                                    int paymentDelay,
                                    boolean endOfMonth) {
        Date paymentDate = cal.advance(endDate, paymentDelay, TimeUnit.DAYS,
                paymentConvention, endOfMonth);
        leg.add(new EquityCashFlow(nominal, equityIndex, startDate, endDate,
                paymentDate));
    }

    private static List<CashFlow> createInterestLegIbor(
            final Schedule schedule,
            final IborIndex interestRateIndex,
            double nominal,
            final DayCounter dayCounter,
            double margin,
            double gearing,
            final Calendar paymentCalendar,
            BusinessDayConvention paymentConvention,
            int paymentDelay) {
        return new IborLeg(schedule, interestRateIndex)
                .withNotionals(nominal)
                .withPaymentDayCounter(dayCounter)
                .withSpreads(margin)
                .withGearings(gearing)
                .withPaymentCalendar(paymentCalendar)
                .withPaymentAdjustment(paymentConvention)
                .withPaymentLag(paymentDelay)
                .leg();
    }

    private static List<CashFlow> createInterestLegOvernight(
            final Schedule schedule,
            final OvernightIndex interestRateIndex,
            double nominal,
            final DayCounter dayCounter,
            double margin,
            double gearing,
            final Calendar paymentCalendar,
            BusinessDayConvention paymentConvention,
            int paymentDelay) {
        return new OvernightLeg(schedule, interestRateIndex)
                .withNotionals(nominal)
                .withPaymentDayCounter(dayCounter)
                .withSpreads(margin)
                .withGearings(gearing)
                .withPaymentCalendar(paymentCalendar)
                .withPaymentAdjustment(paymentConvention)
                .withPaymentLag(paymentDelay)
                .build();
    }
}
