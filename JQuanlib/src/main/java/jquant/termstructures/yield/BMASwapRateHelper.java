package jquant.termstructures.yield;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.indexes.BMAIndex;
import jquant.indexes.IborIndex;
import jquant.instruments.BMASwap;
import jquant.instruments.Swap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Bootstraps a discount curve from a BMA swap's Libor fraction. The Libor
 * leg is forecast and discounted on the Libor forwarding curve. The BMA leg
 * is forecast on the curve being built.
 *
 * <p>Official {@code BMASwapRateHelper} is a relative-date helper: changing
 * the evaluation date rebuilds the underlying swap, which is exposed through
 * {@link #swap()}. The swap uses the official arbitrary 0.75 Libor fraction.
 * The Libor forwarding curve may be empty at construction, as in the official
 * helper.
 *
 * <p>QuantLib prices this swap with {@code DiscountingSwapEngine}. In this
 * port {@link BMASwap} (like the generic {@link Swap}) requires
 * {@code DiscountingMultiLegSwapEngine} arguments, so that engine is used
 * with the same (possibly empty) forwarding handle.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/ratehelpers.cpp
 */
public class BMASwapRateHelper extends RelativeDateRateHelper {
    private final Period tenor_;
    private final int settlementDays_;
    private final Calendar calendar_;
    private final Period bmaPeriod_;
    private final BusinessDayConvention bmaConvention_;
    private final DayCounter bmaDayCount_;
    private final BMAIndex bmaIndex_;
    private final IborIndex iborIndex_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private BMASwap swap_;

    public BMASwapRateHelper(Handle<Quote> liborFraction,
                             Period tenor,
                             int settlementDays,
                             Calendar calendar,
                             Period bmaPeriod,
                             BusinessDayConvention bmaConvention,
                             DayCounter bmaDayCount,
                             BMAIndex bmaIndex,
                             IborIndex iborIndex) {
        super(liborFraction);
        QL_REQUIRE(bmaIndex != null, "null BMA index");
        QL_REQUIRE(iborIndex != null, "null Libor index");
        tenor_ = tenor;
        settlementDays_ = settlementDays;
        calendar_ = calendar;
        bmaPeriod_ = bmaPeriod;
        bmaConvention_ = bmaConvention;
        bmaDayCount_ = bmaDayCount;
        bmaIndex_ = bmaIndex;
        iborIndex_ = iborIndex;
        initializeDates();
    }

    /** The swap currently underlying this helper (rebuilt on date changes). */
    public BMASwap swap() {
        return swap_;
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
        // we didn't register as observers - force calculation
        swap_.deepUpdate();
        return swap_.fairLiborFraction();
    }

    @Override
    protected void initializeDates() {
        // settlement days are counted from the actual evaluation date,
        // even when it is not a business day (see issue #753)
        earliestDate_ = calendar_.advance(evaluationDate_,
                settlementDays_, TimeUnit.DAYS, BusinessDayConvention.FOLLOWING);

        Date maturity = earliestDate_.add(tenor_);

        // dummy BMA index with curve/swap arguments
        BMAIndex clonedIndex = new BMAIndex(termStructureHandle_);

        Schedule bmaSchedule = new MakeSchedule().from(earliestDate_).to(maturity)
                .withTenor(bmaPeriod_)
                .withCalendar(bmaIndex_.fixingCalendar())
                .withConvention(bmaConvention_)
                .backwards()
                .toSchedule();
        Schedule liborSchedule = new MakeSchedule().from(earliestDate_).to(maturity)
                .withTenor(iborIndex_.tenor())
                .withCalendar(iborIndex_.fixingCalendar())
                .withConvention(iborIndex_.businessDayConvention())
                .endOfMonth(iborIndex_.endOfMonth())
                .backwards()
                .toSchedule();
        swap_ = new BMASwap(Swap.Type.Payer, 100.0,
                liborSchedule, 0.75, // arbitrary
                0.0, iborIndex_, iborIndex_.dayCounter(),
                bmaSchedule, clonedIndex, bmaDayCount_);
        swap_.setPricingEngine(new DiscountingMultiLegSwapEngine(
                iborIndex_.forwardingTermStructure()));

        Date d = calendar_.adjust(swap_.maturityDate(), BusinessDayConvention.FOLLOWING);
        int weekday = d.weekday().getValue();
        Date nextWednesday = weekday >= 4
                ? d.add(11 - weekday)
                : d.add(4 - weekday);
        Date latest = clonedIndex.valueDate(clonedIndex.fixingCalendar().adjust(
                nextWednesday, BusinessDayConvention.FOLLOWING));
        maturityDate_ = latest;
        latestRelevantDate_ = latest;
        pillarDate_ = latest;
    }
}
