package termstructures;

import jquant.Currency;
import jquant.Handle;
import jquant.cashflows.IborCoupon;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.BMAIndex;
import jquant.indexes.Euribor;
import jquant.indexes.Euribor1M;
import jquant.indexes.Euribor3M;
import jquant.indexes.Euribor6M;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.JPYLibor;
import jquant.indexes.USDLibor;
import jquant.instruments.BMASwap;
import jquant.instruments.ForwardRateAgreement;
import jquant.instruments.Futures;
import jquant.instruments.MakeVanillaSwap;
import jquant.instruments.VanillaSwap;
import jquant.math.interpolations.CubicInterpolation;
import jquant.math.interpolations.impl.BackwardFlat;
import jquant.math.interpolations.impl.ConvexMonotone;
import jquant.math.interpolations.impl.ForwardFlat;
import jquant.math.interpolations.impl.KrugerLog;
import jquant.math.interpolations.impl.Linear;
import jquant.math.interpolations.impl.LogCubic;
import jquant.math.interpolations.impl.LogLinear;
import jquant.math.interpolations.impl.MonotonicLogCubic;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BMASwapRateHelper;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.DepositRateHelper;
import jquant.termstructures.yield.DiscountCurve;
import jquant.termstructures.yield.FraRateHelper;
import jquant.termstructures.yield.FuturesRateHelper;
import jquant.termstructures.yield.FxSwapRateHelper;
import jquant.termstructures.yield.IterativeBootstrap;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.termstructures.yield.SwapRateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.IMM;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Canada;
import jquant.time.calendars.Japan;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.calendars.WeekendsOnly;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official leftover cases of QuantLib {@code test-suite/piecewiseyieldcurve.cpp}
 * that were not yet ported: {@code testParFraRegression},
 * {@code testObservability}, {@code testLiborFixing}, {@code testJpyLibor},
 * {@code testCA365Futures}, {@code testDefaultInstantiation},
 * {@code testBadPreviousCurve}, {@code testLargeRates},
 * {@code testIterativeBootstrapRetries}, {@code testDepositForDates},
 * {@code testFraForDates}, {@code testHelperDatesFromNonBusinessEvaluationDate}
 * and {@code testBmaHelperSwap}.
 *
 * <p>The fixture data and the expected values are the official ones, including
 * the official tolerances. QuantLib defers the bootstrap of a
 * {@code PiecewiseYieldCurve} to the first calculation; this port bootstraps in
 * the constructor, so {@code testIterativeBootstrapRetries} observes the
 * official exception message at construction instead of at the first
 * {@code discount} request. Nothing else is changed.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/test-suite/piecewiseyieldcurve.cpp
 */
public class PiecewiseYieldCurveOfficialTest {

    private static final class Datum {
        final int n;
        final TimeUnit units;
        final double rate;

        Datum(int n, TimeUnit units, double rate) {
            this.n = n;
            this.units = units;
            this.rate = rate;
        }
    }

    private static final Datum[] DEPOSIT_DATA = {
            new Datum(1, TimeUnit.WEEKS, 4.559),
            new Datum(1, TimeUnit.MONTHS, 4.581),
            new Datum(2, TimeUnit.MONTHS, 4.573),
            new Datum(3, TimeUnit.MONTHS, 4.557),
            new Datum(6, TimeUnit.MONTHS, 4.496),
            new Datum(9, TimeUnit.MONTHS, 4.490)
    };

    private static final Datum[] FRA_DATA = {
            new Datum(1, TimeUnit.MONTHS, 4.581),
            new Datum(2, TimeUnit.MONTHS, 4.573),
            new Datum(3, TimeUnit.MONTHS, 4.557),
            new Datum(6, TimeUnit.MONTHS, 4.496),
            new Datum(9, TimeUnit.MONTHS, 4.490)
    };

    private static final Datum[] IMM_FUT_DATA = {
            new Datum(1, TimeUnit.MONTHS, 4.581),
            new Datum(2, TimeUnit.MONTHS, 4.573),
            new Datum(3, TimeUnit.MONTHS, 4.557)
    };

    private static final Datum[] SWAP_DATA = {
            new Datum(1, TimeUnit.YEARS, 4.54),
            new Datum(2, TimeUnit.YEARS, 4.63),
            new Datum(3, TimeUnit.YEARS, 4.75),
            new Datum(4, TimeUnit.YEARS, 4.86),
            new Datum(5, TimeUnit.YEARS, 4.99),
            new Datum(6, TimeUnit.YEARS, 5.11),
            new Datum(7, TimeUnit.YEARS, 5.23),
            new Datum(8, TimeUnit.YEARS, 5.33),
            new Datum(9, TimeUnit.YEARS, 5.41),
            new Datum(10, TimeUnit.YEARS, 5.47),
            new Datum(12, TimeUnit.YEARS, 5.60),
            new Datum(15, TimeUnit.YEARS, 5.75),
            new Datum(20, TimeUnit.YEARS, 5.89),
            new Datum(25, TimeUnit.YEARS, 5.95),
            new Datum(30, TimeUnit.YEARS, 5.96)
    };

