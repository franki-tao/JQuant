package jquant.experimental.termstructures;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.Settings;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.SimpleCashFlow;
import jquant.indexes.OvernightIndex;
import jquant.instruments.Swap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.Pillar;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.RelativeDateRateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Rate helper for funding margins over a compounded overnight rate.
 *
 * <p>The underlying instrument exchanges principal at the start and end and
 * pays the overnight rate plus the quoted margin periodically. All payments,
 * including the principal exchanges, use the same payment lag.
 *
 * <p>The overnight rate is projected from an exogenous curve. The curve being
 * bootstrapped discounts all cash flows.
 *
 * <p>Port of official
 * {@code ql/experimental/termstructures/overnightindexedfundingratehelper.{hpp,cpp}}.
 *
 * <p>Official stores {@code latestDate_ = pillarDate_}; this port's
 * {@code RateHelper} has no {@code latestDate_} field, so the bootstrapper
 * uses {@link #latestRelevantDate()} (as already done by the other helpers).
 * With the default {@link Pillar.Choice#LastRelevantDate} used by the official
 * tests the two values coincide.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/overnightindexedfundingratehelper.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/termstructures/overnightindexedfundingratehelper.cpp
 */
public class OvernightIndexedFundingRateHelper extends RelativeDateRateHelper {

    private final Period tenor_;
    private final int settlementDays_;
    private final Date startDate_;
    private final Date endDate_;
    private final Calendar calendar_;
    private final BusinessDayConvention convention_;
    private final boolean endOfMonth_;
    private OvernightIndex overnightIndex_;
    private final Period paymentTenor_;
    private final DayCounter paymentDayCounter_;
    private final int paymentLag_;
    private final boolean telescopicValueDates_;
    private final DateGenerationRule rule_;
    private final Pillar.Choice pillarChoice_;

    private Swap swap_;
    private final RelinkableHandle<YieldTermStructure> discountRelinkableHandle_ =
            new RelinkableHandle<>();

    /** Tenor constructor with the official default optional arguments. */
    public OvernightIndexedFundingRateHelper(double margin,
                                             Period tenor,
                                             int settlementDays,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter) {
        this(new Handle<>(new SimpleQuote(margin), true), tenor, settlementDays,
                calendar, convention, endOfMonth, overnightIndex, paymentTenor,
                paymentDayCounter, 0, false);
    }

    /** Tenor constructor through {@code paymentLag} and {@code telescopicValueDates}. */
    public OvernightIndexedFundingRateHelper(double margin,
                                             Period tenor,
                                             int settlementDays,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates) {
        this(new Handle<>(new SimpleQuote(margin), true), tenor, settlementDays,
                calendar, convention, endOfMonth, overnightIndex, paymentTenor,
                paymentDayCounter, paymentLag, telescopicValueDates);
    }

    /** Full tenor constructor with the official default arguments. */
    public OvernightIndexedFundingRateHelper(double margin,
                                             Period tenor,
                                             int settlementDays,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates,
                                             DateGenerationRule rule,
                                             Pillar.Choice pillar,
                                             Date customPillarDate) {
        this(new Handle<>(new SimpleQuote(margin), true), tenor, settlementDays,
                calendar, convention, endOfMonth, overnightIndex, paymentTenor,
                paymentDayCounter, paymentLag, telescopicValueDates, rule,
                pillar, customPillarDate);
    }

    /** Tenor constructor with the official default optional arguments. */
    public OvernightIndexedFundingRateHelper(Handle<Quote> margin,
                                             Period tenor,
                                             int settlementDays,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter) {
        this(margin, tenor, settlementDays, calendar, convention, endOfMonth,
                overnightIndex, paymentTenor, paymentDayCounter, 0, false);
    }

    /** Tenor constructor through {@code paymentLag} and {@code telescopicValueDates}. */
    public OvernightIndexedFundingRateHelper(Handle<Quote> margin,
                                             Period tenor,
                                             int settlementDays,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates) {
        this(margin, tenor, settlementDays, calendar, convention, endOfMonth,
                overnightIndex, paymentTenor, paymentDayCounter, paymentLag,
                telescopicValueDates, DateGenerationRule.BACKWARD,
                Pillar.Choice.LastRelevantDate, new Date());
    }

    /** Full tenor constructor. */
    public OvernightIndexedFundingRateHelper(Handle<Quote> margin,
                                             Period tenor,
                                             int settlementDays,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates,
                                             DateGenerationRule rule,
                                             Pillar.Choice pillar,
                                             Date customPillarDate) {
        super(margin);
        tenor_ = tenor;
        settlementDays_ = settlementDays;
        startDate_ = new Date();
        endDate_ = new Date();
        calendar_ = calendar;
        convention_ = convention;
        endOfMonth_ = endOfMonth;
        paymentTenor_ = paymentTenor;
        paymentDayCounter_ = paymentDayCounter;
        paymentLag_ = paymentLag;
        telescopicValueDates_ = telescopicValueDates;
        rule_ = rule;
        pillarChoice_ = pillar;
        // Java virtual dispatch: the concrete fields are all assigned before
        // initialize() calls initializeDates().
        initialize(overnightIndex, customPillarDate);
    }

    /** Dated constructor with the official default optional arguments. */
    public OvernightIndexedFundingRateHelper(double margin,
                                             Date startDate,
                                             Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter) {
        this(new Handle<>(new SimpleQuote(margin), true), startDate, endDate,
                calendar, convention, endOfMonth, overnightIndex, paymentTenor,
                paymentDayCounter, 0, false);
    }

    /** Dated constructor through {@code paymentLag} and {@code telescopicValueDates}. */
    public OvernightIndexedFundingRateHelper(double margin,
                                             Date startDate,
                                             Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates) {
        this(new Handle<>(new SimpleQuote(margin), true), startDate, endDate,
                calendar, convention, endOfMonth, overnightIndex, paymentTenor,
                paymentDayCounter, paymentLag, telescopicValueDates);
    }

    /** Full dated constructor with the official default arguments. */
    public OvernightIndexedFundingRateHelper(double margin,
                                             Date startDate,
                                             Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates,
                                             DateGenerationRule rule,
                                             Pillar.Choice pillar,
                                             Date customPillarDate) {
        this(new Handle<>(new SimpleQuote(margin), true), startDate, endDate,
                calendar, convention, endOfMonth, overnightIndex, paymentTenor,
                paymentDayCounter, paymentLag, telescopicValueDates, rule,
                pillar, customPillarDate);
    }

    /** Dated constructor with the official default optional arguments. */
    public OvernightIndexedFundingRateHelper(Handle<Quote> margin,
                                             Date startDate,
                                             Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter) {
        this(margin, startDate, endDate, calendar, convention, endOfMonth,
                overnightIndex, paymentTenor, paymentDayCounter, 0, false);
    }

    /** Dated constructor through {@code paymentLag} and {@code telescopicValueDates}. */
    public OvernightIndexedFundingRateHelper(Handle<Quote> margin,
                                             Date startDate,
                                             Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates) {
        this(margin, startDate, endDate, calendar, convention, endOfMonth,
                overnightIndex, paymentTenor, paymentDayCounter, paymentLag,
                telescopicValueDates, DateGenerationRule.BACKWARD,
                Pillar.Choice.LastRelevantDate, new Date());
    }

    /** Full dated constructor. */
    public OvernightIndexedFundingRateHelper(Handle<Quote> margin,
                                             Date startDate,
                                             Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention,
                                             boolean endOfMonth,
                                             OvernightIndex overnightIndex,
                                             Period paymentTenor,
                                             DayCounter paymentDayCounter,
                                             int paymentLag,
                                             boolean telescopicValueDates,
                                             DateGenerationRule rule,
                                             Pillar.Choice pillar,
                                             Date customPillarDate) {
        // Official RelativeDateRateHelper(margin, false).
        super(margin, false);
        // Official Null<Natural>() for settlementDays; never read when start
        // and end dates are given.
        settlementDays_ = -1;
        tenor_ = new Period();
        startDate_ = startDate == null ? new Date() : startDate.copy();
        endDate_ = endDate == null ? new Date() : endDate.copy();
        calendar_ = calendar;
        convention_ = convention;
        endOfMonth_ = endOfMonth;
        paymentTenor_ = paymentTenor;
        paymentDayCounter_ = paymentDayCounter;
        paymentLag_ = paymentLag;
        telescopicValueDates_ = telescopicValueDates;
        rule_ = rule;
        pillarChoice_ = pillar;
        initialize(overnightIndex, customPillarDate);
    }

    private void initialize(OvernightIndex overnightIndex, Date customPillarDate) {
        QL_REQUIRE(overnightIndex != null, "null overnight index");
        QL_REQUIRE(!overnightIndex.forwardingTermStructure().empty(),
                "the overnight index must have a forwarding curve");
        QL_REQUIRE(paymentTenor_.length() > 0, "non-positive payment tenor");
        QL_REQUIRE(paymentLag_ >= 0, "negative payment lag");

        overnightIndex_ = overnightIndex;
        registerWith(overnightIndex_);

        pillarDate_ = customPillarDate == null
                ? new Date() : customPillarDate.copy();
        initializeDates();
    }

    @Override
    protected void initializeDates() {
        Date effectiveDate = startDate_;
        Date terminationDate = endDate_;
        if (TimeUtils.equals(effectiveDate, new Date())) {
            Date today = Settings.instance.evaluationDate().Date().copy();
            effectiveDate = calendar_.advance(today, settlementDays_,
                    TimeUnit.DAYS, BusinessDayConvention.FOLLOWING);
            terminationDate = effectiveDate.add(tenor_);
        }

        QL_REQUIRE(TimeUtils.less(effectiveDate, terminationDate),
                "start date must be before end date");

        Schedule schedule = new MakeSchedule()
                .from(effectiveDate)
                .to(terminationDate)
                .withTenor(paymentTenor_)
                .withCalendar(calendar_)
                .withConvention(convention_)
                .withTerminationDateConvention(convention_)
                .endOfMonth(endOfMonth_)
                .withRule(rule_)
                .toSchedule();

        List<CashFlow> overnightLeg = new OvernightLeg(schedule, overnightIndex_)
                .withNotionals(100.0)
                .withPaymentDayCounter(paymentDayCounter_)
                .withPaymentCalendar(calendar_)
                .withPaymentAdjustment(BusinessDayConvention.FOLLOWING)
                .withPaymentLag(paymentLag_)
                .withTelescopicValueDates(telescopicValueDates_)
                .withAveragingMethod(RateAveraging.Compound)
                .build();

        Date initialPaymentDate = calendar_.advance(schedule.startDate(),
                paymentLag_, TimeUnit.DAYS, BusinessDayConvention.FOLLOWING);
        Date finalPaymentDate =
                overnightLeg.get(overnightLeg.size() - 1).date();
        List<CashFlow> exchangeLeg = List.of(
                new SimpleCashFlow(100.0, initialPaymentDate),
                new SimpleCashFlow(-100.0, finalPaymentDate));

        earliestDate_ = schedule.startDate();
        maturityDate_ = schedule.endDate();

        CashFlow lastFlow = overnightLeg.get(overnightLeg.size() - 1);
        QL_REQUIRE(lastFlow instanceof OvernightIndexedCoupon,
                "expected an overnight indexed coupon");
        OvernightIndexedCoupon lastCoupon = (OvernightIndexedCoupon) lastFlow;
        Date lastFixingEndDate = overnightIndex_.maturityDate(
                overnightIndex_.valueDate(lastCoupon.fixingDate()));
        latestRelevantDate_ = TimeUtils.max(finalPaymentDate, lastFixingEndDate)
                .copy();

        switch (pillarChoice_) {
            case MaturityDate:
                pillarDate_ = maturityDate_.copy();
                break;
            case LastRelevantDate:
                pillarDate_ = latestRelevantDate_.copy();
                break;
            case CustomDate:
                QL_REQUIRE(TimeUtils.geq(pillarDate_, earliestDate_),
                        "pillar date must not be before the start date");
                QL_REQUIRE(TimeUtils.leq(pillarDate_, latestRelevantDate_),
                        "pillar date must not be after the latest relevant date");
                break;
            default:
                QL_FAIL("unknown Pillar::Choice(" + pillarChoice_ + ")");
        }

        swap_ = new Swap(overnightLeg, exchangeLeg);
        // Official DiscountingSwapEngine(discountRelinkableHandle_, true).
        // In this port the general Swap is priced by the Java counterpart of
        // that engine, DiscountingMultiLegSwapEngine.
        swap_.setPricingEngine(new DiscountingMultiLegSwapEngine(
                discountRelinkableHandle_, true, null, null));
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // Official uses a null_deleter shared_ptr and does not register the
        // relinkable handle as an observer.
        boolean observer = false;
        discountRelinkableHandle_.linkTo(termStructure, observer);
        super.setTermStructure(termStructure);
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(termStructure_ != null, "term structure not set");
        swap_.deepUpdate();
        return -(swap_.NPV() / swap_.legBPS(0)) * 1.0e-4;
    }

    public Swap swap() {
        return swap_;
    }
}
