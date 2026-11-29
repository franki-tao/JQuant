package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.instruments.CreditDefaultSwap;
import jquant.patterns.Observable;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;

import java.util.ArrayList;
import java.util.List;

/**
 * Base class for credit-default-swap bootstrap helpers.
 *
 * <p>Port of {@code CdsHelper} from
 * {@code ql/termstructures/credit/defaultprobabilityhelpers.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/defaultprobabilityhelpers.hpp
 */
public abstract class CdsHelper
        extends RelativeDateDefaultProbabilityHelper {
    protected Period tenor_;
    protected int settlementDays_;
    protected Calendar calendar_;
    protected Frequency frequency_;
    protected BusinessDayConvention paymentConvention_;
    protected DateGenerationRule rule_;
    protected DayCounter dayCounter_;
    protected double recoveryRate_;
    protected Handle<YieldTermStructure> discountCurve_;
    protected boolean settlesAccrual_;
    protected boolean paysAtDefaultTime_;
    protected DayCounter lastPeriodDC_;
    protected boolean rebatesAccrual_;
    protected CreditDefaultSwap.PricingModel model_;

    protected Schedule schedule_;
    protected CreditDefaultSwap swap_;
    protected final RelinkableHandle<DefaultProbabilityTermStructure> probability_ =
            new RelinkableHandle<>();
    //! protection effective date.
    protected Date protectionStart_;
    protected Date startDate_;
    protected Date tradeDate_;

    protected CdsHelper(Handle<Quote> quote,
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
        super(quote);
        tenor_ = tenor;
        settlementDays_ = settlementDays;
        calendar_ = calendar;
        frequency_ = frequency;
        paymentConvention_ = paymentConvention;
        rule_ = rule;
        dayCounter_ = dayCounter;
        recoveryRate_ = recoveryRate;
        discountCurve_ = discountCurve;
        settlesAccrual_ = settlesAccrual;
        paysAtDefaultTime_ = paysAtDefaultTime;
        lastPeriodDC_ = lastPeriodDayCounter;
        rebatesAccrual_ = rebatesAccrual;
        model_ = model;
        startDate_ = startDate;
        tradeDate_ = tradeDate;

        // Official calls the non-virtual CdsHelper::initializeDates() here.
        initializeBaseDates();
    }

    protected CdsHelper(double quote,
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
        this(new Handle<>(new SimpleQuote(quote), true), tenor, settlementDays,
                calendar, frequency, paymentConvention, rule, dayCounter,
                recoveryRate, discountCurve, settlesAccrual, paysAtDefaultTime,
                startDate, lastPeriodDayCounter, rebatesAccrual, model,
                tradeDate);
    }

    @Override
    public void setTermStructure(DefaultProbabilityTermStructure termStructure) {
        super.setTermStructure(termStructure);

        probability_.linkTo(termStructure, false);

        resetEngine();
    }

    @Override
    public void update() {
        super.update();
        resetEngine();
    }

    @Override
    public List<Observable> notificationObservables() {
        List<Observable> observables = new ArrayList<>(
                super.notificationObservables());
        if (discountCurve_ != null)
            observables.add(discountCurve_.get());
        return observables;
    }

    public CreditDefaultSwap swap() {
        return swap_;
    }

    protected abstract void resetEngine();

    /**
     * The schedule/dates part of the official
     * {@code CdsHelper::initializeDates()}. Kept separate so that the
     * constructor can call it without dispatching to an override before the
     * derived class is initialized.
     */
    protected final void initializeBaseDates() {
        protectionStart_ = evaluationDate_.add(settlementDays_);

        Date startDate = isNullDate(startDate_) ? protectionStart_ : startDate_;
        // Only adjust start date if rule is not CDS or CDS2015. Unsure about OldCDS.
        if (rule_ != DateGenerationRule.CDS
                && rule_ != DateGenerationRule.CDS2015) {
            startDate = calendar_.adjust(startDate, paymentConvention_);
        }

        Date endDate;
        if (rule_ == DateGenerationRule.CDS2015
                || rule_ == DateGenerationRule.CDS
                || rule_ == DateGenerationRule.OLD_CDS) {
            Date refDate = isNullDate(startDate_) ? evaluationDate_ : startDate_;
            endDate = CreditDefaultSwap.cdsMaturity(refDate, tenor_, rule_);
        } else {
            // Keep the old logic here
            Date refDate = isNullDate(startDate_)
                    ? protectionStart_ : startDate_.add(settlementDays_);
            endDate = refDate.add(tenor_);
        }

        schedule_ = new MakeSchedule()
                .from(startDate)
                .to(endDate)
                .withFrequency(frequency_)
                .withCalendar(calendar_)
                .withConvention(paymentConvention_)
                .withTerminationDateConvention(
                        BusinessDayConvention.UNADJUSTED)
                .withRule(rule_)
                .toSchedule();
        earliestDate_ = schedule_.dates().get(0);
        latestDate_ = calendar_.adjust(
                schedule_.dates().get(schedule_.dates().size() - 1),
                paymentConvention_);
        if (model_ == CreditDefaultSwap.PricingModel.ISDA)
            latestDate_ = latestDate_.add(1);
    }

    @Override
    protected void initializeDates() {
        initializeBaseDates();
    }
}
