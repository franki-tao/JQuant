package jquant.termstructures.yield;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.Settings;
import jquant.cashflows.CashflowUtil;
import jquant.cashflows.FloatingRateCouponPricer;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.RateAveraging;
import jquant.indexes.OvernightIndex;
import jquant.instruments.MakeOIS;
import jquant.instruments.OvernightIndexedSwap;
import jquant.patterns.Observable;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Rate helper for bootstrapping over overnight-indexed swap rates.
 *
 * <p>Port of QuantLib {@code ql/termstructures/yield/oisratehelper.{hpp,cpp}}.
 * Both official constructors are provided: the relative-date one (settlement
 * days + tenor) and the fixed-date one (start date + end date). The Java
 * {@code std::variant<Rate, Handle<Quote>>} parameters are exposed as
 * overloads taking either a {@code double} (wrapped in a {@link SimpleQuote})
 * or a {@link Handle}.
 *
 * <p>The swap is built through {@link MakeOIS}, with a zero fixed rate; the
 * implied quote adds the overnight-spread NPV back, exactly as the official
 * implementation does.
 */
public class OISRateHelper extends RelativeDateRateHelper {
    private int settlementDays_;
    private Period tenor_;
    private final Date startDate_ = new Date();
    private final Date endDate_ = new Date();
    private OvernightIndex overnightIndex_;

    private OvernightIndexedSwap swap_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private final RelinkableHandle<YieldTermStructure> discountRelinkableHandle_ =
            new RelinkableHandle<>();

    private final Handle<YieldTermStructure> discountHandle_;
    private final boolean telescopicValueDates_;
    private final int paymentLag_;
    private final BusinessDayConvention paymentConvention_;
    private final Frequency paymentFrequency_;
    private final Calendar paymentCalendar_;
    private final Period forwardStart_;
    private final Handle<Quote> overnightSpread_;
    private final SwapRateHelper.Pillar pillarChoice_;
    private final Date customPillarDate_;
    private final RateAveraging averagingMethod_;
    private final Boolean endOfMonth_;
    private final Frequency fixedPaymentFrequency_;
    private final Calendar fixedCalendar_;
    private final Calendar overnightCalendar_;
    private final BusinessDayConvention convention_;
    private final DayCounter fixedDayCount_;
    private final Integer lookbackDays_;
    private final int lockoutDays_;
    private final boolean applyObservationShift_;
    private final FloatingRateCouponPricer pricer_;
    private final DateGenerationRule rule_;

