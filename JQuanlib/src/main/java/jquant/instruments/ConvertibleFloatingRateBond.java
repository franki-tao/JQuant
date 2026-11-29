package jquant.instruments;

import jquant.Exercise;
import jquant.cashflows.IborLeg;
import jquant.indexes.IborIndex;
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
 * Convertible floating-rate bond.
 *
 * <p>Port of {@code ConvertibleFloatingRateBond} from
 * {@code ql/instruments/bonds/convertiblebonds.cpp}. The notional is forcibly
 * set to 100, as official.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/convertiblebonds.cpp
 */
public class ConvertibleFloatingRateBond extends ConvertibleBond {

    /** Official default empty {@code Calendar()}, used as a placeholder. */
    private static final Calendar EMPTY_CALENDAR = new Calendar() {
    };

    public ConvertibleFloatingRateBond(Exercise exercise,
                                       double conversionRatio,
                                       List<Callability> callability,
                                       Date issueDate,
                                       int settlementDays,
                                       IborIndex index,
                                       int fixingDays,
                                       List<Double> spreads,
                                       DayCounter dayCounter,
                                       Schedule schedule,
                                       double redemption) {
        this(exercise, conversionRatio, callability, issueDate, settlementDays,
                index, fixingDays, spreads, dayCounter, schedule, redemption,
                new Period(), EMPTY_CALENDAR, BusinessDayConvention.UNADJUSTED,
                false);
    }

    public ConvertibleFloatingRateBond(Exercise exercise,
                                       double conversionRatio,
                                       List<Callability> callability,
                                       Date issueDate,
                                       int settlementDays,
                                       IborIndex index,
                                       int fixingDays,
                                       List<Double> spreads,
                                       DayCounter dayCounter,
                                       Schedule schedule,
                                       double redemption,
                                       Period exCouponPeriod,
                                       Calendar exCouponCalendar,
                                       BusinessDayConvention exCouponConvention,
                                       boolean exCouponEndOfMonth) {
        super(exercise, conversionRatio, callability, issueDate,
                settlementDays, schedule, redemption);

        IborLeg leg = new IborLeg(schedule, index)
                .withPaymentDayCounter(dayCounter)
                .withNotionals(100.0)
                .withPaymentAdjustment(schedule.businessDayConvention())
                .withFixingDays(fixingDays)
                .withSpreads(spreads);
        if (exCouponPeriod != null
                && TimeUtils.neq(exCouponPeriod, new Period())) {
            leg.withExCouponPeriod(exCouponPeriod,
                    exCouponCalendar == null ? EMPTY_CALENDAR : exCouponCalendar,
                    exCouponConvention, exCouponEndOfMonth);
        }
        cashflows_ = new ArrayList<>(leg.leg());

        addRedemptionsToCashflows(new double[]{redemption});

        QL_REQUIRE(redemptions_.size() == 1, "multiple redemptions created");

        registerWith(index);
    }
}
