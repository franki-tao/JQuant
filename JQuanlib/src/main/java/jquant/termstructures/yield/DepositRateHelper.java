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

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Deposit used to bootstrap a yield curve. The implied quote is the simply
 * compounded forward from the index value date to its maturity, read off the
 * curve. Dates follow {@code DepositRateHelper::initializeDates}.
 *
 * <p>The official index and custom-fixing-date constructors are ported: the
 * latter keeps its own fixing date ({@code updateDates_ = false}) and takes
 * the earliest date from {@code iborIndex.valueDate(fixingDate)}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/ratehelpers.cpp
 */
public class DepositRateHelper extends RelativeDateRateHelper {
    private final Period tenor_;
    private final int fixingDays_;
    private final Calendar calendar_;
    private final BusinessDayConvention convention_;
    private final boolean endOfMonth_;
    private final DayCounter dayCounter_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private IborIndex iborIndex_;
    private Date fixingDate_;

    /** Official raw-rate overload; wraps the rate in a {@link SimpleQuote}. */
    public DepositRateHelper(double rate,
                             Period tenor,
                             int fixingDays,
                             Calendar calendar,
                             BusinessDayConvention convention,
                             boolean endOfMonth,
                             DayCounter dayCounter) {
        this(new Handle<>(new SimpleQuote(rate), true), tenor, fixingDays,
                calendar, convention, endOfMonth, dayCounter);
    }

    public DepositRateHelper(Handle<Quote> rate,
                             Period tenor,
                             int fixingDays,
                             Calendar calendar,
                             BusinessDayConvention convention,
                             boolean endOfMonth,
                             DayCounter dayCounter) {
        super(rate);
        QL_REQUIRE(tenor != null, "null tenor");
        QL_REQUIRE(calendar != null, "null calendar");
        QL_REQUIRE(dayCounter != null, "null day counter");
        tenor_ = tenor;
        fixingDays_ = fixingDays;
        calendar_ = calendar;
        convention_ = convention;
        endOfMonth_ = endOfMonth;
        dayCounter_ = dayCounter;
        // "no-fix": the fixing is never taken into account, the quote is
        // always forecast from the curve being bootstrapped.
        iborIndex_ = new IborIndex("no-fix", tenor, fixingDays, new Currency(),
                calendar, convention, endOfMonth, dayCounter, termStructureHandle_);
        initializeDates();
    }

    /** Official raw-rate overload taking an index. */
    public DepositRateHelper(double rate, IborIndex iborIndex) {
        this(new Handle<>(new SimpleQuote(rate), true), iborIndex);
    }

    /** Official constructor from an ibor index; dates follow the index. */
    public DepositRateHelper(Handle<Quote> rate, IborIndex iborIndex) {
        super(rate);
        QL_REQUIRE(iborIndex != null, "null ibor index");
        tenor_ = iborIndex.tenor();
        fixingDays_ = iborIndex.fixingDays();
        calendar_ = iborIndex.fixingCalendar();
        convention_ = iborIndex.businessDayConvention();
        endOfMonth_ = iborIndex.endOfMonth();
        dayCounter_ = iborIndex.dayCounter();
        iborIndex_ = iborIndex.clone(termStructureHandle_);
        initializeDates();
    }

    /** Official raw-rate overload with a custom fixing date. */
    public DepositRateHelper(double rate, Date fixingDate, IborIndex iborIndex) {
        this(new Handle<>(new SimpleQuote(rate), true), fixingDate, iborIndex);
    }

    /**
     * Official constructor with a custom fixing date. The dates are not
     * relative to the evaluation date ({@code updateDates_ = false}).
     */
    public DepositRateHelper(Handle<Quote> rate, Date fixingDate, IborIndex iborIndex) {
        super(rate, false);
        QL_REQUIRE(iborIndex != null, "null ibor index");
        QL_REQUIRE(fixingDate != null, "null fixing date");
        tenor_ = iborIndex.tenor();
        fixingDays_ = iborIndex.fixingDays();
        calendar_ = iborIndex.fixingCalendar();
        convention_ = iborIndex.businessDayConvention();
        endOfMonth_ = iborIndex.endOfMonth();
        dayCounter_ = iborIndex.dayCounter();
        fixingDate_ = fixingDate.copy();
        iborIndex_ = iborIndex.clone(termStructureHandle_);
        initializeDates();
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
        // The fixing date can precede the evaluation date when the latter
        // is not a business day.  A rate helper must forecast the quote
        // from the bootstrapped curve even if a historical fixing exists.
        return iborIndex_.forecastFixing(fixingDate_);
    }

    @Override
    protected void initializeDates() {
        if (updateDates_) {
            // fixing days are counted from the actual evaluation date,
            // even when it is not a business day (see issue #753)
            earliestDate_ = iborIndex_.fixingCalendar().advance(
                    evaluationDate_, fixingDays_, TimeUnit.DAYS);
            fixingDate_ = iborIndex_.fixingDate(earliestDate_);
        } else {
            earliestDate_ = iborIndex_.valueDate(fixingDate_);
        }
        maturityDate_ = iborIndex_.maturityDate(earliestDate_);
        pillarDate_ = maturityDate_;
        latestRelevantDate_ = maturityDate_;
    }
}