    // ------------------------------------------------------------------
    // Official relative-date constructor (settlement days + tenor).
    // The leading {@code Date startDate_/endDate_} fields are left empty.
    // ------------------------------------------------------------------
    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod,
                         Boolean endOfMonth,
                         Frequency fixedPaymentFrequency,
                         Calendar fixedCalendar,
                         Integer lookbackDays,
                         int lockoutDays,
                         boolean applyObservationShift,
                         FloatingRateCouponPricer pricer,
                         DateGenerationRule rule,
                         Calendar overnightCalendar,
                         BusinessDayConvention convention,
                         DayCounter fixedDayCount) {
        super(fixedRate);
        settlementDays_ = settlementDays;
        tenor_ = tenor;
        discountHandle_ = normalizeDiscount(discountingCurve);
        telescopicValueDates_ = telescopicValueDates;
        paymentLag_ = paymentLag;
        paymentConvention_ = paymentConvention != null
                ? paymentConvention : BusinessDayConvention.FOLLOWING;
        paymentFrequency_ = paymentFrequency != null
                ? paymentFrequency : Frequency.ANNUAL;
        paymentCalendar_ = paymentCalendar;
        forwardStart_ = forwardStart != null
                ? forwardStart : new Period(0, TimeUnit.DAYS);
        overnightSpread_ = normalizeSpread(overnightSpread);
        pillarChoice_ = pillar != null ? pillar : SwapRateHelper.Pillar.LastRelevantDate;
        customPillarDate_ = customPillarDate != null ? customPillarDate : new Date();
        averagingMethod_ = averagingMethod != null
                ? averagingMethod : RateAveraging.Compound;
        endOfMonth_ = endOfMonth;
        fixedPaymentFrequency_ = fixedPaymentFrequency;
        fixedCalendar_ = fixedCalendar;
        overnightCalendar_ = overnightCalendar;
        convention_ = convention != null
                ? convention : BusinessDayConvention.MODIFIED_FOLLOWING;
        fixedDayCount_ = fixedDayCount != null ? fixedDayCount : new DayCounter();
        lookbackDays_ = lookbackDays;
        lockoutDays_ = lockoutDays;
        applyObservationShift_ = applyObservationShift;
        pricer_ = pricer;
        rule_ = rule != null ? rule : DateGenerationRule.BACKWARD;
        initialize(overnightIndex, customPillarDate_);
    }

    // ------------------------------------------------------------------
    // Official fixed-date constructor (start date + end date).
    // ------------------------------------------------------------------
    private Date datedStartDate_;
    private Date datedEndDate_;

    public OISRateHelper(Date startDate,
                         Date endDate,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod,
                         Boolean endOfMonth,
                         Frequency fixedPaymentFrequency,
                         Calendar fixedCalendar,
                         Integer lookbackDays,
                         int lockoutDays,
                         boolean applyObservationShift,
                         FloatingRateCouponPricer pricer,
                         DateGenerationRule rule,
                         Calendar overnightCalendar,
                         BusinessDayConvention convention,
                         DayCounter fixedDayCount) {
        // RelativeDateRateHelper(quote, false): the dates are fixed, so the
        // helper does not follow the evaluation date.
        super(fixedRate, false);
        datedStartDate_ = startDate;
        datedEndDate_ = endDate;
        settlementDays_ = 0;
        tenor_ = new Period();
        discountHandle_ = normalizeDiscount(discountingCurve);
        telescopicValueDates_ = telescopicValueDates;
        paymentLag_ = paymentLag;
        paymentConvention_ = paymentConvention != null
                ? paymentConvention : BusinessDayConvention.FOLLOWING;
        paymentFrequency_ = paymentFrequency != null
                ? paymentFrequency : Frequency.ANNUAL;
        paymentCalendar_ = paymentCalendar;
        forwardStart_ = new Period(0, TimeUnit.DAYS);
        overnightSpread_ = normalizeSpread(overnightSpread);
        pillarChoice_ = pillar != null ? pillar : SwapRateHelper.Pillar.LastRelevantDate;
        customPillarDate_ = customPillarDate != null ? customPillarDate : new Date();
        averagingMethod_ = averagingMethod != null
                ? averagingMethod : RateAveraging.Compound;
        endOfMonth_ = endOfMonth;
        fixedPaymentFrequency_ = fixedPaymentFrequency;
        fixedCalendar_ = fixedCalendar;
        overnightCalendar_ = overnightCalendar;
        convention_ = convention != null
                ? convention : BusinessDayConvention.MODIFIED_FOLLOWING;
        fixedDayCount_ = fixedDayCount != null ? fixedDayCount : new DayCounter();
        lookbackDays_ = lookbackDays;
        lockoutDays_ = lockoutDays;
        applyObservationShift_ = applyObservationShift;
        pricer_ = pricer;
        rule_ = rule != null ? rule : DateGenerationRule.BACKWARD;
        initialize(overnightIndex, customPillarDate_);
    }

    // ------------------------------------------------------------------
    // Official short overloads used by the test suite.
    // ------------------------------------------------------------------

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                new Handle<>(null, false), false, 0,
                BusinessDayConvention.FOLLOWING, Frequency.ANNUAL, null,
                new Period(0, TimeUnit.DAYS),
                new Handle<>(new SimpleQuote(0.0), true),
                SwapRateHelper.Pillar.LastRelevantDate, new Date(),
                RateAveraging.Compound, null, null, null, null, 0, false,
                null, DateGenerationRule.BACKWARD, null,
                BusinessDayConvention.MODIFIED_FOLLOWING, new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         double fixedRate,
                         OvernightIndex overnightIndex) {
        this(settlementDays, tenor, new Handle<>(new SimpleQuote(fixedRate), true),
                overnightIndex);
    }

    public OISRateHelper(Date startDate,
                         Date endDate,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex) {
        this(startDate, endDate, fixedRate, overnightIndex,
                new Handle<>(null, false), false, 0,
                BusinessDayConvention.FOLLOWING, Frequency.ANNUAL, null,
                new Handle<>(new SimpleQuote(0.0), true),
                SwapRateHelper.Pillar.LastRelevantDate, new Date(),
                RateAveraging.Compound, null, null, null, null, 0, false,
                null, DateGenerationRule.BACKWARD, null,
                BusinessDayConvention.MODIFIED_FOLLOWING, new DayCounter());
    }

    public OISRateHelper(Date startDate,
                         Date endDate,
                         double fixedRate,
                         OvernightIndex overnightIndex) {
        this(startDate, endDate, new Handle<>(new SimpleQuote(fixedRate), true),
                overnightIndex);
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, overnightSpread, pillar, new Date(),
                RateAveraging.Compound, null, null, null, null, 0, false,
                null, DateGenerationRule.BACKWARD, null,
                BusinessDayConvention.MODIFIED_FOLLOWING, new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         double overnightSpread,
                         SwapRateHelper.Pillar pillar) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, new Handle<>(new SimpleQuote(overnightSpread), true),
                pillar, new Date(), RateAveraging.Compound, null, null, null,
                null, 0, false, null, DateGenerationRule.BACKWARD, null,
                BusinessDayConvention.MODIFIED_FOLLOWING, new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, overnightSpread, pillar, customPillarDate,
                averagingMethod, null, null, null, null, 0, false, null,
                DateGenerationRule.BACKWARD, null,
                BusinessDayConvention.MODIFIED_FOLLOWING, new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod,
                         Boolean endOfMonth,
                         Frequency fixedPaymentFrequency,
                         Calendar fixedCalendar,
                         Integer lookbackDays,
                         int lockoutDays,
                         boolean applyObservationShift) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, overnightSpread, pillar, customPillarDate,
                averagingMethod, endOfMonth, fixedPaymentFrequency,
                fixedCalendar, lookbackDays, lockoutDays,
                applyObservationShift, null, DateGenerationRule.BACKWARD,
                null, BusinessDayConvention.MODIFIED_FOLLOWING,
                new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod,
                         Boolean endOfMonth,
                         Frequency fixedPaymentFrequency,
                         Calendar fixedCalendar,
                         Integer lookbackDays,
                         int lockoutDays,
                         boolean applyObservationShift,
                         FloatingRateCouponPricer pricer) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, overnightSpread, pillar, customPillarDate,
                averagingMethod, endOfMonth, fixedPaymentFrequency,
                fixedCalendar, lookbackDays, lockoutDays,
                applyObservationShift, pricer, DateGenerationRule.BACKWARD,
                null, BusinessDayConvention.MODIFIED_FOLLOWING,
                new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         Handle<Quote> overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod,
                         Boolean endOfMonth,
                         Frequency fixedPaymentFrequency,
                         Calendar fixedCalendar,
                         Integer lookbackDays,
                         int lockoutDays,
                         boolean applyObservationShift,
                         FloatingRateCouponPricer pricer,
                         DateGenerationRule rule,
                         Calendar overnightCalendar) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, overnightSpread, pillar, customPillarDate,
                averagingMethod, endOfMonth, fixedPaymentFrequency,
                fixedCalendar, lookbackDays, lockoutDays,
                applyObservationShift, pricer, rule, overnightCalendar,
                BusinessDayConvention.MODIFIED_FOLLOWING, new DayCounter());
    }

    public OISRateHelper(int settlementDays,
                         Period tenor,
                         Handle<Quote> fixedRate,
                         OvernightIndex overnightIndex,
                         Handle<YieldTermStructure> discountingCurve,
                         boolean telescopicValueDates,
                         int paymentLag,
                         BusinessDayConvention paymentConvention,
                         Frequency paymentFrequency,
                         Calendar paymentCalendar,
                         Period forwardStart,
                         double overnightSpread,
                         SwapRateHelper.Pillar pillar,
                         Date customPillarDate,
                         RateAveraging averagingMethod,
                         Boolean endOfMonth,
                         Frequency fixedPaymentFrequency,
                         Calendar fixedCalendar,
                         Integer lookbackDays,
                         int lockoutDays,
                         boolean applyObservationShift,
                         FloatingRateCouponPricer pricer,
                         DateGenerationRule rule,
                         Calendar overnightCalendar) {
        this(settlementDays, tenor, fixedRate, overnightIndex,
                discountingCurve, telescopicValueDates, paymentLag,
                paymentConvention, paymentFrequency, paymentCalendar,
                forwardStart, new Handle<>(new SimpleQuote(overnightSpread), true),
                pillar, customPillarDate, averagingMethod, endOfMonth,
                fixedPaymentFrequency, fixedCalendar, lookbackDays,
                lockoutDays, applyObservationShift, pricer, rule,
                overnightCalendar, BusinessDayConvention.MODIFIED_FOLLOWING,
                new DayCounter());
    }

    // ------------------------------------------------------------------
    // RateHelper interface
    // ------------------------------------------------------------------

    private void initialize(OvernightIndex overnightIndex,
                            Date customPillarDate) {
        QL_REQUIRE(overnightIndex != null, "null overnight index");
        overnightIndex_ = (OvernightIndex) overnightIndex.clone(termStructureHandle_);
        // We want to be notified of changes of fixings, but we don't want
        // notifications from termStructureHandle_ (they would interfere with
        // bootstrapping).
        overnightIndex_.unregisterWith(termStructureHandle_.get());

        registerWith(overnightIndex_);
        registerWith(discountHandle_.get());
        registerWith(overnightSpread_.get());

        pillarDate_ = customPillarDate;
        initializeDates();
    }

    @Override
    protected void initializeDates() {
        Date effStart = datedStartDate_ != null ? datedStartDate_ : startDate_;
        Date effEnd = datedEndDate_ != null ? datedEndDate_ : endDate_;

        // 1. do not pass the spread here, as it might be a Quote i.e. it can
        //    dynamically change.
        // 2. input discount curve Handle might be empty now but it could be
        //    assigned a curve later; use a RelinkableHandle here.
        MakeOIS tmp = new MakeOIS(tenor_, overnightIndex_)
                .withFixedRate(0.0)
                .withForwardStart(forwardStart_)
                .withDiscountingTermStructure(discountRelinkableHandle_)
                .withEffectiveDate(effStart)
                .withTerminationDate(effEnd)
                .withTelescopicValueDates(telescopicValueDates_)
                .withPaymentLag(paymentLag_)
                .withPaymentAdjustment(paymentConvention_)
                .withPaymentFrequency(paymentFrequency_)
                .withPaymentCalendar(paymentCalendar_)
                .withAveragingMethod(averagingMethod_)
                .withLookbackDays(lookbackDays_)
                .withLockoutDays(lockoutDays_)
                .withRule(rule_)
                .withConvention(convention_)
                .withTerminationDateConvention(convention_)
                .withObservationShift(applyObservationShift_);
        if (endOfMonth_ != null)
            tmp.withEndOfMonth(endOfMonth_);
        if (fixedPaymentFrequency_ != null)
            tmp.withFixedLegPaymentFrequency(fixedPaymentFrequency_);
        if (!isEmpty(fixedCalendar_))
            tmp.withFixedLegCalendar(fixedCalendar_);
        if (fixedDayCount_ != null && !fixedDayCount_.empty())
            tmp.withFixedLegDayCount(fixedDayCount_);
        if (!isEmpty(overnightCalendar_))
            tmp.withOvernightLegCalendar(overnightCalendar_);
        // only set settlementDays when no explicit start date, to avoid conflict
        if (TimeUtils.equals(effStart, new Date()))
            tmp.withSettlementDays(settlementDays_);
        swap_ = tmp.makeSwap();

        if (pricer_ != null)
            CashflowUtil.setCouponPricer(swap_.overnightLeg(), pricer_);

        // Official simplifyNotificationGraph(*swap_, true) is a notification
        // graph optimization with no effect on prices; it is not ported.

        earliestDate_ = swap_.startDate();
        maturityDate_ = swap_.maturityDate();

        List<CashFlow> overnightLeg = swap_.overnightLeg();
        List<CashFlow> fixedLeg = swap_.fixedLeg();
        Date lastPaymentDate = TimeUtils.max(
                overnightLeg.get(overnightLeg.size() - 1).date(),
                fixedLeg.get(fixedLeg.size() - 1).date());
        Date lastFixingDate = ((OvernightIndexedCoupon)
                overnightLeg.get(overnightLeg.size() - 1)).fixingDate();
        Date fixingEndDate = overnightIndex_.maturityDate(
                overnightIndex_.valueDate(lastFixingDate));
        latestRelevantDate_ = TimeUtils.max(maturityDate_, lastPaymentDate);
        latestRelevantDate_ = TimeUtils.max(latestRelevantDate_, fixingEndDate);

        switch (pillarChoice_) {
            case MaturityDate:
                pillarDate_ = maturityDate_;
                break;
            case LastRelevantDate:
                pillarDate_ = latestRelevantDate_;
                break;
            case CustomDate:
                // pillarDate_ already assigned at construction time
                QL_REQUIRE(!TimeUtils.less(pillarDate_, earliestDate_),
                        "pillar date (" + pillarDate_ + ") must be later "
                                + "than or equal to the instrument's earliest date ("
                                + earliestDate_ + ")");
                QL_REQUIRE(!TimeUtils.greater(pillarDate_, latestRelevantDate_),
                        "pillar date (" + pillarDate_ + ") must be before "
                                + "or equal to the instrument's latest relevant date ("
                                + latestRelevantDate_ + ")");
                break;
            default:
                QL_FAIL("unknown Pillar::Choice(" + pillarChoice_ + ")");
        }
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // do not set the relinkable handle as an observer - force recalculation
        // when needed.
        boolean observer = false;

        termStructureHandle_.linkTo(termStructure, observer);

        if (discountHandle_.empty())
            discountRelinkableHandle_.linkTo(termStructure, observer);
        else
            discountRelinkableHandle_.linkTo(discountHandle_.currentLink(), observer);

        super.setTermStructure(termStructure);
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(termStructure_ != null, "term structure not set");
        // we didn't register as observers - force calculation
        swap_.deepUpdate();
        // weak implementation... to be improved
        double basisPoint = 1.0e-4;
        double floatingLegNPV = swap_.overnightLegNPV();
        double spread = overnightSpread_.empty()
                ? 0.0 : overnightSpread_.getValue().value();
        double spreadNPV = swap_.overnightLegBPS() / basisPoint * spread;
        double totNPV = -(floatingLegNPV + spreadNPV);
        return totNPV / (swap_.fixedLegBPS() / basisPoint);
    }

    @Override
    public List<Quote> notifications() {
        List<Quote> result = new ArrayList<>(super.notifications());
        if (!overnightSpread_.empty())
            result.add(overnightSpread_.getValue());
        return result;
    }

    @Override
    public List<Observable> notificationObservables() {
        List<Observable> result = new ArrayList<>(super.notificationObservables());
        result.add(discountHandle_.get());
        if (overnightIndex_ != null)
            result.add(overnightIndex_);
        return result;
    }

    public OvernightIndexedSwap swap() {
        return swap_;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static boolean isEmpty(Calendar calendar) {
        return calendar == null || calendar.empty();
    }

    private static Handle<YieldTermStructure> normalizeDiscount(
            Handle<YieldTermStructure> discount) {
        return discount != null ? discount : new Handle<>(null, false);
    }

    private static Handle<Quote> normalizeSpread(Handle<Quote> spread) {
        return spread != null ? spread
                : new Handle<>(new SimpleQuote(0.0), true);
    }
}
