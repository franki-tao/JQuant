package jquant.instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Position;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.List;
import java.util.Optional;

/**
 * Forward contract on a bond.
 *
 * <ol>
 *   <li>{@code valueDate} refers to the settlement date of the bond forward
 *       contract; {@code maturityDate} is the delivery (or repurchase) date
 *       for the underlying bond, not the bond's maturity date.</li>
 *   <li>Relevant formulas:
 *     <ul>
 *       <li>{@code cleanForwardPrice = forwardValue - accruedAmount(delivery)};</li>
 *       <li>{@code forwardValue = (dirtyPrice - spotIncome) / discount(delivery)};</li>
 *       <li>{@code spotIncome = sum(CF_i * incomeDiscountCurve->discount(t_i))}
 *           over coupons between settlement and delivery.</li>
 *     </ul>
 *   </li>
 * </ol>
 *
 * <p>Port of official {@code ql/instruments/bondforward.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bondforward.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bondforward.cpp
 */
public class BondForward extends Forward {

    protected final Bond bond_;

    /** Constructor with the official default empty handles. */
    public BondForward(Date valueDate,
                       Date maturityDate,
                       Position type,
                       double strike,
                       int settlementDays,
                       DayCounter dayCounter,
                       Calendar calendar,
                       BusinessDayConvention businessDayConvention,
                       Bond bond) {
        this(valueDate, maturityDate, type, strike, settlementDays,
                dayCounter, calendar, businessDayConvention, bond,
                new Handle<>(null, false), new Handle<>(null, false));
    }

    /** Constructor with the official default empty income-discount handle. */
    public BondForward(Date valueDate,
                       Date maturityDate,
                       Position type,
                       double strike,
                       int settlementDays,
                       DayCounter dayCounter,
                       Calendar calendar,
                       BusinessDayConvention businessDayConvention,
                       Bond bond,
                       Handle<YieldTermStructure> discountCurve) {
        this(valueDate, maturityDate, type, strike, settlementDays,
                dayCounter, calendar, businessDayConvention, bond,
                discountCurve, new Handle<>(null, false));
    }

    public BondForward(Date valueDate,
                       Date maturityDate,
                       Position type,
                       double strike,
                       int settlementDays,
                       DayCounter dayCounter,
                       Calendar calendar,
                       BusinessDayConvention businessDayConvention,
                       Bond bond,
                       Handle<YieldTermStructure> discountCurve,
                       Handle<YieldTermStructure> incomeDiscountCurve) {
        super(dayCounter, calendar, businessDayConvention, settlementDays,
                new ForwardTypePayoff(type, strike), valueDate, maturityDate,
                discountCurve);
        bond_ = bond;
        incomeDiscountCurve_ = incomeDiscountCurve == null
                ? new Handle<>(null, false) : incomeDiscountCurve;
        registerWith(incomeDiscountCurve_.get());
        registerWith(bond);
    }

    //! (dirty) forward bond price
    public double forwardPrice() {
        return forwardValue();
    }

    //! (dirty) forward bond price minus accrued on bond at delivery
    public double cleanForwardPrice() {
        return forwardValue() - bond_.accruedAmount(maturityDate_);
    }

    //! NPV of bond coupons discounted using incomeDiscountCurve
    /*! Here only coupons between max(evaluation date, settlement date) and
        maturity date of the bond forward contract are considered income.
    */
    @Override
    public double spotIncome(Handle<YieldTermStructure> incomeDiscountCurve) {
        double income = 0.0;
        Date settlement = settlementDate();
        List<CashFlow> cf = bond_.cashflows();

        /*
          the following assumes
          1. cashflows are in ascending order !
          2. considers as income: all coupons paid between settlementDate()
          and contract delivery/maturity date
        */
        for (CashFlow i : cf) {
            if (!i.hasOccurred(settlement, Optional.of(false))) {
                if (i.hasOccurred(maturityDate_, Optional.of(false))) {
                    income += i.amount()
                            * incomeDiscountCurve.currentLink()
                                    .discount(i.date());
                } else {
                    break;
                }
            }
        }

        return income;
    }

    //! NPV of underlying bond
    @Override
    public double spotValue() {
        return bond_.dirtyPrice();
    }

    @Override
    protected void performCalculations() {
        underlyingSpotValue_ = spotValue();
        underlyingIncome_ = spotIncome(incomeDiscountCurve_);

        super.performCalculations();
    }
}
