package jquant.termstructures.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.cashflows.ZeroInflationCashFlow;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.instruments.Swap;
import jquant.instruments.ZeroCouponInflationSwap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.termstructures.Pillar;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Zero-coupon inflation-swap bootstrap helper.
 *
 * <p>Port of {@code ZeroCouponInflationSwapHelper} from
 * {@code ql/termstructures/inflation/inflationhelpers.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/inflationhelpers.hpp
 */
public class ZeroCouponInflationSwapHelper
        extends RelativeDateInflationBootstrapHelper<ZeroInflationTermStructure> {
    private final Period swapObsLag_;
    protected Date startDate_, maturity_;
    private final Calendar calendar_;
    private final BusinessDayConvention paymentConvention_;
    private final DayCounter dayCounter_;
    private ZeroInflationIndex zii_;
    private final CPI.InterpolationType observationInterpolation_;
    private final Pillar.Choice pillarChoice_;
    private ZeroCouponInflationSwap zciis_;
    private final RelinkableHandle<ZeroInflationTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();

    public ZeroCouponInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date maturity,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         ZeroInflationIndex zii,
                                         CPI.InterpolationType observationInterpolation) {
        this(quote, swapObsLag, null, maturity, calendar, paymentConvention,
                dayCounter, zii, observationInterpolation,
                Pillar.Choice.LastRelevantDate, null);
    }

    public ZeroCouponInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date maturity,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         ZeroInflationIndex zii,
                                         CPI.InterpolationType observationInterpolation,
                                         Pillar.Choice pillar,
                                         Date customPillarDate) {
        this(quote, swapObsLag, null, maturity, calendar, paymentConvention,
                dayCounter, zii, observationInterpolation, pillar, customPillarDate);
    }

    public ZeroCouponInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date startDate,
                                         Date endDate,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         ZeroInflationIndex zii,
                                         CPI.InterpolationType observationInterpolation) {
        this(quote, swapObsLag, startDate, endDate, calendar, paymentConvention,
                dayCounter, zii, observationInterpolation,
                Pillar.Choice.LastRelevantDate, null);
    }

    public ZeroCouponInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date startDate,
                                         Date endDate,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         ZeroInflationIndex zii,
                                         CPI.InterpolationType observationInterpolation,
                                         Pillar.Choice pillar,
                                         Date customPillarDate) {
        super(quote, startDate == null || startDate.serialNumber() == 0);
        this.swapObsLag_ = swapObsLag;
        this.startDate_ = startDate == null ? new Date() : startDate.copy();
        this.maturity_ = endDate.copy();
        this.calendar_ = calendar;
        this.paymentConvention_ = paymentConvention;
        this.dayCounter_ = dayCounter;
        this.observationInterpolation_ = observationInterpolation;
        this.pillarChoice_ = pillar;

        zii_ = zii.clone(termStructureHandle_);
        // We want to be notified of changes of fixings, but we don't
        // want notifications from termStructureHandle_ (they would
        // interfere with bootstrapping.)
        zii_.unregisterWith(termStructureHandle_.get());

        Inflation.InflationPeriod fixingPeriod =
                Inflation.inflationPeriod(maturity_.substract(swapObsLag_),
                        zii_.frequency());

        if (CPI.isInterpolated(observationInterpolation_)) {
            earliestDate_ = fixingPeriod.first;
            latestDate_ = fixingPeriod.second.add(1);

            switch (pillarChoice_) {
                case MaturityDate:
                    pillarDate_ = latestDate_;
                    break;
                case LastRelevantDate: {
                    // Assign the pillar to the node with the dominant
                    // interpolation weight.  We use startDate_ (the swap
                    // effective date) rather than maturity_ so that all
                    // helpers sharing the same effective date make the same
                    // LEFT/RIGHT decision.
                    Date weightDate = isEmpty(startDate_) ? maturity_ : startDate_;
                    Inflation.InflationPeriod weightPeriod =
                            Inflation.inflationPeriod(weightDate,
                                    zii_.frequency());
                    double dp = (double) TimeUtils.daysBetween(
                            weightPeriod.first, weightPeriod.second.add(1));
                    double dt = (double) TimeUtils.daysBetween(
                            weightPeriod.first, weightDate);
                    if (dt / dp <= 0.5)
                        pillarDate_ = fixingPeriod.first;
                    break;
                }
                case CustomDate:
                    pillarDate_ = customPillarDate == null
                            ? new Date() : customPillarDate.copy();
                    QL_REQUIRE(TimeUtils.geq(pillarDate_, earliestDate_),
                            "pillar date (" + pillarDate_ + ") must be later "
                                    + "than or equal to the instrument's earliest date ("
                                    + earliestDate_ + ")");
                    QL_REQUIRE(TimeUtils.leq(pillarDate_, latestDate_),
                            "pillar date (" + pillarDate_ + ") must be before "
                                    + "or equal to the instrument's latest relevant date ("
                                    + latestDate_ + ")");
                    break;
                default:
                    QL_FAIL("unknown Pillar::Choice(" + pillarChoice_ + ")");
            }
        } else {
            // Not interpolated: only the left node matters, so
            // earliestDate_ == latestDate_ and pillarChoice_ is
            // irrelevant (there is only one possible pillar).
            earliestDate_ = fixingPeriod.first;
            latestDate_ = fixingPeriod.first;
        }

        // check that the observation lag of the swap
        // is compatible with the availability lag of the index AND
        // its interpolation (assuming the start day is spot)
        if (CPI.isInterpolated(observationInterpolation_)) {
            Period pShift = new Period(zii_.frequency());
            QL_REQUIRE(TimeUtils.geq(TimeUtils.subtract(swapObsLag_, pShift),
                            zii_.availabilityLag()),
                    "inconsistency between swap observation lag "
                            + swapObsLag_ + ", index period " + pShift
                            + " and index availability "
                            + zii_.availabilityLag()
                            + ": need (obsLag-index period) >= availLag");
        }

        registerWith(zii_);
        initializeDates();
    }

    private static boolean isEmpty(Date d) {
        return d == null || d.serialNumber() == 0;
    }

    @Override
    public double impliedQuote() {
        zciis_.deepUpdate();
        return zciis_.fairRate();
    }

    @Override
    protected void initializeDates() {
        zciis_ = new ZeroCouponInflationSwap(
                Swap.Type.Payer, 1.0,
                updateDates_ ? evaluationDate_ : startDate_,
                maturity_, calendar_, paymentConvention_, dayCounter_, 0.0,
                zii_, swapObsLag_, observationInterpolation_);

        // The instrument takes a standard discounting swap engine.
        // The inflation-related work is done by the cash flows.
        //
        // Any nominal term structure will give the same result;
        // when calculating the fair rate, the equal discount factors
        // for the payments on the two legs will cancel out.
        Handle<YieldTermStructure> nullNominalCurve = new Handle<>(
                new FlatForward(0, new NullCalendar(), 0.0, dayCounter_), true);

        zciis_.setPricingEngine(new DiscountingMultiLegSwapEngine(nullNominalCurve));
    }

    @Override
    public void setTermStructure(ZeroInflationTermStructure z) {
        // do not set the relinkable handle as an observer -
        // force recalculation when needed
        termStructureHandle_.linkTo(z, false);
        super.setTermStructure(z);
    }

    public ZeroCouponInflationSwap swap() {
        return zciis_;
    }
}
