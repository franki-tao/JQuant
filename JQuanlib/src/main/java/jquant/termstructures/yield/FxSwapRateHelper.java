package jquant.termstructures.yield;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Bootstraps a discount curve from FX swap forward points. The implied quote
 * is the forward point consistent with the ratio of the discount curve under
 * construction and the collateral curve:
 *
 * <pre>
 *   collRatio = coll(earliest) / coll(latest)
 *   ratio     = curve(earliest) / curve(latest)
 *   if FX base currency is the collateral currency: (ratio/collRatio - 1) * spot
 *   otherwise:                                       (collRatio/ratio - 1) * spot
 * </pre>
 *
 * <p>Only the constructors and inspectors used by the official
 * {@code testIterativeBootstrapRetries} case are ported.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/ratehelpers.cpp
 */
public class FxSwapRateHelper extends RelativeDateRateHelper {
    private final Handle<Quote> spot_;
    private final Period tenor_;
    private final int fixingDays_;
    private final Calendar cal_;
    private final BusinessDayConvention conv_;
    private final boolean eom_;
    private final boolean isFxBaseCurrencyCollateralCurrency_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private final Handle<YieldTermStructure> collHandle_;
    private final Calendar tradingCalendar_;
    private final Calendar jointCalendar_;

    public FxSwapRateHelper(Handle<Quote> fwdPoint,
                            Handle<Quote> spotFx,
                            Period tenor,
                            int fixingDays,
                            Calendar calendar,
                            BusinessDayConvention convention,
                            boolean endOfMonth,
                            boolean isFxBaseCurrencyCollateralCurrency,
                            Handle<YieldTermStructure> collateralCurve) {
        this(fwdPoint, spotFx, tenor, fixingDays, calendar, convention, endOfMonth,
                isFxBaseCurrencyCollateralCurrency, collateralCurve, null);
    }

    public FxSwapRateHelper(Handle<Quote> fwdPoint,
                            Handle<Quote> spotFx,
                            Period tenor,
                            int fixingDays,
                            Calendar calendar,
                            BusinessDayConvention convention,
                            boolean endOfMonth,
                            boolean isFxBaseCurrencyCollateralCurrency,
                            Handle<YieldTermStructure> collateralCurve,
                            Calendar tradingCalendar) {
        super(fwdPoint);
        QL_REQUIRE(spotFx != null, "null spot quote handle");
        spot_ = spotFx;
        tenor_ = tenor;
        fixingDays_ = fixingDays;
        cal_ = calendar;
        conv_ = convention;
        eom_ = endOfMonth;
        isFxBaseCurrencyCollateralCurrency_ = isFxBaseCurrencyCollateralCurrency;
        collHandle_ = collateralCurve != null ? collateralCurve : new Handle<>(null, false);
        // JQuant represents the official empty Calendar() as null.
        tradingCalendar_ = tradingCalendar;
        jointCalendar_ = tradingCalendar_ == null
                ? cal_
                : new JointCalendar(tradingCalendar_, cal_,
                        JointCalendar.Rule.JoinHolidays);
        initializeDates();
    }

    public FxSwapRateHelper(Handle<Quote> fwdPoint,
                            Handle<Quote> spotFx,
                            Date startDate,
                            Date endDate,
                            boolean isFxBaseCurrencyCollateralCurrency,
                            Handle<YieldTermStructure> collateralCurve) {
        super(fwdPoint, false);
        QL_REQUIRE(spotFx != null, "null spot quote handle");
        QL_REQUIRE(startDate != null, "null start date");
        QL_REQUIRE(endDate != null, "null end date");
        spot_ = spotFx;
        tenor_ = new Period();
        fixingDays_ = 0;
        cal_ = null;
        conv_ = BusinessDayConvention.FOLLOWING;
        eom_ = false;
        isFxBaseCurrencyCollateralCurrency_ = isFxBaseCurrencyCollateralCurrency;
        collHandle_ = collateralCurve != null ? collateralCurve : new Handle<>(null, false);
        tradingCalendar_ = null;
        jointCalendar_ = null;
        earliestDate_ = startDate.copy();
        maturityDate_ = endDate.copy();
        latestRelevantDate_ = maturityDate_;
        pillarDate_ = maturityDate_;
    }

    public double spot() {
        return spot_.getValue().value();
    }

    public Period tenor() {
        return tenor_;
    }

    public int fixingDays() {
        return fixingDays_;
    }

    public Calendar calendar() {
        return cal_;
    }

    public BusinessDayConvention businessDayConvention() {
        return conv_;
    }

    public boolean endOfMonth() {
        return eom_;
    }

    public boolean isFxBaseCurrencyCollateralCurrency() {
        return isFxBaseCurrencyCollateralCurrency_;
    }

    public Calendar tradingCalendar() {
        return tradingCalendar_;
    }

    public Calendar adjustmentCalendar() {
        return jointCalendar_;
    }

    @Override
    public List<Quote> notifications() {
        List<Quote> result = new ArrayList<>(super.notifications());
        if (!spot_.empty())
            result.add(spot_.getValue());
        return result;
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // do not set the relinkable handle as an observer -
        // force recalculation when needed
        termStructureHandle_.linkTo(termStructure, false);
        super.setTermStructure(termStructure);
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(termStructure_ != null, "term structure not set");
        QL_REQUIRE(!collHandle_.empty(), "collateral term structure not set");
        double d1 = collHandle_.currentLink().discount(earliestDate_, false);
        double d2 = collHandle_.currentLink().discount(maturityDate_, false);
        double collRatio = d1 / d2;
        d1 = termStructureHandle_.currentLink().discount(earliestDate_, false);
        d2 = termStructureHandle_.currentLink().discount(maturityDate_, false);
        double ratio = d1 / d2;
        double spot = spot_.getValue().value();
        if (isFxBaseCurrencyCollateralCurrency_)
            return (ratio / collRatio - 1.0) * spot;
        return (collRatio / ratio - 1.0) * spot;
    }

    @Override
    protected void initializeDates() {
        if (!updateDates_)
            return;
        // if the evaluation date is not a business day
        // then move to the next business day
        Date refDate = cal_.adjust(evaluationDate_);
        earliestDate_ = cal_.advance(refDate, fixingDays_, TimeUnit.DAYS);

        Date latest;
        if (tradingCalendar_ != null) {
            // check if fx trade can be settled in US, if not, adjust it
            earliestDate_ = jointCalendar_.adjust(earliestDate_);
            latest = jointCalendar_.advance(earliestDate_, tenor_, conv_, eom_);
        } else {
            latest = cal_.advance(earliestDate_, tenor_, conv_, eom_);
        }
        maturityDate_ = latest;
        latestRelevantDate_ = latest;
        pillarDate_ = latest;
    }
}
