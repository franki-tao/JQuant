package jquant.instruments;

import jquant.CashFlow;
import jquant.cashflows.CPILeg;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.Schedule;

import java.util.List;

/**
 * CPI bond. If there is only one date in the schedule it is a zero bond
 * returning an inflated notional.
 *
 * <p>Port of {@code CPIBond} from
 * {@code ql/instruments/bonds/cpibond.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/cpibond.hpp
 */
public class CPIBond extends Bond {
    private final Frequency frequency_;
    private final DayCounter dayCounter_;
    private final boolean growthOnly_ = false;
    private final double baseCPI_;
    private final Period observationLag_;
    private final ZeroInflationIndex cpiIndex_;
    private final CPI.InterpolationType observationInterpolation_;

    public CPIBond(int settlementDays,
                   double faceAmount,
                   double baseCPI,
                   Period observationLag,
                   ZeroInflationIndex cpiIndex,
                   CPI.InterpolationType observationInterpolation,
                   Schedule schedule,
                   List<Double> coupons,
                   DayCounter accrualDayCounter,
                   BusinessDayConvention paymentConvention) {
        this(settlementDays, faceAmount, baseCPI, observationLag, cpiIndex,
                observationInterpolation, schedule, coupons, accrualDayCounter,
                paymentConvention, new Date(), null, new Period(), null,
                BusinessDayConvention.UNADJUSTED, false);
    }

    public CPIBond(int settlementDays,
                   double faceAmount,
                   double baseCPI,
                   Period observationLag,
                   ZeroInflationIndex cpiIndex,
                   CPI.InterpolationType observationInterpolation,
                   Schedule schedule,
                   List<Double> coupons,
                   DayCounter accrualDayCounter,
                   BusinessDayConvention paymentConvention,
                   Date issueDate,
                   Calendar paymentCalendar,
                   Period exCouponPeriod,
                   Calendar exCouponCalendar,
                   BusinessDayConvention exCouponConvention,
                   boolean exCouponEndOfMonth) {
        super(settlementDays,
                paymentCalendar == null || paymentCalendar.empty()
                        ? schedule.calendar() : paymentCalendar,
                issueDate);
        this.frequency_ = schedule.tenor().frequency();
        this.dayCounter_ = accrualDayCounter;
        this.baseCPI_ = baseCPI;
        this.observationLag_ = observationLag;
        this.cpiIndex_ = cpiIndex;
        this.observationInterpolation_ = observationInterpolation;

        maturityDate_ = schedule.endDate().copy();

        cashflows_ = new CPILeg(schedule, cpiIndex_, baseCPI_, observationLag_)
                .withNotionals(faceAmount)
                .withFixedRates(coupons)
                .withPaymentDayCounter(accrualDayCounter)
                .withPaymentAdjustment(paymentConvention)
                .withPaymentCalendar(calendar_)
                .withObservationInterpolation(observationInterpolation_)
                .withSubtractInflationNominal(growthOnly_)
                .withExCouponPeriod(exCouponPeriod == null
                                ? new Period() : exCouponPeriod,
                        exCouponCalendar, exCouponConvention,
                        exCouponEndOfMonth)
                .toLeg();

        calculateNotionalsFromCashflows();

        redemptions_.add(cashflows_.get(cashflows_.size() - 1));

        registerWith(cpiIndex_);
        for (CashFlow cashflow : cashflows_)
            registerWith(cashflow);
    }

    public Frequency frequency() {
        return frequency_;
    }

    public DayCounter dayCounter() {
        return dayCounter_;
    }

    public boolean growthOnly() {
        return growthOnly_;
    }

    public double baseCPI() {
        return baseCPI_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    public ZeroInflationIndex cpiIndex() {
        return cpiIndex_;
    }

    public CPI.InterpolationType observationInterpolation() {
        return observationInterpolation_;
    }
}
