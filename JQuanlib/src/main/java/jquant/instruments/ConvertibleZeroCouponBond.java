package jquant.instruments;

import jquant.Exercise;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Schedule;

import java.util.ArrayList;
import java.util.List;

/**
 * Convertible zero-coupon bond.
 *
 * <p>Port of {@code ConvertibleZeroCouponBond} from
 * {@code ql/instruments/bonds/convertiblebonds.cpp}. The notional is forcibly
 * set to 100, as official.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/convertiblebonds.cpp
 */
public class ConvertibleZeroCouponBond extends ConvertibleBond {

    public ConvertibleZeroCouponBond(Exercise exercise,
                                     double conversionRatio,
                                     List<Callability> callability,
                                     Date issueDate,
                                     int settlementDays,
                                     DayCounter dayCounter,
                                     Schedule schedule) {
        this(exercise, conversionRatio, callability, issueDate, settlementDays,
                dayCounter, schedule, 100.0);
    }

    public ConvertibleZeroCouponBond(Exercise exercise,
                                     double conversionRatio,
                                     List<Callability> callability,
                                     Date issueDate,
                                     int settlementDays,
                                     DayCounter dayCounter,
                                     Schedule schedule,
                                     double redemption) {
        super(exercise, conversionRatio, callability, issueDate,
                settlementDays, schedule, redemption);

        cashflows_ = new ArrayList<>();

        // !!! notional forcibly set to 100
        setSingleRedemption(100.0, redemption, maturityDate_);
    }
}
