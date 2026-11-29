package jquant.termstructures.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.instruments.Swap;
import jquant.instruments.YearOnYearInflationSwap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.termstructures.Pillar;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;
import jquant.time.MakeSchedule;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Year-on-year inflation-swap bootstrap helper.
 *
 * <p>Port of {@code YearOnYearInflationSwapHelper} from
 * {@code ql/termstructures/inflation/inflationhelpers.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/inflationhelpers.hpp
 */
public class YearOnYearInflationSwapHelper
        extends RelativeDateInflationBootstrapHelper<YoYInflationTermStructure> {
    private final Period swapObsLag_;
    protected Date startDate_, maturity_;
    private final Calendar calendar_;
    private final BusinessDayConvention paymentConvention_;
    private final DayCounter dayCounter_;
    private YoYInflationIndex yii_;
    private final CPI.InterpolationType interpolation_;
    private final Pillar.Choice pillarChoice_;
    private YearOnYearInflationSwap yyiis_;
    private final Handle<YieldTermStructure> nominalTermStructure_;
    private final RelinkableHandle<YoYInflationTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();

    public YearOnYearInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date maturity,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         YoYInflationIndex yii,
                                         CPI.InterpolationType interpolation,
                                         Handle<YieldTermStructure> nominalTermStructure) {
        this(quote, swapObsLag, null, maturity, calendar, paymentConvention,
                dayCounter, yii, interpolation, nominalTermStructure,
                Pillar.Choice.LastRelevantDate, null);
    }

    public YearOnYearInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date maturity,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         YoYInflationIndex yii,
                                         CPI.InterpolationType interpolation,
                                         Handle<YieldTermStructure> nominalTermStructure,
                                         Pillar.Choice pillar,
                                         Date customPillarDate) {
        this(quote, swapObsLag, null, maturity, calendar, paymentConvention,
                dayCounter, yii, interpolation, nominalTermStructure,
                pillar, customPillarDate);
    }

    public YearOnYearInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date startDate,
                                         Date endDate,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         YoYInflationIndex yii,
                                         CPI.InterpolationType interpolation,
                                         Handle<YieldTermStructure> nominalTermStructure) {
        this(quote, swapObsLag, startDate, endDate, calendar, paymentConvention,
                dayCounter, yii, interpolation, nominalTermStructure,
                Pillar.Choice.LastRelevantDate, null);
    }

    public YearOnYearInflationSwapHelper(Handle<Quote> quote,
                                         Period swapObsLag,
                                         Date startDate,
                                         Date endDate,
                                         Calendar calendar,
                                         BusinessDayConvention paymentConvention,
                                         DayCounter dayCounter,
                                         YoYInflationIndex yii,
                                         CPI.InterpolationType interpolation,
                                         Handle<YieldTermStructure> nominalTermStructure,
                                         Pillar.Choice pillar,
                                         Date customPillarDate) {
        super(quote, startDate == null || startDate.serialNumber() == 0);
        this.swapObsLag_ = swapObsLag;
        this.startDate_ = startDate == null ? new Date() : startDate.copy();
        this.maturity_ = endDate.copy();
        this.calendar_ = calendar;
        this.paymentConvention_ = paymentConvention;
        this.dayCounter_ = dayCounter;
        this.interpolation_ = interpolation;
        this.pillarChoice_ = pillar;
        this.nominalTermStructure_ = nominalTermStructure;

        yii_ = yii.clone(termStructureHandle_);
        // We want to be notified of changes of fixings, but we don't
        // want notifications from termStructureHandle_ (they would
        // interfere with bootstrapping.)
        yii_.unregisterWith(termStructureHandle_.get());

        Inflation.InflationPeriod fixingPeriod =
                Inflation.inflationPeriod(maturity_.substract(swapObsLag_),
                        yii_.frequency());

        if (CPI.isInterpolated(interpolation_, yii_)) {
            earliestDate_ = fixingPeriod.first;
            latestDate_ = fixingPeriod.second.add(1);

            switch (pillarChoice_) {
                case MaturityDate:
                    pillarDate_ = latestDate_;
                    break;
                case LastRelevantDate: {
                    Date weightDate = isEmpty(startDate_) ? maturity_ : startDate_;
                    Inflation.InflationPeriod weightPeriod =
                            Inflation.inflationPeriod(weightDate,
                                    yii_.frequency());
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
        if (CPI.isInterpolated(interpolation_, yii_)) {
            Period pShift = new Period(yii_.frequency());
            QL_REQUIRE(TimeUtils.geq(TimeUtils.subtract(swapObsLag_, pShift),
                            yii_.availabilityLag()),
                    "inconsistency between swap observation lag "
                            + swapObsLag_ + ", index period " + pShift
                            + " and index availability "
                            + yii_.availabilityLag()
                            + ": need (obsLag-index period) >= availLag");
        }

        registerWith(yii_);
        registerWith(nominalTermStructure_.get());
        initializeDates();
    }

    private static boolean isEmpty(Date d) {
        return d == null || d.serialNumber() == 0;
    }

    @Override
    public double impliedQuote() {
        yyiis_.deepUpdate();
        return yyiis_.fairRate();
    }

    @Override
    protected void initializeDates() {
        // always works because tenor is always 1 year so
        // no problem with different days-in-month
        Schedule fixedSchedule = new MakeSchedule()
                .from(updateDates_ ? evaluationDate_ : startDate_)
                .to(maturity_)
                .withTenor(new Period(1, jquant.time.TimeUnit.YEARS))
                .withConvention(BusinessDayConvention.UNADJUSTED)
                .withCalendar(calendar_) // fixed leg gets cal from sched
                .backwards()
                .toSchedule();
        Schedule yoySchedule = fixedSchedule;

        yyiis_ = new YearOnYearInflationSwap(
                Swap.Type.Payer, 1.0, fixedSchedule, 0.0, dayCounter_,
                yoySchedule, yii_, swapObsLag_, interpolation_,
                0.0, dayCounter_, calendar_, paymentConvention_);

        // The instrument takes a standard discounting swap engine.
        // The inflation-related work is done by the coupons.
        yyiis_.setPricingEngine(new DiscountingMultiLegSwapEngine(nominalTermStructure_));
    }

    @Override
    public void setTermStructure(YoYInflationTermStructure y) {
        // do not set the relinkable handle as an observer -
        // force recalculation when needed
        termStructureHandle_.linkTo(y, false);
        super.setTermStructure(y);
    }

    public YearOnYearInflationSwap swap() {
        return yyiis_;
    }
}