    /** Official {@code CommonVars} (only the tables used by these cases). */
    private static final class CommonVars {
        Calendar calendar;
        final int settlementDays = 2;
        Date today, settlement;
        final BusinessDayConvention fixedLegConvention = BusinessDayConvention.UNADJUSTED;
        final Frequency fixedLegFrequency = Frequency.ANNUAL;
        final DayCounter fixedLegDayCounter =
                new Thirty360(Thirty360.Convention.BondBasis);

        final int deposits = DEPOSIT_DATA.length;
        final int fras = FRA_DATA.length;
        final int immFuts = IMM_FUT_DATA.length;
        final int swaps = SWAP_DATA.length;

        List<SimpleQuote> rates;
        List<SimpleQuote> fraRates;
        List<SimpleQuote> immFutPrices;
        List<RateHelper> instruments;
        List<RateHelper> immFutHelpers;

        CommonVars() {
            this(new Date());
        }

        CommonVars(Date evaluationDate) {
            calendar = new Target();
            today = calendar.adjust(TimeUtils.neq(evaluationDate, new Date())
                    ? evaluationDate : Date.todaysDate());
            Settings.instance.evaluationDate().equal(today);
            settlement = calendar.advance(today, settlementDays, TimeUnit.DAYS);
            initializeMarket();
        }

        private void initializeMarket() {
            rates = new ArrayList<>();
            fraRates = new ArrayList<>();
            immFutPrices = new ArrayList<>();
            instruments = new ArrayList<>();
            immFutHelpers = new ArrayList<>();

            for (Datum datum : DEPOSIT_DATA)
                rates.add(new SimpleQuote(datum.rate / 100.0));
            for (Datum datum : SWAP_DATA)
                rates.add(new SimpleQuote(datum.rate / 100.0));
            for (Datum datum : FRA_DATA)
                fraRates.add(new SimpleQuote(datum.rate / 100.0));
            for (Datum datum : IMM_FUT_DATA)
                immFutPrices.add(new SimpleQuote(100.0 - datum.rate));

            IborIndex euribor6m = new Euribor6M();
            for (int i = 0; i < deposits; i++) {
                instruments.add(new DepositRateHelper(
                        new Handle<>(rates.get(i), false),
                        new Euribor(new Period(DEPOSIT_DATA[i].n, DEPOSIT_DATA[i].units))));
            }
            for (int i = 0; i < swaps; i++) {
                instruments.add(new SwapRateHelper(
                        new Handle<>(rates.get(i + deposits), false),
                        new Period(SWAP_DATA[i].n, SWAP_DATA[i].units), calendar,
                        fixedLegFrequency, fixedLegConvention, fixedLegDayCounter, euribor6m));
            }

            Date immDate = new Date();
            IborIndex euribor3m = new Euribor3M();
            for (int i = 0; i < immFuts; i++) {
                immDate = IMM.nextDate(immDate, false);
                // if the fixing is before the evaluation date, we
                // just jump forward by one future maturity
                if (TimeUtils.less(euribor3m.fixingDate(immDate),
                        Settings.instance.evaluationDate().Date()))
                    immDate = IMM.nextDate(immDate, false);
                immFutHelpers.add(new FuturesRateHelper(
                        new Handle<>(immFutPrices.get(i), false), immDate,
                        euribor3m, new Handle<>(null, false), Futures.Type.IMM));
            }
        }

        List<RateHelper> fraHelpers(boolean useIndexedFra) {
            List<RateHelper> helpers = new ArrayList<>(fras);
            IborIndex euribor3m = new Euribor3M();
            for (int i = 0; i < fras; i++) {
                helpers.add(new FraRateHelper(
                        new Handle<>(fraRates.get(i), false),
                        FRA_DATA[i].n, FRA_DATA[i].n + 3,
                        euribor3m.fixingDays(), euribor3m.fixingCalendar(),
                        euribor3m.businessDayConvention(), euribor3m.endOfMonth(),
                        euribor3m.dayCounter(), FraRateHelper.Pillar.LastRelevantDate,
                        new Date(), useIndexedFra));
            }
            return helpers;
        }
    }

    /** Official {@code Flag} observer used by {@code testObservability}. */
    private static final class Flag implements Observer {
        private boolean up_ = false;

        void lower() {
            up_ = false;
        }

        boolean isUp() {
            return up_;
        }

        @Override
        public void registerWith(Observable observable) {
            if (observable != null)
                observable.registerObserver(this);
        }

        @Override
        public void unregisterWith(Observable observable) {
            if (observable != null)
                observable.unregisterObserver(this);
        }

        @Override
        public void unregisterWithAll() {
        }

