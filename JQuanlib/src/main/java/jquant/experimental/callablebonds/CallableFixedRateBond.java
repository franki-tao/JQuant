package jquant.experimental.callablebonds;

import jquant.cashflows.FixedRateLeg;
import jquant.instruments.Callability;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.calendars.NullCalendar;

import java.util.ArrayList;
import java.util.List;

/**
 * Callable/puttable fixed rate bond.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/callablebond.hpp}.
 */
public class CallableFixedRateBond extends CallableBond {

    public CallableFixedRateBond(int settlementDays,
                                 double faceAmount,
                                 Schedule schedule,
                                 double[] coupons,
                                 final DayCounter accrualDayCounter,
                                 BusinessDayConvention paymentConvention,
                                 double redemption,
                                 final Date issueDate,
                                 final List<Callability> putCallSchedule,
                                 final Period exCouponPeriod,
                                 final Calendar exCouponCalendar,
                                 BusinessDayConvention exCouponConvention,
                                 boolean exCouponEndOfMonth) {
        super(settlementDays, schedule.dates().get(schedule.size() - 1),
                schedule.calendar(), accrualDayCounter, faceAmount, issueDate,
                putCallSchedule);

        frequency_ = schedule.hasTenor()
                ? schedule.tenor().frequency() : Frequency.NO_FREQUENCY;

        List<Double> rates = new ArrayList<>(coupons.length);
        for (double coupon : coupons)
            rates.add(coupon);

        Calendar exCalendar = exCouponCalendar == null || exCouponCalendar.empty()
                ? new NullCalendar() : exCouponCalendar;
        Period exPeriod = exCouponPeriod == null ? new Period() : exCouponPeriod;

        cashflows_ = new ArrayList<>(new FixedRateLeg(schedule)
                .withNotionals(faceAmount)
                .withCouponRates(rates, accrualDayCounter)
                .withPaymentAdjustment(paymentConvention)
                .withExCouponPeriod(exPeriod, exCalendar,
                        exCouponConvention, exCouponEndOfMonth)
                .leg());

        addRedemptionsToCashflows(new double[]{redemption});
    }

    public CallableFixedRateBond(int settlementDays,
                                 double faceAmount,
                                 Schedule schedule,
                                 double[] coupons,
                                 final DayCounter accrualDayCounter,
                                 BusinessDayConvention paymentConvention,
                                 double redemption,
                                 final Date issueDate,
                                 final List<Callability> putCallSchedule,
                                 final Period exCouponPeriod,
                                 final Calendar exCouponCalendar) {
        this(settlementDays, faceAmount, schedule, coupons, accrualDayCounter,
                paymentConvention, redemption, issueDate, putCallSchedule,
                exCouponPeriod, exCouponCalendar,
                BusinessDayConvention.UNADJUSTED, false);
    }

    public CallableFixedRateBond(int settlementDays,
                                 double faceAmount,
                                 Schedule schedule,
                                 double[] coupons,
                                 final DayCounter accrualDayCounter,
                                 BusinessDayConvention paymentConvention,
                                 double redemption,
                                 final Date issueDate,
                                 final List<Callability> putCallSchedule) {
        this(settlementDays, faceAmount, schedule, coupons, accrualDayCounter,
                paymentConvention, redemption, issueDate, putCallSchedule,
                new Period(), new NullCalendar(),
                BusinessDayConvention.UNADJUSTED, false);
    }

    public CallableFixedRateBond(int settlementDays,
                                 double faceAmount,
                                 Schedule schedule,
                                 double[] coupons,
                                 final DayCounter accrualDayCounter) {
        this(settlementDays, faceAmount, schedule, coupons, accrualDayCounter,
                BusinessDayConvention.FOLLOWING, 100.0, new Date(),
                new ArrayList<>());
    }
}
