package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.Protection;
import jquant.SavedSettings;
import jquant.Settings;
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
import jquant.time.TimeUnit;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Upfront-quoted CDS hazard-rate bootstrap helper.
 *
 * <p>The upfront must be quoted in fractional units.
 *
 * <p>Port of {@code UpfrontCdsHelper} from
 * {@code ql/termstructures/credit/defaultprobabilityhelpers.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/defaultprobabilityhelpers.hpp
 */
public class UpfrontCdsHelper extends CdsHelper {
    private int upfrontSettlementDays_;
    private Date upfrontDate_;
    private double runningSpread_;

    public UpfrontCdsHelper(double upfront,
                            double runningSpread,
                            Period tenor,
                            int settlementDays,
                            Calendar calendar,
                            Frequency frequency,
                            BusinessDayConvention paymentConvention,
                            DateGenerationRule rule,
                            DayCounter dayCounter,
                            double recoveryRate,
                            Handle<YieldTermStructure> discountCurve) {
        this(upfront, runningSpread, tenor, settlementDays, calendar,
                frequency, paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, 3, true, true, new Date(),
                new DayCounter(), true,
                CreditDefaultSwap.PricingModel.Midpoint, new Date());
    }

    public UpfrontCdsHelper(double upfront,
                            double runningSpread,
                            Period tenor,
                            int settlementDays,
                            Calendar calendar,
                            Frequency frequency,
                            BusinessDayConvention paymentConvention,
                            DateGenerationRule rule,
                            DayCounter dayCounter,
                            double recoveryRate,
                            Handle<YieldTermStructure> discountCurve,
                            int upfrontSettlementDays,
                            boolean settlesAccrual,
                            boolean paysAtDefaultTime,
                            Date startDate,
                            DayCounter lastPeriodDayCounter) {
        this(upfront, runningSpread, tenor, settlementDays, calendar,
                frequency, paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, upfrontSettlementDays, settlesAccrual,
                paysAtDefaultTime, startDate, lastPeriodDayCounter, true,
                CreditDefaultSwap.PricingModel.Midpoint, new Date());
    }

    public UpfrontCdsHelper(double upfront,
                            double runningSpread,
                            Period tenor,
                            int settlementDays,
                            Calendar calendar,
                            Frequency frequency,
                            BusinessDayConvention paymentConvention,
                            DateGenerationRule rule,
                            DayCounter dayCounter,
                            double recoveryRate,
                            Handle<YieldTermStructure> discountCurve,
                            int upfrontSettlementDays,
                            boolean settlesAccrual,
                            boolean paysAtDefaultTime,
                            Date startDate,
                            DayCounter lastPeriodDayCounter,
                            boolean rebatesAccrual,
                            CreditDefaultSwap.PricingModel model,
                            Date tradeDate) {
        super(upfront, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, settlesAccrual, paysAtDefaultTime, startDate,
                lastPeriodDayCounter, rebatesAccrual, model, tradeDate);
        upfrontSettlementDays_ = upfrontSettlementDays;
        upfrontDate_ = upfrontDate();
        runningSpread_ = runningSpread;
    }

    public UpfrontCdsHelper(Handle<Quote> upfront,
                            double runningSpread,
                            Period tenor,
                            int settlementDays,
                            Calendar calendar,
                            Frequency frequency,
                            BusinessDayConvention paymentConvention,
                            DateGenerationRule rule,
                            DayCounter dayCounter,
                            double recoveryRate,
                            Handle<YieldTermStructure> discountCurve,
                            int upfrontSettlementDays,
                            boolean settlesAccrual,
                            boolean paysAtDefaultTime,
                            Date startDate,
                            DayCounter lastPeriodDayCounter,
                            boolean rebatesAccrual,
                            CreditDefaultSwap.PricingModel model,
                            Date tradeDate) {
        super(upfront, tenor, settlementDays, calendar, frequency,
                paymentConvention, rule, dayCounter, recoveryRate,
                discountCurve, settlesAccrual, paysAtDefaultTime, startDate,
                lastPeriodDayCounter, rebatesAccrual, model, tradeDate);
        upfrontSettlementDays_ = upfrontSettlementDays;
        upfrontDate_ = upfrontDate();
        runningSpread_ = runningSpread;
    }

    private Date upfrontDate() {
        return calendar_.advance(evaluationDate_, upfrontSettlementDays_,
                TimeUnit.DAYS, paymentConvention_);
    }

    @Override
    protected void initializeDates() {
        super.initializeDates();
        upfrontDate_ = upfrontDate();
    }

    @Override
    protected void resetEngine() {
        swap_ = new CreditDefaultSwap(
                Protection.Side.Buyer, 100.0, 0.01, runningSpread_, schedule_,
                paymentConvention_, dayCounter_, settlesAccrual_,
                paysAtDefaultTime_, protectionStart_, upfrontDate_, null,
                lastPeriodDC_, rebatesAccrual_, tradeDate_, 3);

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

    @Override
    public double impliedQuote() {
        SavedSettings backup = new SavedSettings();
        try {
            Settings.instance.setIncludeTodaysCashFlows(true);
            swap_.recalculate();
            return swap_.fairUpfront();
        } finally {
            backup.restore();
        }
    }
}
