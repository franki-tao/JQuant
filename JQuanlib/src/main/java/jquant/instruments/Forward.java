package jquant.instruments;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.Handle;
import jquant.Instrument;
import jquant.InterestRate;
import jquant.Payoff;
import jquant.Settings;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Abstract base forward class.
 *
 * <p>Derived classes must implement {@link #spotValue()} and
 * {@link #spotIncome} and set {@code underlyingSpotValue_} and
 * {@code underlyingIncome_} in their {@code performCalculations()} before
 * calling the base-class implementation.
 *
 * <p>Port of official {@code ql/instruments/forward.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/forward.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/forward.cpp
 */
public abstract class Forward extends Instrument {

    /*! derived classes must set this, typically via spotIncome() */
    protected double underlyingIncome_;
    /*! derived classes must set this, typically via spotValue() */
    protected double underlyingSpotValue_;

    protected final DayCounter dayCounter_;
    protected final Calendar calendar_;
    protected final BusinessDayConvention businessDayConvention_;
    protected final int settlementDays_;
    protected final Payoff payoff_;
    /*! valueDate = settlement date (date the fwd contract starts accruing) */
    protected final Date valueDate_;
    //! maturityDate of the forward contract or delivery date of underlying
    protected Date maturityDate_;
    protected final Handle<YieldTermStructure> discountCurve_;
    /*! must set this in derived classes, based on particular underlying */
    protected Handle<YieldTermStructure> incomeDiscountCurve_;

    /** Constructor with the official default empty discount-curve handle. */
    protected Forward(DayCounter dayCounter,
                      Calendar calendar,
                      BusinessDayConvention businessDayConvention,
                      int settlementDays,
                      Payoff payoff,
                      Date valueDate,
                      Date maturityDate) {
        this(dayCounter, calendar, businessDayConvention, settlementDays,
                payoff, valueDate, maturityDate, new Handle<>(null, false));
    }

    protected Forward(DayCounter dayCounter,
                      Calendar calendar,
                      BusinessDayConvention businessDayConvention,
                      int settlementDays,
                      Payoff payoff,
                      Date valueDate,
                      Date maturityDate,
                      Handle<YieldTermStructure> discountCurve) {
        this.dayCounter_ = dayCounter;
        this.calendar_ = calendar;
        this.businessDayConvention_ = businessDayConvention;
        this.settlementDays_ = settlementDays;
        this.payoff_ = payoff;
        // Date is mutable in Java: store owned copies of the official values.
        this.valueDate_ = valueDate == null ? new Date() : valueDate.copy();
        this.maturityDate_ = maturityDate == null
                ? new Date() : maturityDate.copy();
        this.discountCurve_ = discountCurve == null
                ? new Handle<>(null, false) : discountCurve;
        // Official Forward leaves incomeDiscountCurve_ as an empty handle;
        // derived classes set it.
        this.incomeDiscountCurve_ = new Handle<>(null, false);
        this.underlyingIncome_ = 0.0;
        this.underlyingSpotValue_ = 0.0;

        maturityDate_ = calendar_.adjust(maturityDate_,
                businessDayConvention_).copy();

        registerWith(Settings.instance.evaluationDate());
        registerWith(discountCurve_.get());
    }

    //! \name Inspectors
    //@{
    public Date settlementDate() {
        Date d = calendar_.advance(
                Settings.instance.evaluationDate().Date().copy(),
                settlementDays_, TimeUnit.DAYS);
        // Return a copy: TimeUtils.max may alias the stored value date.
        return TimeUtils.max(d, valueDate_).copy();
    }

    public Calendar calendar() {
        return calendar_;
    }

    public BusinessDayConvention businessDayConvention() {
        return businessDayConvention_;
    }

    public DayCounter dayCounter() {
        return dayCounter_;
    }

    //! term structure relevant to the contract (e.g. repo curve)
    public Handle<YieldTermStructure> discountCurve() {
        return discountCurve_;
    }

    //! term structure that discounts the underlying's income cash flows
    public Handle<YieldTermStructure> incomeDiscountCurve() {
        return incomeDiscountCurve_;
    }

    //! returns whether the instrument is still tradable.
    @Override
    public boolean isExpired() {
        // Official detail::simple_event(maturityDate_).hasOccurred(
        // settlementDate()): the reference date is the settlement date, not
        // the evaluation date.
        return CashFlow.hasOccurred(maturityDate_, settlementDate(),
                Optional.empty());
    }
    //@}

    //! returns spot value/price of an underlying financial instrument
    public abstract double spotValue();

    //! NPV of income/dividends/storage-costs etc. of underlying instrument
    public abstract double spotIncome(
            Handle<YieldTermStructure> incomeDiscountCurve);

    //! \name Calculations
    //@{
    //! forward value/price of underlying, discounting income/dividends
    /*! \note if this is a bond forward price, it must be a dirty forward
              price.
    */
    public double forwardValue() {
        calculate();
        return (underlyingSpotValue_ - underlyingIncome_)
                / discountCurve_.currentLink().discount(maturityDate_);
    }

    /*! Simple yield calculation based on underlying spot and forward values,
        taking into account underlying income.
    */
    public InterestRate impliedYield(double underlyingSpotValue,
                                     double forwardValue,
                                     Date settlementDate,
                                     Compounding compoundingConvention,
                                     DayCounter dayCounter) {
        double t = dayCounter.yearFraction(settlementDate, maturityDate_);
        double compoundingFactor = forwardValue
                / (underlyingSpotValue - spotIncome(incomeDiscountCurve_));
        return InterestRate.impliedRate(compoundingFactor, dayCounter,
                compoundingConvention, Frequency.ANNUAL, t);
    }
    //@}

    @Override
    protected void performCalculations() {
        QL_REQUIRE(!discountCurve_.empty(),
                "null term structure set to Forward");

        ForwardTypePayoff ftpayoff = (ForwardTypePayoff) payoff_;
        double fwdValue = forwardValue();
        // Official forwardValue() calls calculate(); LazyObject.calculate()
        // has already set calculated_ before performCalculations(), so the
        // nested call is a no-op and uses the values set by the derived
        // class. The recursion is kept as in the official source.
        NPV_ = ftpayoff.value(fwdValue)
                * discountCurve_.currentLink().discount(maturityDate_);
    }
}
