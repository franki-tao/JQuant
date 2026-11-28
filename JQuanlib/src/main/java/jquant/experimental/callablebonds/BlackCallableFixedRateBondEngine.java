package jquant.experimental.callablebonds;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.Handle;
import jquant.cashflows.Duration;
import jquant.InterestRate;
import jquant.Option;
import jquant.Quote;
import jquant.cashflows.CashFlows;
import jquant.instruments.Callability;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;
import jquant.time.daycounters.Actual365Fixed;

import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Black-formula callable fixed rate bond engine.
 *
 * <p>Callable fixed rate bond Black engine. The embedded (European) option
 * follows the Black "European bond option" treatment in Hull, Fourth Edition,
 * Chapter 20.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/blackcallablebondengine.{hpp,cpp}}.
 */
public class BlackCallableFixedRateBondEngine extends CallableBond.engine {

    private final Handle<CallableBondVolatilityStructure> volatility_;
    private final Handle<YieldTermStructure> discountCurve_;

    /** Volatility is the quoted fwd yield volatility, not price vol. */
    public BlackCallableFixedRateBondEngine(final Handle<Quote> fwdYieldVol,
                                            Handle<YieldTermStructure> discountCurve) {
        volatility_ = new Handle<CallableBondVolatilityStructure>(
                new CallableBondConstantVolatility(0, new NullCalendar(),
                        fwdYieldVol, new Actual365Fixed()), true);
        discountCurve_ = discountCurve;
        registerWith(volatility_.get());
        registerWith(discountCurve_.get());
    }

    /**
     * Volatility is the quoted fwd yield volatility, not price vol.
     *
     * <p>Official has this as a second constructor taking a
     * {@code Handle<CallableBondVolatilityStructure>}; {@code Handle<Quote>}
     * and {@code Handle<CallableBondVolatilityStructure>} have the same Java
     * erasure, so the structure-taking form is exposed as a factory.
     */
    public static BlackCallableFixedRateBondEngine fromVolatilityStructure(
            Handle<CallableBondVolatilityStructure> yieldVolStructure,
            Handle<YieldTermStructure> discountCurve) {
        return new BlackCallableFixedRateBondEngine(yieldVolStructure,
                discountCurve, true);
    }

    protected BlackCallableFixedRateBondEngine(
            Handle<CallableBondVolatilityStructure> yieldVolStructure,
            Handle<YieldTermStructure> discountCurve,
            boolean ignored) {
        volatility_ = yieldVolStructure;
        discountCurve_ = discountCurve;
        registerWith(volatility_.get());
        registerWith(discountCurve_.get());
    }

    // present value of all coupons paid during the life of option
    private double spotIncome() {
        //! settle date of embedded option assumed same as that of bond
        Date settlement = arguments_.settlementDate;
        List<CashFlow> cf = arguments_.cashflows;
        Date optionMaturity = arguments_.putCallSchedule.get(0).date();

        /* the following assumes
           1. cashflows are in ascending order !
           2. income = coupons paid between settlementDate() and put/call date
        */
        double income = 0.0;
        for (int i = 0; i < cf.size() - 1; ++i) {
            if (!cf.get(i).hasOccurred(settlement, java.util.Optional.of(false))) {
                if (cf.get(i).hasOccurred(optionMaturity, java.util.Optional.of(false))) {
                    income += cf.get(i).amount()
                            * discountCurve_.currentLink().discount(cf.get(i).date());
                } else {
                    break;
                }
            }
        }
        return income / discountCurve_.currentLink().discount(settlement);
    }

    // converts the yield volatility into a forward price volatility
    private double forwardPriceVolatility() {
        Date bondMaturity = arguments_.redemptionDate;
        Date exerciseDate = arguments_.callabilityDates.get(0);
        List<CashFlow> fixedLeg = arguments_.cashflows;

        // value of bond cash flows at option maturity
        double fwdNpv = CashFlows.npv(fixedLeg,
                discountCurve_.currentLink(),
                false, exerciseDate, new Date());

        DayCounter dayCounter = arguments_.paymentDayCounter;
        Frequency frequency = arguments_.frequency;

        // adjust if zero coupon bond (see also bond.cpp)
        if (frequency == Frequency.NO_FREQUENCY || frequency == Frequency.ONCE)
            frequency = Frequency.ANNUAL;

        double fwdYtm = CashFlows.yield(fixedLeg,
                fwdNpv,
                dayCounter,
                Compounding.Compounded,
                frequency,
                false, exerciseDate, new Date(),
                1.0e-10, 100, 0.05);

        InterestRate fwdRate = new InterestRate(fwdYtm,
                dayCounter,
                Compounding.Compounded,
                frequency);

        double fwdDur = CashFlows.duration(fixedLeg,
                fwdRate,
                Duration.Type.Modified,
                false, exerciseDate, new Date());

        double cashStrike = arguments_.callabilityPrices.get(0)
                * arguments_.faceAmount / 100.0;
        dayCounter = volatility_.currentLink().dayCounter();
        Date referenceDate = volatility_.currentLink().referenceDate();
        double exerciseTime = dayCounter.yearFraction(referenceDate,
                exerciseDate);
        double maturityTime = dayCounter.yearFraction(referenceDate,
                bondMaturity);
        double yieldVol = volatility_.currentLink().volatility(exerciseTime,
                maturityTime - exerciseTime,
                cashStrike);
        return yieldVol * fwdDur * fwdYtm;
    }

    @Override
    public void calculate() {
        // validate args for Black engine
        QL_REQUIRE(arguments_.putCallSchedule.size() == 1,
                "Must have exactly one call/put date to use Black Engine");

        Date settle = arguments_.settlementDate;
        Date exerciseDate = arguments_.callabilityDates.get(0);
        QL_REQUIRE(TimeUtils.geq(exerciseDate, settle),
                "must have exercise Date >= settlement Date");

        List<CashFlow> fixedLeg = arguments_.cashflows;

        double value = CashFlows.npv(fixedLeg,
                discountCurve_.currentLink(),
                false, settle, new Date());

        double npv = CashFlows.npv(fixedLeg,
                discountCurve_.currentLink(),
                false, discountCurve_.currentLink().referenceDate(),
                new Date());

        double fwdCashPrice = (value - spotIncome())
                / discountCurve_.currentLink().discount(exerciseDate);

        double cashStrike = arguments_.callabilityPrices.get(0)
                * arguments_.faceAmount / 100.0;

        Option.Type type = arguments_.putCallSchedule.get(0).type()
                == Callability.Type.Call ? Option.Type.Call : Option.Type.Put;

        double priceVol = forwardPriceVolatility();

        double exerciseTime = volatility_.currentLink().dayCounter().yearFraction(
                volatility_.currentLink().referenceDate(), exerciseDate);

        double discount = discountCurve_.currentLink().discount(exerciseDate);
        double discountToSettlement = discount
                / discountCurve_.currentLink().discount(settle);

        double embeddedOptionValue = BlackFormula.blackFormula(type,
                cashStrike,
                fwdCashPrice,
                priceVol * Math.sqrt(exerciseTime),
                1.0, 0.0);

        if (type == Option.Type.Call) {
            results_.value = npv - embeddedOptionValue * discount;
            results_.settlementValue = value
                    - embeddedOptionValue * discountToSettlement;
        } else {
            results_.value = npv + embeddedOptionValue * discount;
            results_.settlementValue = value
                    + embeddedOptionValue * discountToSettlement;
        }
    }
}
