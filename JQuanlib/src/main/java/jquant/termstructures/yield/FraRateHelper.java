package jquant.termstructures.yield;

import jquant.Currency;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.indexes.IborIndex;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Bootstrap helper for a FRA quote. The par implied quote is
 * {@code (discount(start) / discount(end) - 1) / tau}. The indexed quote is
 * the ibor forecast fixing. Neither path returns the stored market quote.
 *
 * <p>Ports the official month-based, index-based and dated constructors, with
 * the official {@code initializeDates}: the spot date is counted from the
 * actual evaluation date even when it is not a business day (issue #753).
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/ratehelpers.cpp
 */
public class FraRateHelper extends RelativeDateRateHelper {
    public enum Pillar { MaturityDate, LastRelevantDate, CustomDate }

    private final Period periodToStart_;
    private final int fixingDays_;
    private final Calendar calendar_;
    private final BusinessDayConvention convention_;
    private final boolean endOfMonth_;
    private final DayCounter dayCounter_;
    private final Period tenor_;
    private final Pillar pillarChoice_;
    private final boolean useIndexedCoupon_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private IborIndex iborIndex_;
    private Date fixingDate_;
    private double spanningTime_;

    public FraRateHelper(Handle<Quote> rate,
                         int monthsToStart,
                         int monthsToEnd,
                         int fixingDays,
                         Calendar calendar,
                         BusinessDayConvention convention,
                         boolean endOfMonth,
                         DayCounter dayCounter,
                         Pillar pillar,
                         boolean useIndexedCoupon) {
        this(rate, monthsToStart, monthsToEnd, fixingDays, calendar, convention,
                endOfMonth, dayCounter, pillar, new Date(), useIndexedCoupon);
    }

    /** Official month-based constructor with an explicit custom pillar date. */
    public FraRateHelper(Handle<Quote> rate,
                         int monthsToStart,
                         int monthsToEnd,
                         int fixingDays,
                         Calendar calendar,
                         BusinessDayConvention convention,
                         boolean endOfMonth,
                         DayCounter dayCounter,
                         Pillar pillar,
                         Date customPillarDate,
                         boolean useIndexedCoupon) {
        super(rate);
        QL_REQUIRE(monthsToEnd > monthsToStart,
                "monthsToEnd (" + monthsToEnd + ") must be greater than monthsToStart (" + monthsToStart + ")");
        periodToStart_ = new Period(monthsToStart, TimeUnit.MONTHS);
        tenor_ = new Period(monthsToEnd - monthsToStart, TimeUnit.MONTHS);
        fixingDays_ = fixingDays;
        calendar_ = calendar;
        convention_ = convention;
        endOfMonth_ = endOfMonth;
        dayCounter_ = dayCounter;
        pillarChoice_ = pillar;
        useIndexedCoupon_ = useIndexedCoupon;
        // no way to take fixing into account,
        // even if we would like to for FRA over today
        iborIndex_ = new IborIndex("no-fix", tenor_, fixingDays, new Currency(),
                calendar, convention, endOfMonth, dayCounter, termStructureHandle_);
        pillarDate_ = customPillarDate != null ? customPillarDate : new Date();
        initializeDates();
    }

    /** Official raw-rate overload taking an index. */
    public FraRateHelper(double rate, int monthsToStart, IborIndex iborIndex) {
        this(new Handle<>(new SimpleQuote(rate), true), monthsToStart, iborIndex,
                Pillar.LastRelevantDate, new Date(), true);
    }

    /** Official index-based constructor; dates follow the index. */
    public FraRateHelper(Handle<Quote> rate,
                         int monthsToStart,
                         IborIndex iborIndex,
                         Pillar pillar,
                         Date customPillarDate,
                         boolean useIndexedCoupon) {
        super(rate);
        QL_REQUIRE(iborIndex != null, "null ibor index");
        periodToStart_ = new Period(monthsToStart, TimeUnit.MONTHS);
        tenor_ = iborIndex.tenor();
        fixingDays_ = iborIndex.fixingDays();
        calendar_ = iborIndex.fixingCalendar();
        convention_ = iborIndex.businessDayConvention();
        endOfMonth_ = iborIndex.endOfMonth();
        dayCounter_ = iborIndex.dayCounter();
        pillarChoice_ = pillar;
        useIndexedCoupon_ = useIndexedCoupon;
        iborIndex_ = iborIndex.clone(termStructureHandle_);
        // We want to be notified of changes of fixings, but we don't want
        // notifications from the relinkable handle (they would interfere with
        // bootstrapping).
        iborIndex_.unregisterWith(termStructureHandle_.get());
        pillarDate_ = customPillarDate != null ? customPillarDate : new Date();
        initializeDates();
    }

    /**
     * Official Period-based index constructor; dates follow the index. This is
     * the constructor the official rate-helper tests use for yearly periods.
     */
    public FraRateHelper(Handle<Quote> rate,
                         Period periodToStart,
                         IborIndex iborIndex,
                         Pillar pillar,
                         Date customPillarDate,
                         boolean useIndexedCoupon) {
        super(rate);
        QL_REQUIRE(iborIndex != null, "null ibor index");
        periodToStart_ = periodToStart.clone();
        tenor_ = iborIndex.tenor();
        fixingDays_ = iborIndex.fixingDays();
        calendar_ = iborIndex.fixingCalendar();
        convention_ = iborIndex.businessDayConvention();
        endOfMonth_ = iborIndex.endOfMonth();
        dayCounter_ = iborIndex.dayCounter();
        pillarChoice_ = pillar;
        useIndexedCoupon_ = useIndexedCoupon;
        iborIndex_ = iborIndex.clone(termStructureHandle_);
        // We want to be notified of changes of fixings, but we don't want
        // notifications from the relinkable handle (they would interfere with
        // bootstrapping).
        iborIndex_.unregisterWith(termStructureHandle_.get());
        registerWith(iborIndex_);
        pillarDate_ = customPillarDate != null ? customPillarDate : new Date();
        initializeDates();
    }

    /**
     * Official dated constructor. As in QuantLib, the dates are not relative
     * to the evaluation date ({@code updateDates_ = false}).
     */
    public FraRateHelper(Handle<Quote> rate,
                         Date startDate,
                         Date endDate,
                         IborIndex iborIndex,
                         Pillar pillar,
                         Date customPillarDate,
                         boolean useIndexedCoupon) {
        super(rate, false);
        QL_REQUIRE(iborIndex != null, "null ibor index");
        QL_REQUIRE(startDate != null, "null start date");
        QL_REQUIRE(endDate != null, "null end date");
        periodToStart_ = null;
        tenor_ = iborIndex.tenor();
        fixingDays_ = iborIndex.fixingDays();
        calendar_ = iborIndex.fixingCalendar();
        convention_ = iborIndex.businessDayConvention();
        endOfMonth_ = iborIndex.endOfMonth();
        dayCounter_ = iborIndex.dayCounter();
        pillarChoice_ = pillar;
        useIndexedCoupon_ = useIndexedCoupon;
        iborIndex_ = iborIndex.clone(termStructureHandle_);
        iborIndex_.unregisterWith(termStructureHandle_.get());
        earliestDate_ = startDate.copy();
        maturityDate_ = endDate.copy();
        pillarDate_ = customPillarDate != null ? customPillarDate : new Date();
        initializeDates();
    }

    public Date fixingDate() {
        return fixingDate_;
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // do not set the relinkable handle as an observer -
        // force recalculation when needed---the index is not lazy
        termStructureHandle_.linkTo(termStructure, false);
        super.setTermStructure(termStructure);
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(termStructure_ != null, "term structure not set");
        if (useIndexedCoupon_)
            // The fixing can be historical on a non-business evaluation date.
            // Always derive the quote from the curve being bootstrapped.
            return iborIndex_.forecastFixing(fixingDate_);
        return (termStructure_.discount(earliestDate_, false) / termStructure_.discount(maturityDate_, false) - 1.0)
                / spanningTime_;
    }

    @Override
    protected void initializeDates() {
        if (updateDates_) {
            // fixing days are counted from the actual evaluation date,
            // even when it is not a business day (see issue #753)
            Date spotDate = iborIndex_.fixingCalendar().advance(
                    evaluationDate_, iborIndex_.fixingDays(), TimeUnit.DAYS);
            if (periodToStart_ != null) {
                earliestDate_ = iborIndex_.fixingCalendar().advance(spotDate,
                        periodToStart_, iborIndex_.businessDayConvention(),
                        iborIndex_.endOfMonth());
                // maturity date is calculated from the spot date
                Period total = periodToStart_.clone();
                total.addEquals(iborIndex_.tenor());
                maturityDate_ = iborIndex_.fixingCalendar().advance(spotDate,
                        total, iborIndex_.businessDayConvention(),
                        iborIndex_.endOfMonth());
            } else {
                QL_FAIL("neither periodToStart nor immOffsetStart/End given");
            }
        }

        if (useIndexedCoupon_)
            // latest relevant date is calculated from earliestDate_
            latestRelevantDate_ = iborIndex_.maturityDate(earliestDate_);
        else {
            latestRelevantDate_ = maturityDate_;
            spanningTime_ = iborIndex_.dayCounter().yearFraction(
                    earliestDate_, maturityDate_, new Date(), new Date());
        }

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
                QL_FAIL("unknown Pillar::Choice");
        }

        fixingDate_ = iborIndex_.fixingDate(earliestDate_);
    }
}