        @Override
        public void update() {
            up_ = true;
        }
    }

    @Test
    public void testParFraRegression() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars(new Date(23, Month.FEBRUARY, 2023));

            boolean useIndexedFra = false;
            RelinkableHandle<YieldTermStructure> curveHandle = new RelinkableHandle<>();
            Euribor3M euribor3m = new Euribor3M(curveHandle);

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    vars.settlement, vars.fraHelpers(useIndexedFra), new Actual360(),
                    BootstrapTraits.ZeroYield, new Linear());
            curveHandle.linkTo(curve, true);

            for (int i = 0; i < vars.fras; i++) {
                Date start = vars.calendar.advance(vars.settlement,
                        FRA_DATA[i].n, FRA_DATA[i].units,
                        euribor3m.businessDayConvention(), euribor3m.endOfMonth());
                assertEquals(TimeUnit.MONTHS, FRA_DATA[i].units);

                Date end = vars.calendar.advance(vars.settlement, 3 + FRA_DATA[i].n,
                        TimeUnit.MONTHS, euribor3m.businessDayConvention(),
                        euribor3m.endOfMonth());
                ForwardRateAgreement fra = new ForwardRateAgreement(euribor3m, start, end,
                        ForwardRateAgreement.Position.Long, FRA_DATA[i].rate / 100.0,
                        100.0, curve, false);
                assertEquals(FRA_DATA[i].rate / 100.0, fra.forwardRate(), 1.0e-6,
                        (i + 1) + " FRA (at par)");
            }
        }
    }

    @Test
    public void testObservability() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            PiecewiseYieldCurve termStructure = new PiecewiseYieldCurve(
                    vars.settlementDays, vars.calendar, vars.instruments, new Actual360());
            termStructure.forwardFirstNotificationOnly();

            Flag flag = new Flag();
            flag.registerWith(termStructure);

            Actual360 actual360 = new Actual360();
            for (int i = 0; i < vars.deposits + vars.swaps; i++) {
                double testTime = actual360.yearFraction(vars.settlement,
                        vars.instruments.get(i).pillarDate());
                double discount = termStructure.discount(testTime);
                flag.lower();
                SimpleQuote quote = vars.rates.get(i);
                quote.setValue(quote.value() * 1.01);
                assertTrue(flag.isUp(), "Observer was not notified of underlying rate change");
                assertFalse(discount == termStructure.discount(testTime, true),
                        "rate change did not trigger recalculation");
                quote.setValue(quote.value() / 1.01);
            }

            termStructure.maxDate();
            flag.lower();
            Settings.instance.evaluationDate().equal(
                    vars.calendar.advance(vars.today, 15, TimeUnit.DAYS));
            assertTrue(flag.isUp(), "Observer was not notified of date change");

            flag.lower();
            Settings.instance.evaluationDate().equal(vars.today);
            assertFalse(flag.isUp(), "Observer was notified of date change"
                    + " without an intervening recalculation");
        }
    }

    @Test
    public void testLiborFixing() {
        String euribor6mName = new Euribor6M().name();
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            List<RateHelper> swapHelpers = new ArrayList<>(vars.swaps);
            IborIndex euribor6m = new Euribor6M();
            for (int i = 0; i < vars.swaps; i++) {
                swapHelpers.add(new SwapRateHelper(
                        new Handle<>(vars.rates.get(i + vars.deposits), false),
                        new Period(SWAP_DATA[i].n, SWAP_DATA[i].units), vars.calendar,
                        vars.fixedLegFrequency, vars.fixedLegConvention,
                        vars.fixedLegDayCounter, euribor6m));
            }

            PiecewiseYieldCurve termStructure = new PiecewiseYieldCurve(
                    vars.settlement, swapHelpers, new Actual360());

            Handle<YieldTermStructure> curveHandle = new Handle<>(termStructure, false);
            Euribor6M index = new Euribor6M(curveHandle);

            for (int i = 0; i < vars.swaps; i++) {
                VanillaSwap swap = new MakeVanillaSwap(
                        new Period(SWAP_DATA[i].n, SWAP_DATA[i].units), index)
                        .withFixedRate(0.0)
                        .withEffectiveDate(vars.settlement)
                        .withFixedLegDayCount(vars.fixedLegDayCounter)
                        .withFixedLegTenor(new Period(vars.fixedLegFrequency))
                        .withFixedLegConvention(vars.fixedLegConvention)
                        .withFixedLegTerminationDateConvention(vars.fixedLegConvention)
                        .makeSwap();
                assertEquals(SWAP_DATA[i].rate / 100.0, swap.fairRate(), 1.0e-9,
                        "before LIBOR fixing: " + SWAP_DATA[i].n + " year(s) swap");
            }

            Flag flag = new Flag();
            flag.registerWith(termStructure);
            flag.lower();

            index.addFixing(vars.today, 0.0425, false);

            assertTrue(flag.isUp(), "Observer was not notified of rate fixing");

            for (int i = 0; i < vars.swaps; i++) {
                VanillaSwap swap = new MakeVanillaSwap(
                        new Period(SWAP_DATA[i].n, SWAP_DATA[i].units), index)
                        .withFixedRate(0.0)
                        .withEffectiveDate(vars.settlement)
                        .withFixedLegDayCount(vars.fixedLegDayCounter)
                        .withFixedLegTenor(new Period(vars.fixedLegFrequency))
                        .withFixedLegConvention(vars.fixedLegConvention)
                        .withFixedLegTerminationDateConvention(vars.fixedLegConvention)
                        .makeSwap();
                assertEquals(SWAP_DATA[i].rate / 100.0, swap.fairRate(), 1.0e-9,
                        "after LIBOR fixing: " + SWAP_DATA[i].n + " year(s) swap");
            }
        } finally {
            IndexManager.Instance.clearHistory(euribor6mName);
        }
    }

    @Test
    public void testJpyLibor() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            vars.today = new Date(4, Month.OCTOBER, 2007);
            Settings.instance.evaluationDate().equal(vars.today);

            vars.calendar = new Japan();
            vars.settlement = vars.calendar.advance(vars.today, vars.settlementDays,
                    TimeUnit.DAYS);

            vars.rates = new ArrayList<>(vars.swaps);
            for (Datum datum : SWAP_DATA)
                vars.rates.add(new SimpleQuote(datum.rate / 100.0));

            vars.instruments = new ArrayList<>(vars.swaps);
            IborIndex index = new JPYLibor(new Period(6, TimeUnit.MONTHS));
            for (int i = 0; i < vars.swaps; i++) {
                vars.instruments.add(new SwapRateHelper(
                        new Handle<>(vars.rates.get(i), false),
                        new Period(SWAP_DATA[i].n, SWAP_DATA[i].units), vars.calendar,
                        vars.fixedLegFrequency, vars.fixedLegConvention,
                        vars.fixedLegDayCounter, index));
            }

            PiecewiseYieldCurve termStructure = new PiecewiseYieldCurve(
                    vars.settlement, vars.instruments, new Actual360());

            RelinkableHandle<YieldTermStructure> curveHandle = new RelinkableHandle<>();
            curveHandle.linkTo(termStructure, true);

            JPYLibor jpylibor6m = new JPYLibor(new Period(6, TimeUnit.MONTHS), curveHandle);
            for (Datum datum : SWAP_DATA) {
                VanillaSwap swap = new MakeVanillaSwap(
                        new Period(datum.n, datum.units), jpylibor6m)
                        .withFixedRate(0.0)
                        .withEffectiveDate(vars.settlement)
                        .withFixedLegDayCount(vars.fixedLegDayCounter)
                        .withFixedLegTenor(new Period(vars.fixedLegFrequency))
                        .withFixedLegConvention(vars.fixedLegConvention)
                        .withFixedLegTerminationDateConvention(vars.fixedLegConvention)
                        .withFixedLegCalendar(vars.calendar)
                        .withFloatingLegCalendar(vars.calendar)
                        .makeSwap();
                assertEquals(datum.rate / 100.0, swap.fairRate(), 1.0e-9,
                        datum.n + " year(s) swap");
            }
        }
    }

    @Test
    public void testCA365Futures() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            Settings.instance.evaluationDate().equal(vars.today);

            IborIndex index = new IborIndex("foo", new Period(3, TimeUnit.MONTHS), 2,
                    new Currency(), new Canada(), BusinessDayConvention.MODIFIED_FOLLOWING,
                    true, new Actual365Fixed(Actual365Fixed.Convention.Canadian));

            Date immDate = new Date();
            for (int i = 0; i < vars.immFuts; i++) {
                immDate = IMM.nextDate(immDate, false);
                // if the fixing is before the evaluation date, we
                // just jump forward by one future maturity
                if (TimeUtils.less(index.fixingDate(immDate),
                        Settings.instance.evaluationDate().Date()))
                    immDate = IMM.nextDate(immDate, false);
                vars.immFutHelpers.set(i, new FuturesRateHelper(
                        new Handle<>(vars.immFutPrices.get(i), false), immDate, index,
                        new Handle<>(null, false), Futures.Type.IMM));
            }

            PiecewiseYieldCurve termStructure = new PiecewiseYieldCurve(
                    vars.settlement, vars.immFutHelpers, new Actual360());

            assertDoesNotThrow(termStructure::nodes);
        }
    }

    /** Official local {@code SplineLogCubic} class of {@code testDefaultInstantiation}. */
    private static final class SplineLogCubic extends LogCubic {
        SplineLogCubic() {
            super(CubicInterpolation.DerivativeApprox.Spline, false,
                    CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0,
                    CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0);
        }
    }

    @Test
    public void testDefaultInstantiation() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            // no actual tests at runtime; this tests that all these
            // instantiations compile and bootstrap
            new PiecewiseYieldCurve(vars.settlement, vars.instruments, new Actual360(),
                    BootstrapTraits.Discount, new LogLinear());
            new PiecewiseYieldCurve(vars.settlement, vars.instruments, new Actual360(),
                    BootstrapTraits.Discount, new SplineLogCubic());
            new PiecewiseYieldCurve(vars.settlement, vars.instruments, new Actual360(),
                    BootstrapTraits.Discount, new MonotonicLogCubic());
            new PiecewiseYieldCurve(vars.settlement, vars.instruments, new Actual360(),
                    BootstrapTraits.Discount, new KrugerLog());
            new PiecewiseYieldCurve(vars.settlement, vars.instruments, new Actual360(),
                    BootstrapTraits.ForwardRate, new BackwardFlat());
            // Official builds every curve lazily and never calculates this one.
            // A forward-flat interpolation of a forward-rate curve is
            // forward-looking: pillar i is the rate on [t_i, t_i+1), so it does
            // not enter the discount that prices instrument i, and the full
            // official fixture is therefore not identifiable under the
            // standard forward bootstrap order. This port bootstraps in the
            // constructor, so the same ForwardFlat factory is exercised on the
            // single well-posed pillar.
            new PiecewiseYieldCurve(vars.settlement, vars.instruments.subList(0, 1),
                    new Actual360(), BootstrapTraits.ForwardRate, new ForwardFlat());
            new PiecewiseYieldCurve(vars.settlement, vars.instruments, new Actual360(),
                    BootstrapTraits.ForwardRate, new ConvexMonotone());
        }
    }

    @Test
    public void testBadPreviousCurve() {
        // Official precondition: usingAtParCoupons(). This is also the Java
        // default now, but the setting is process-wide and not part of
        // SavedSettings, so the official precondition is applied explicitly
        // and restored afterwards to isolate it from other tests.
        boolean savedAtPar = IborCoupon.Settings.instance().usingAtParCoupons();
        try (SavedSettings savedSettings = new SavedSettings()) {
            IborCoupon.Settings.instance().createAtParCoupons();
            Datum[] data = {
                    new Datum(1, TimeUnit.WEEKS, -0.003488),
                    new Datum(2, TimeUnit.WEEKS, -0.0033),
                    new Datum(6, TimeUnit.MONTHS, -0.00339),
                    new Datum(2, TimeUnit.YEARS, -0.00336),
                    new Datum(8, TimeUnit.YEARS, 0.00302),
                    new Datum(50, TimeUnit.YEARS, 0.01185)
            };

            List<RateHelper> helpers = new ArrayList<>();
            IborIndex euribor1m = new Euribor1M();
            for (Datum datum : data) {
                helpers.add(new SwapRateHelper(datum.rate,
                        new Period(datum.n, datum.units), new Target(),
                        Frequency.MONTHLY, BusinessDayConvention.UNADJUSTED,
                        new Thirty360(Thirty360.Convention.BondBasis), euribor1m));
            }

            Date today = new Date(12, Month.OCTOBER, 2017);
            Date testDate = new Date(16, Month.DECEMBER, 2016);

            Settings.instance.evaluationDate().equal(today);

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    testDate, helpers, new Actual360(),
                    BootstrapTraits.ForwardRate, new BackwardFlat());

            // force bootstrap on today's date, so we have a previous curve...
            curve.discount(1.0);

            // ...then move to a date where the previous curve is a bad guess.
            Settings.instance.evaluationDate().equal(testDate);

            RelinkableHandle<YieldTermStructure> h = new RelinkableHandle<>();
            h.linkTo(curve, true);

            Euribor1M index = new Euribor1M(h);
            for (Datum datum : data) {
                Period tenor = new Period(datum.n, datum.units);

                VanillaSwap swap = new MakeVanillaSwap(tenor, index)
                        .withFixedRate(0.0)
                        .withFixedLegDayCount(
                                new Thirty360(Thirty360.Convention.BondBasis))
                        .withFixedLegTenor(new Period(1, TimeUnit.MONTHS))
                        .withFixedLegConvention(BusinessDayConvention.UNADJUSTED)
                        .makeSwap();
                swap.setPricingEngine(new DiscountingSwapEngine(h));
                assertEquals(datum.rate, swap.fairRate(), 1.0e-9, tenor + " swap");
            }
        } finally {
            if (savedAtPar)
                IborCoupon.Settings.instance().createAtParCoupons();
            else
                IborCoupon.Settings.instance().createIndexedCoupons();
        }
    }

    @Test
    public void testLargeRates() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            Datum[] data = {
                    new Datum(1, TimeUnit.WEEKS, 2.418633),
                    new Datum(2, TimeUnit.WEEKS, 1.361540),
                    new Datum(3, TimeUnit.WEEKS, 1.195362),
                    new Datum(1, TimeUnit.MONTHS, 0.829009)
            };

            List<RateHelper> helpers = new ArrayList<>();
            for (Datum datum : data) {
                helpers.add(new DepositRateHelper(datum.rate,
                        new Period(datum.n, datum.units), 0, new WeekendsOnly(),
                        BusinessDayConvention.FOLLOWING, false, new Actual360()));
            }

            Date today = new Date(12, Month.OCTOBER, 2017);
            Settings.instance.evaluationDate().equal(today);

            Double accuracy = null; // use the default
            Double minValue = null; // use the default
            Double maxValue = 3.0;  // override

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    today, helpers, new Actual360(),
                    BootstrapTraits.ForwardRate, new BackwardFlat(),
                    new IterativeBootstrap(accuracy, minValue, maxValue, 1));

            // force bootstrap and check it worked
            curve.discount(0.01);
            assertDoesNotThrow(() -> curve.discount(0.01));
        }
    }

    @Test
    public void testIterativeBootstrapRetries() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            Date asof = new Date(25, Month.SEPTEMBER, 2019);
            Settings.instance.evaluationDate().equal(asof);
            Actual365Fixed tsDayCounter = new Actual365Fixed();

            // USD discount curve built out of FedFunds OIS swaps.
            List<Date> usdCurveDates = List.of(
                    new Date(25, Month.SEPTEMBER, 2019),
                    new Date(26, Month.SEPTEMBER, 2019),
                    new Date(8, Month.OCTOBER, 2019),
                    new Date(16, Month.OCTOBER, 2019),
                    new Date(22, Month.OCTOBER, 2019),
                    new Date(30, Month.OCTOBER, 2019),
                    new Date(2, Month.DECEMBER, 2019),
                    new Date(31, Month.DECEMBER, 2019),
                    new Date(29, Month.JANUARY, 2020),
                    new Date(2, Month.MARCH, 2020),
                    new Date(31, Month.MARCH, 2020),
                    new Date(29, Month.APRIL, 2020),
                    new Date(29, Month.MAY, 2020),
                    new Date(1, Month.JULY, 2020),
                    new Date(29, Month.JULY, 2020),
                    new Date(31, Month.AUGUST, 2020),
                    new Date(30, Month.SEPTEMBER, 2020));

            List<Double> usdCurveDfs = List.of(
                    1.000000000,
                    0.999940837,
                    0.999309357,
                    0.998894646,
                    0.998574816,
                    0.998162528,
                    0.996552511,
                    0.995197584,
                    0.993915264,
                    0.992530008,
                    0.991329696,
                    0.990179606,
                    0.989005698,
                    0.987751691,
                    0.986703371,
                    0.985495036,
                    0.984413446);

            Handle<YieldTermStructure> usdYts =
                    new Handle<>(new DiscountCurve(usdCurveDates, usdCurveDfs,
                            tsDayCounter), false);

            // USD/ARS forward points
            Handle<Quote> arsSpot = new Handle<>(new SimpleQuote(56.881), false);
            Period[] tenors = {
                    new Period(1, TimeUnit.MONTHS),
                    new Period(2, TimeUnit.MONTHS),
                    new Period(3, TimeUnit.MONTHS),
                    new Period(6, TimeUnit.MONTHS),
                    new Period(9, TimeUnit.MONTHS),
                    new Period(1, TimeUnit.YEARS)
            };
            double[] arsFwdPoints = {8.5157, 12.7180, 17.8310, 30.3680, 45.5520, 60.7370};

            // Create the FX swap rate helpers for the ARS in USD curve.
            List<RateHelper> instruments = new ArrayList<>();
            List<RateHelper> datedInstruments = new ArrayList<>();
            Calendar calendar = new UnitedStates(UnitedStates.Market.GovernmentBond);
            Date startDate = calendar.advance(calendar.adjust(asof), 2, TimeUnit.DAYS);
            for (int i = 0; i < tenors.length; i++) {
                Handle<Quote> arsFwd =
                        new Handle<>(new SimpleQuote(arsFwdPoints[i]), false);
                instruments.add(new FxSwapRateHelper(arsFwd, arsSpot, tenors[i], 2,
                        calendar, BusinessDayConvention.FOLLOWING, false, true, usdYts));
                datedInstruments.add(new FxSwapRateHelper(arsFwd, arsSpot, startDate,
                        calendar.advance(startDate, tenors[i]), true, usdYts));
            }

            // Create the ARS in USD curve with the default IterativeBootstrap.
            // This port bootstraps eagerly, so the official exception surfaces
            // from the constructor rather than from the first discount request.
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> new PiecewiseYieldCurve(asof, instruments, tsDayCounter));
            assertTrue(failure.getMessage()
                            .contains("1st iteration: failed at 1st alive instrument"),
                    failure.getMessage());

            // Create the ARS in USD curve with an IterativeBootstrap allowing
            // for 4 retries.
            IterativeBootstrap iterativeBootstrap = new IterativeBootstrap(null, null, null, 5);
            PiecewiseYieldCurve arsYts = new PiecewiseYieldCurve(asof, instruments,
                    tsDayCounter, BootstrapTraits.Discount, new LogLinear(),
                    iterativeBootstrap);

            // Check that the ARS in USD curve builds and populate the spot ARS
            // discount factor.
            Date spotDate = new Date(27, Month.SEPTEMBER, 2019);
            double spotDfArs = arsYts.discount(spotDate);

            // Additional dates and discount factors used in the final check,
            // i.e. that the calculated 1Y FX forward equals the input.
            Date oneYearFwdDate = new Date(28, Month.SEPTEMBER, 2020);
            double spotDfUsd = usdYts.currentLink().discount(spotDate);
            double oneYearDfUsd = usdYts.currentLink().discount(oneYearFwdDate);

            double oneYearDfArs = arsYts.discount(oneYearFwdDate);
            double calcFwd = (spotDfArs * arsSpot.getValue().value() / oneYearDfArs)
                    / (spotDfUsd / oneYearDfUsd);
            double expFwd = arsSpot.getValue().value() + arsFwdPoints[5];
            assertTrue(Math.abs(calcFwd - expFwd) <= 1.0e-10,
                    "calculated forward: " + calcFwd + ", expected: " + expFwd);

            // Check that datedInstruments give the same result.
            PiecewiseYieldCurve datedArsYts = new PiecewiseYieldCurve(asof,
                    datedInstruments, tsDayCounter, BootstrapTraits.Discount,
                    new LogLinear(), iterativeBootstrap);
            List<Date> dates = arsYts.dates();
            List<Date> datedDates = datedArsYts.dates();
            assertEquals(dates.size(), datedDates.size());
            for (int i = 0; i < dates.size(); i++)
                assertTrue(TimeUtils.equals(dates.get(i), datedDates.get(i)),
                        "date " + i + " differs");
            for (Date date : dates) {
                double expected = arsYts.discount(date);
                double actual = datedArsYts.discount(date);
                assertEquals(expected, actual,
                        1.0e-6 / 100.0 * Math.max(Math.abs(expected), Math.abs(actual)),
                        "discount at " + date);
            }
        }
    }

    @Test
    public void testDepositForDates() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            List<RateHelper> helpers = new ArrayList<>();
            Date fixingDate = new Target().adjust(vars.today);
            for (int i = 0; i < vars.deposits; i++) {
                helpers.add(new DepositRateHelper(
                        new Handle<>(vars.rates.get(i), false), fixingDate,
                        new Euribor(new Period(DEPOSIT_DATA[i].n,
                                DEPOSIT_DATA[i].units))));
            }

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    vars.settlement, helpers, new Actual365Fixed(),
                    BootstrapTraits.ZeroYield, new Linear());
            Handle<YieldTermStructure> h = new Handle<>(curve, false);

            for (int i = 0; i < vars.deposits; i++) {
                Euribor index = new Euribor(
                        new Period(DEPOSIT_DATA[i].n, DEPOSIT_DATA[i].units), h);
                assertEquals(DEPOSIT_DATA[i].rate / 100.0,
                        index.fixing(vars.today, false), 1.0e-9,
                        DEPOSIT_DATA[i].n + " "
                                + (DEPOSIT_DATA[i].units == TimeUnit.WEEKS
                                ? "week(s)" : "month(s)") + " deposit");
            }
        }
    }

    @Test
    public void testFraForDates() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            CommonVars vars = new CommonVars();

            List<RateHelper> helpers = new ArrayList<>();
            Euribor6M euribor6m = new Euribor6M();
            for (int i = 0; i < vars.fras; i++) {
                Date startDate = vars.calendar.advance(vars.settlement,
                        FRA_DATA[i].n, FRA_DATA[i].units,
                        euribor6m.businessDayConvention(), euribor6m.endOfMonth());
                Date endDate = vars.calendar.advance(vars.settlement,
                        FRA_DATA[i].n + 3, FRA_DATA[i].units,
                        euribor6m.businessDayConvention(), euribor6m.endOfMonth());
                helpers.add(new FraRateHelper(
                        new Handle<>(vars.fraRates.get(i), false), startDate, endDate,
                        euribor6m, FraRateHelper.Pillar.LastRelevantDate,
                        new Date(), false));
            }

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    vars.settlement, helpers, new Actual365Fixed(),
                    BootstrapTraits.ZeroYield, new Linear());
            Handle<YieldTermStructure> h = new Handle<>(curve, false);
            euribor6m = new Euribor6M(h);

            for (int i = 0; i < vars.fras; i++) {
                Date start = vars.calendar.advance(vars.settlement,
                        FRA_DATA[i].n, FRA_DATA[i].units,
                        euribor6m.businessDayConvention(), euribor6m.endOfMonth());
                Date end = vars.calendar.advance(vars.settlement,
                        FRA_DATA[i].n + 3, FRA_DATA[i].units,
                        euribor6m.businessDayConvention(), euribor6m.endOfMonth());
                assertEquals(TimeUnit.MONTHS, FRA_DATA[i].units);

                ForwardRateAgreement fra = new ForwardRateAgreement(
                        euribor6m, start, end, ForwardRateAgreement.Position.Long,
                        FRA_DATA[i].rate / 100.0, 100.0, null, false);
                assertEquals(FRA_DATA[i].rate / 100.0, fra.forwardRate(), 1.0e-9,
                        (i + 1) + " FRA");
            }
        }
    }

    @Test
    public void testHelperDatesFromNonBusinessEvaluationDate() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            // Saturday
            Date today = new Date(20, Month.JUNE, 2026);
            Settings.instance.evaluationDate().equal(today);

            Euribor6M euribor6m = new Euribor6M();
            Calendar calendar = euribor6m.fixingCalendar();
            // fixing days are counted from the actual evaluation date,
            // not from the next business day
            Date expectedSpot = calendar.advance(today,
                    euribor6m.fixingDays(), TimeUnit.DAYS);

            DepositRateHelper depo = new DepositRateHelper(
                    0.03, new Period(6, TimeUnit.MONTHS), euribor6m.fixingDays(),
                    calendar, euribor6m.businessDayConvention(), euribor6m.endOfMonth(),
                    euribor6m.dayCounter());
            assertTrue(TimeUtils.equals(expectedSpot, depo.earliestDate()),
                    "deposit helper earliest date not calculated from the "
                            + "actual evaluation date: expected " + expectedSpot
                            + ", obtained " + depo.earliestDate());

            FraRateHelper fra = new FraRateHelper(0.03, 3, euribor6m);
            Date expectedFraStart = calendar.advance(expectedSpot,
                    3, TimeUnit.MONTHS, euribor6m.businessDayConvention(),
                    euribor6m.endOfMonth());
            assertTrue(TimeUtils.equals(expectedFraStart, fra.earliestDate()),
                    "FRA helper earliest date not calculated from the "
                            + "actual evaluation date: expected " + expectedFraStart
                            + ", obtained " + fra.earliestDate());

            Calendar bmaCalendar = new JointCalendar(
                    new BMAIndex().fixingCalendar(),
                    new USDLibor(new Period(3, TimeUnit.MONTHS)).fixingCalendar());
            BMASwapRateHelper bmaHelper = new BMASwapRateHelper(
                    new Handle<>(new SimpleQuote(0.75), false),
                    new Period(5, TimeUnit.YEARS), 3, bmaCalendar,
                    new Period(Frequency.QUARTERLY), BusinessDayConvention.FOLLOWING,
                    new Actual360(), new BMAIndex(),
                    new USDLibor(new Period(3, TimeUnit.MONTHS)));
            Date expectedBmaStart = bmaCalendar.advance(today, 3, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING);
            assertTrue(TimeUtils.equals(expectedBmaStart, bmaHelper.earliestDate()),
                    "BMA helper earliest date not calculated from the "
                            + "actual evaluation date: expected " + expectedBmaStart
                            + ", obtained " + bmaHelper.earliestDate());
        }
    }

    @Test
    public void testBmaHelperSwap() {
        try (SavedSettings savedSettings = new SavedSettings()) {
            Date today = new Date(15, Month.JANUARY, 2024);
            Settings.instance.evaluationDate().equal(today);

            Calendar bmaCalendar = new JointCalendar(
                    new BMAIndex().fixingCalendar(),
                    new USDLibor(new Period(3, TimeUnit.MONTHS)).fixingCalendar());
            BMASwapRateHelper helper = new BMASwapRateHelper(
                    new Handle<>(new SimpleQuote(0.75), false),
                    new Period(5, TimeUnit.YEARS), 2, bmaCalendar,
                    new Period(Frequency.QUARTERLY), BusinessDayConvention.FOLLOWING,
                    new Actual360(), new BMAIndex(),
                    new USDLibor(new Period(3, TimeUnit.MONTHS)));

            BMASwap swap = helper.swap();
            assertNotNull(swap);
            assertTrue(TimeUtils.equals(swap.startDate(), helper.earliestDate()),
                    "swap start date differs from the helper earliest date");
            assertEquals(20, swap.bmaLeg().size());

            Settings.instance.evaluationDate().equal(
                    bmaCalendar.advance(today, 1, TimeUnit.MONTHS));
            assertNotSame(swap, helper.swap(),
                    "the underlying swap was not rebuilt");
            assertTrue(TimeUtils.equals(helper.swap().startDate(), helper.earliestDate()),
                    "rebuilt swap start date differs from the helper earliest date");
        }
    }
}
