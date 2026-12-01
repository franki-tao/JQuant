package jquant.experimental.termstructures;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.cashflows.CashFlows;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.RelativeDateRateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.List;

/**
 * Base class for cross-currency rate helpers.
 *
 * <p>Port of QuantLib
 * {@code ql/experimental/termstructures/crosscurrencyratehelpers.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/crosscurrencyratehelpers.hpp
 */
public abstract class CrossCurrencySwapRateHelperBase extends RelativeDateRateHelper {
    protected Period tenor_;
    protected int fixingDays_;
    protected Calendar calendar_;
    protected BusinessDayConvention convention_;
    protected boolean endOfMonth_;
    protected int paymentLag_;
    protected boolean paymentLagOnNotionalExchanges_;

    protected Handle<YieldTermStructure> collateralHandle_;

    protected final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();

    protected Date initialNotionalExchangeDate_ = new Date();
    protected Date finalNotionalExchangeDate_ = new Date();

    protected CrossCurrencySwapRateHelperBase(Handle<Quote> quote,
                                              Period tenor,
                                              int fixingDays,
                                              Calendar calendar,
                                              BusinessDayConvention convention,
                                              boolean endOfMonth,
                                              Handle<YieldTermStructure> collateralCurve,
                                              int paymentLag) {
        this(quote, tenor, fixingDays, calendar, convention, endOfMonth,
                collateralCurve, paymentLag, false);
    }

    protected CrossCurrencySwapRateHelperBase(Handle<Quote> quote,
                                              Period tenor,
                                              int fixingDays,
                                              Calendar calendar,
                                              BusinessDayConvention convention,
                                              boolean endOfMonth,
                                              Handle<YieldTermStructure> collateralCurve,
                                              int paymentLag,
                                              boolean paymentLagOnNotionalExchanges) {
        super(quote);
        tenor_ = tenor;
        fixingDays_ = fixingDays;
        calendar_ = calendar;
        convention_ = convention;
        endOfMonth_ = endOfMonth;
        paymentLag_ = paymentLag;
        paymentLagOnNotionalExchanges_ = paymentLagOnNotionalExchanges;
        collateralHandle_ = collateralCurve != null
                ? collateralCurve : new Handle<>(null, false);
        registerWith(collateralHandle_.get());
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // Do not set the relinkable handle as an observer - force
        // recalculation when needed.
        boolean observer = false;
        termStructureHandle_.linkTo(termStructure, observer);
        super.setTermStructure(termStructure);
    }

    /**
     * Official {@code initializeDatesFromLegs}: derives the helper dates from
     * the swap legs.
     */
    protected void initializeDatesFromLegs(List<CashFlow> firstLeg,
                                           List<CashFlow> secondLeg) {
        earliestDate_ = TimeUtils.min(CashFlows.startDate(firstLeg),
                CashFlows.startDate(secondLeg));

        maturityDate_ = TimeUtils.max(CashFlows.maturityDate(firstLeg),
                CashFlows.maturityDate(secondLeg));

        // Principal exchanges settle on the effective and maturity dates:
        // the payment lag applies only to coupons -- unless the swap's
        // convention lags the principal flows too, in which case both
        // exchanges move by the same lag as the coupons and the final
        // exchange settles together with the final coupon. advance() with
        // zero days reduces to adjust(), preserving the default behaviour.
        int exchangeLag = paymentLagOnNotionalExchanges_ ? paymentLag_ : 0;
        initialNotionalExchangeDate_ = calendar_.advance(
                earliestDate_, exchangeLag, TimeUnit.DAYS, convention_);
        finalNotionalExchangeDate_ = calendar_.advance(
                maturityDate_, exchangeLag, TimeUnit.DAYS, convention_);

        Date lastPaymentDate = TimeUtils.max(
                firstLeg.get(firstLeg.size() - 1).date(),
                secondLeg.get(secondLeg.size() - 1).date());

        latestRelevantDate_ = TimeUtils.max(maturityDate_, lastPaymentDate);
        // Official RateHelper::pillarDate() falls back to latestDate(), which
        // initializeDatesFromLegs leaves at latestRelevantDate_. JQuant records
        // the pillar explicitly.
        pillarDate_ = latestRelevantDate_;
    }

    /** Official {@code latestDate_}, which has no separate JQuant field. */
    public Date latestDate() {
        return latestRelevantDate_;
    }

    /**
     * Treat an explicitly-passed {@link Frequency#NO_FREQUENCY} the same as an
     * unset (empty) payment frequency, as the official
     * {@code normalizedPaymentFrequency} does.
     */
    protected static java.util.Optional<jquant.time.Frequency> normalizedPaymentFrequency(
            java.util.Optional<jquant.time.Frequency> frequency) {
        if (frequency == null || frequency.isEmpty())
            return java.util.Optional.empty();
        if (frequency.get() == jquant.time.Frequency.NO_FREQUENCY)
            return java.util.Optional.empty();
        return frequency;
    }
}
