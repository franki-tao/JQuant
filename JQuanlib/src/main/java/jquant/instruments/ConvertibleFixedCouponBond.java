package jquant.instruments;

import jquant.Exercise;
import jquant.cashflows.FixedRateLeg;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Convertible fixed-coupon bond.
 *
 * <p>Port of {@code ConvertibleFixedCouponBond} from
 * {@code ql/instruments/bonds/convertiblebonds.cpp}. The notional is forcibly
 * set to 100, as official.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/convertiblebonds.cpp
 */
public class ConvertibleFixedCouponBond extends ConvertibleBond {

    /** Official default empty {@code Calendar()}, used as a placeholder. */
    private static final Calendar EMPTY_CALENDAR = new Calendar() {
    };

    public ConvertibleFixedCouponBond(Exercise exercise,
                                      double conversionRatio,
                                      List<Callability> callability,
                                      Date issueDate,
                                      int settlementDays,
                                      double[] coupons,
                                      DayCounter dayCounter,
                                      Schedule schedule,
                                      double redemption) {
        this(exercise, conversionRatio, callability, issueDate, settlementDays,
                coupons, dayCounter, schedule, redemption,
                new Period(), EMPTY_CALENDAR, BusinessDayConvention.UNADJUSTED,
                false);
    }

    public ConvertibleFixedCouponBond(Exercise exercise,
                                      double conversionRatio,
                                      List<Callability> callability,
                                      Date issueDate,
                                      int settlementDays,
                                      double[] coupons,
                                      DayCounter dayCounter,
                                      Schedule schedule,
                                      double redemption,
                                      Period exCouponPeriod,
                                      Calendar exCouponCalendar,
                                      BusinessDayConvention exCouponConvention,
                                      boolean exCouponEndOfMonth) {
        super(exercise, conversionRatio, callability, issueDate,
                settlementDays, schedule, redemption);

        List<Double> rates = new ArrayList<>(coupons.length);
        for (double coupon : coupons)
            rates.add(coupon);

        FixedRateLeg leg = new FixedRateLeg(schedule)
                .withNotionals(100.0)
                .withCouponRates(rates, dayCounter)
                .withPaymentAdjustment(schedule.businessDayConvention());
        if (exCouponPeriod != null
                && TimeUtils.neq(exCouponPeriod, new Period())) {
            leg.withExCouponPeriod(exCouponPeriod,
                    exCouponCalendar == null ? EMPTY_CALENDAR : exCouponCalendar,
                    exCouponConvention, exCouponEndOfMonth);
        }
        cashflows_ = new ArrayList<>(leg.leg());

        addRedemptionsToCashflows(new double[]{redemption});

        QL_REQUIRE(redemptions_.size() == 1, "multiple redemptions created");
    }
}
