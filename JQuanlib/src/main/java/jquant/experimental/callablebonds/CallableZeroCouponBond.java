package jquant.experimental.callablebonds;

import jquant.instruments.Callability;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;

import java.util.ArrayList;
import java.util.List;

/**
 * Callable/puttable zero coupon bond.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/callablebond.hpp}.
 */
public class CallableZeroCouponBond extends CallableBond {

    public CallableZeroCouponBond(int settlementDays,
                                  double faceAmount,
                                  final Calendar calendar,
                                  final Date maturityDate,
                                  final DayCounter dayCounter,
                                  BusinessDayConvention paymentConvention,
                                  double redemption,
                                  final Date issueDate,
                                  final List<Callability> putCallSchedule) {
        super(settlementDays, maturityDate, calendar, dayCounter, faceAmount,
                issueDate, putCallSchedule);

        frequency_ = Frequency.ONCE;

        Date redemptionDate = calendar_.adjust(maturityDate_, paymentConvention);
        setSingleRedemption(faceAmount, redemption, redemptionDate);
    }

    public CallableZeroCouponBond(int settlementDays,
                                  double faceAmount,
                                  final Calendar calendar,
                                  final Date maturityDate,
                                  final DayCounter dayCounter,
                                  BusinessDayConvention paymentConvention,
                                  double redemption,
                                  final Date issueDate) {
        this(settlementDays, faceAmount, calendar, maturityDate, dayCounter,
                paymentConvention, redemption, issueDate, new ArrayList<>());
    }

    public CallableZeroCouponBond(int settlementDays,
                                  double faceAmount,
                                  final Calendar calendar,
                                  final Date maturityDate,
                                  final DayCounter dayCounter,
                                  BusinessDayConvention paymentConvention,
                                  double redemption) {
        this(settlementDays, faceAmount, calendar, maturityDate, dayCounter,
                paymentConvention, redemption, new Date(), new ArrayList<>());
    }

    public CallableZeroCouponBond(int settlementDays,
                                  double faceAmount,
                                  final Calendar calendar,
                                  final Date maturityDate,
                                  final DayCounter dayCounter) {
        this(settlementDays, faceAmount, calendar, maturityDate, dayCounter,
                BusinessDayConvention.FOLLOWING, 100.0, new Date(),
                new ArrayList<>());
    }
}
