package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.Protection;
import jquant.instruments.CreditDefaultSwap;
import jquant.pricingengines.credit.IsdaCdsEngine;
import jquant.pricingengines.credit.MidPointCdsEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Spread-quoted CDS hazard-rate bootstrap helper.
 *
 * <p>Port of {@code SpreadCdsHelper} from
 * {@code ql/termstructures/credit/defaultprobabilityhelpers.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/defaultprobabilityhelpers.hpp
 */
public class SpreadCdsHelper extends CdsHelper {

    public SpreadCdsHelper(double runningSpread,
                           Period tenor,
                           int settlementDays,
                           Calendar calendar,
                           Frequency frequency,
                           BusinessDayConvention paymentConvention,
                           DateGenerationRule rule,
                           DayCounter dayCounter,
                           double recoveryRate,
                           Handle<YieldTermStructure> discountCurve) {
        this(runningSpread, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, true, true, new Date(), new DayCounter(), true,
                CreditDefaultSwap.PricingModel.Midpoint, new Date());
    }

    public SpreadCdsHelper(Handle<Quote> runningSpread,
                           Period tenor,
                           int settlementDays,
                           Calendar calendar,
                           Frequency frequency,
                           BusinessDayConvention paymentConvention,
                           DateGenerationRule rule,
                           DayCounter dayCounter,
                           double recoveryRate,
                           Handle<YieldTermStructure> discountCurve) {
        this(runningSpread, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, true, true, new Date(), new DayCounter(), true,
                CreditDefaultSwap.PricingModel.Midpoint, new Date());
    }

    public SpreadCdsHelper(double runningSpread,
                           Period tenor,
                           int settlementDays,
                           Calendar calendar,
                           Frequency frequency,
                           BusinessDayConvention paymentConvention,
                           DateGenerationRule rule,
                           DayCounter dayCounter,
                           double recoveryRate,
                           Handle<YieldTermStructure> discountCurve,
                           boolean settlesAccrual,
                           boolean paysAtDefaultTime,
                           Date startDate,
                           DayCounter lastPeriodDayCounter) {
        this(runningSpread, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, settlesAccrual, paysAtDefaultTime, startDate,
                lastPeriodDayCounter, true,
                CreditDefaultSwap.PricingModel.Midpoint, new Date());
    }

    public SpreadCdsHelper(double runningSpread,
                           Period tenor,
                           int settlementDays,
                           Calendar calendar,
                           Frequency frequency,
                           BusinessDayConvention paymentConvention,
                           DateGenerationRule rule,
                           DayCounter dayCounter,
                           double recoveryRate,
                           Handle<YieldTermStructure> discountCurve,
                           boolean settlesAccrual,
                           boolean paysAtDefaultTime,
                           Date startDate,
                           DayCounter lastPeriodDayCounter,
                           boolean rebatesAccrual,
                           CreditDefaultSwap.PricingModel model,
                           Date tradeDate) {
        super(runningSpread, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, settlesAccrual, paysAtDefaultTime, startDate,
                lastPeriodDayCounter, rebatesAccrual, model, tradeDate);
    }

    public SpreadCdsHelper(Handle<Quote> runningSpread,
                           Period tenor,
                           int settlementDays,
                           Calendar calendar,
                           Frequency frequency,
                           BusinessDayConvention paymentConvention,
                           DateGenerationRule rule,
                           DayCounter dayCounter,
                           double recoveryRate,
                           Handle<YieldTermStructure> discountCurve,
                           boolean settlesAccrual,
                           boolean paysAtDefaultTime,
                           Date startDate,
                           DayCounter lastPeriodDayCounter,
                           boolean rebatesAccrual,
                           CreditDefaultSwap.PricingModel model,
                           Date tradeDate) {
        super(runningSpread, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, settlesAccrual, paysAtDefaultTime, startDate,
                lastPeriodDayCounter, rebatesAccrual, model, tradeDate);
    }

    @Override
    public double impliedQuote() {
        swap_.recalculate();
        return swap_.fairSpread();
    }

    @Override
    protected void resetEngine() {
        swap_ = new CreditDefaultSwap(
                Protection.Side.Buyer, 100.0, 0.01, schedule_,
                paymentConvention_, dayCounter_, settlesAccrual_,
                paysAtDefaultTime_, protectionStart_, null, lastPeriodDC_,
                rebatesAccrual_, tradeDate_, 3);

        switch (model_) {
            case ISDA:
                swap_.setPricingEngine(new IsdaCdsEngine(
                        probability_, recoveryRate_, discountCurve_, null,
                        IsdaCdsEngine.NumericalFix.Taylor,
                        IsdaCdsEngine.AccrualBias.HalfDayBias,
                        IsdaCdsEngine.ForwardsInCouponPeriod.Piecewise));
                break;
            case Midpoint:
                swap_.setPricingEngine(new MidPointCdsEngine(
                        probability_, recoveryRate_, discountCurve_));
                break;
            default:
                QL_FAIL("unknown CDS pricing model: " + model_);
        }
    }
}
