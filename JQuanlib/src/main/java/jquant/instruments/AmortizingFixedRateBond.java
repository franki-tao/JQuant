package jquant.instruments;

import jquant.cashflows.FixedRateLeg;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Amortizing fixed-rate bond.
 *
 * <p>Port of official
 * {@code ql/instruments/bonds/amortizingfixedratebond.{hpp,cpp}}, including
 * the official free functions {@link #sinkingSchedule} and
 * {@link #sinkingNotionals}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/amortizingfixedratebond.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/amortizingfixedratebond.cpp
 */
public class AmortizingFixedRateBond extends Bond {

    /** Official default empty {@code Calendar()}, used only as a placeholder. */
    private static final Calendar EMPTY_CALENDAR = new Calendar() {
    };

    protected Frequency frequency_;
    protected DayCounter dayCounter_;

    /** Constructor with all official default arguments. */
    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                BusinessDayConvention.FOLLOWING);
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, new Date());
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, issueDate, new Period());
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate,
                                   Period exCouponPeriod) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, issueDate, exCouponPeriod,
                EMPTY_CALENDAR);
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate,
                                   Period exCouponPeriod,
                                   Calendar exCouponCalendar) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, issueDate, exCouponPeriod, exCouponCalendar,
                BusinessDayConvention.UNADJUSTED);
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate,
                                   Period exCouponPeriod,
                                   Calendar exCouponCalendar,
                                   BusinessDayConvention exCouponConvention) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, issueDate, exCouponPeriod, exCouponCalendar,
                exCouponConvention, false);
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate,
                                   Period exCouponPeriod,
                                   Calendar exCouponCalendar,
                                   BusinessDayConvention exCouponConvention,
                                   boolean exCouponEndOfMonth) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, issueDate, exCouponPeriod, exCouponCalendar,
                exCouponConvention, exCouponEndOfMonth, new double[]{100.0});
    }

    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate,
                                   Period exCouponPeriod,
                                   Calendar exCouponCalendar,
                                   BusinessDayConvention exCouponConvention,
                                   boolean exCouponEndOfMonth,
                                   double[] redemptions) {
        this(settlementDays, notionals, schedule, coupons, accrualDayCounter,
                paymentConvention, issueDate, exCouponPeriod, exCouponCalendar,
                exCouponConvention, exCouponEndOfMonth, redemptions, 0);
    }

    /** Full constructor. */
    public AmortizingFixedRateBond(int settlementDays,
                                   List<Double> notionals,
                                   Schedule schedule,
                                   List<Double> coupons,
                                   DayCounter accrualDayCounter,
                                   BusinessDayConvention paymentConvention,
                                   Date issueDate,
                                   Period exCouponPeriod,
                                   Calendar exCouponCalendar,
                                   BusinessDayConvention exCouponConvention,
                                   boolean exCouponEndOfMonth,
                                   double[] redemptions,
                                   int paymentLag) {
        super(settlementDays, schedule.calendar(), issueDate);
        frequency_ = schedule.tenor().frequency();
        dayCounter_ = accrualDayCounter;

        maturityDate_ = schedule.endDate().copy();

        cashflows_ = new FixedRateLeg(schedule)
                .withNotionals(notionals)
                .withCouponRates(coupons, accrualDayCounter)
                .withPaymentAdjustment(paymentConvention)
                .withExCouponPeriod(exCouponPeriod,
                        exCouponCalendar == null ? EMPTY_CALENDAR
                                : exCouponCalendar,
                        exCouponConvention,
                        exCouponEndOfMonth)
                .withPaymentLag(paymentLag)
                .leg();

        addRedemptionsToCashflows(redemptions);

        QL_REQUIRE(!cashflows().isEmpty(), "bond with no cashflows!");
    }

    public Frequency frequency() {
        return frequency_;
    }

    public DayCounter dayCounter() {
        return dayCounter_;
    }

    //! returns a schedule for French amortization
    public static Schedule sinkingSchedule(Date startDate,
                                           Period bondLength,
                                           Frequency frequency,
                                           Calendar paymentCalendar) {
        Date maturityDate = startDate.add(bondLength);
        // Java has no direct Date-based eight-argument Schedule constructor;
        // the ten-argument form is used with empty first/next-to-last dates.
        return new Schedule(startDate, maturityDate, new Period(frequency),
                paymentCalendar, BusinessDayConvention.UNADJUSTED,
                BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());
    }

    /** Official anonymous-namespace {@code daysMinMax}. */
    private static int[] daysMinMax(Period p) {
        switch (p.units()) {
            case DAYS:
                return new int[]{p.length(), p.length()};
            case WEEKS:
                return new int[]{7 * p.length(), 7 * p.length()};
            case MONTHS:
                return new int[]{28 * p.length(), 31 * p.length()};
            case YEARS:
                return new int[]{365 * p.length(), 366 * p.length()};
            default:
                // Official prints Integer(p.units()); ordinal() maps the
                // QuantLib enum order.
                QL_FAIL("unknown time unit (" + p.units().ordinal() + ")");
        }
        return new int[]{0, 0};
    }

    /** Official anonymous-namespace {@code isSubPeriod}. */
    private static boolean isSubPeriod(Period subPeriod,
                                       Period superPeriod,
                                       int[] numSubPeriods) {
        int[] superDays = daysMinMax(superPeriod);
        int[] subDays = daysMinMax(subPeriod);

        // obtain the approximate time ratio
        double minPeriodRatio = ((double) superDays[0]) / ((double) subDays[1]);
        double maxPeriodRatio = ((double) superDays[1]) / ((double) subDays[0]);
        int lowRatio = (int) Math.floor(minPeriodRatio);
        int highRatio = (int) Math.ceil(maxPeriodRatio);

        try {
            for (int i = lowRatio; i <= highRatio; ++i) {
                Period testPeriod = TimeUtils.multiply(subPeriod, i);
                if (TimeUtils.equals(testPeriod, superPeriod)) {
                    numSubPeriods[0] = i;
                    return true;
                }
            }
        } catch (IllegalArgumentException e) {
            // Official catches QuantLib Error from Period arithmetic.
            return false;
        }

        return false;
    }

    //! returns a sequence of notionals for French amortization
    public static List<Double> sinkingNotionals(Period bondLength,
                                                Frequency sinkingFrequency,
                                                double couponRate,
                                                double initialNotional) {
        int[] numSubPeriods = new int[1];
        QL_REQUIRE(isSubPeriod(new Period(sinkingFrequency), bondLength,
                        numSubPeriods),
                "Bond frequency is incompatible with the maturity tenor");
        int nPeriods = numSubPeriods[0];

        List<Double> notionals = new ArrayList<>(nPeriods + 1);
        for (int i = 0; i <= nPeriods; ++i)
            notionals.add(0.0);
        notionals.set(0, initialNotional);
        double coupon = couponRate / (double) sinkingFrequency.getValue();
        double compoundedInterest = 1.0;
        double totalValue = Math.pow(1.0 + coupon, nPeriods);
        for (int i = 0; i < nPeriods - 1; ++i) {
            compoundedInterest *= (1.0 + coupon);
            double currentNotional;
            if (coupon < 1.0e-12) {
                currentNotional = initialNotional * (1.0 - (i + 1.0) / nPeriods);
            } else {
                currentNotional =
                        initialNotional * (compoundedInterest
                                - (compoundedInterest - 1.0)
                                / (1.0 - 1.0 / totalValue));
            }
            notionals.set(i + 1, currentNotional);
        }
        notionals.set(nPeriods, 0.0);

        return notionals;
    }
}
