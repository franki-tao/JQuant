package instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.ArithmeticAveragedOvernightIndexedCouponPricer;
import jquant.cashflows.CashflowUtil;
import jquant.cashflows.Coupon;
import jquant.cashflows.FloatingRateCouponPricer;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.RateAveraging;
import jquant.indexes.Aonia;
import jquant.indexes.Corra;
import jquant.indexes.Destr;
import jquant.indexes.Eonia;
import jquant.indexes.Estr;
import jquant.indexes.Euribor3M;
import jquant.indexes.FedFunds;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.Kofr;
import jquant.indexes.Nzocr;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Saron;
import jquant.indexes.Sofr;
import jquant.indexes.Sonia;
import jquant.indexes.Swestr;
import jquant.indexes.Tonar;
import jquant.instruments.MakeOIS;
import jquant.instruments.NonstandardSwap;
import jquant.instruments.OvernightIndexedSwap;
import jquant.instruments.Swap;
import jquant.math.ClosestRounding;
import jquant.math.Rounding;
import jquant.math.interpolations.impl.BackwardFlat;
import jquant.math.interpolations.impl.LogLinear;
import jquant.math.interpolations.impl.MonotonicLogCubic;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.DepositRateHelper;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.OISRateHelper;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.termstructures.yield.SwapRateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/overnightindexedswap.cpp} tests
 * (suite {@code OvernightIndexedSwapTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; messages are accumulated and the test fails at the end. Official
 * {@code BOOST_TEST_MESSAGE} is printed.
 */
public class OvernightIndexedSwapTest {

    private SavedSettings savedSettings;
    private Set<Observer> evalObserversAtStart;

    private final List<String> boostErrors = new ArrayList<>();

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
        evalObserversAtStart = snapshotEvalDateObservers();
    }

    @AfterEach
    void restoreSettings() {
        final Set<Observer> added = snapshotEvalDateObservers();
        if (evalObserversAtStart != null)
            added.removeAll(evalObserversAtStart);
        for (Observer o : added)
            o.unregisterWithAll();
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    @SuppressWarnings("unchecked")
    private static Set<Observer> snapshotEvalDateObservers() {
        final Object observable = Settings.instance.evaluationDate();
        Class<?> c = observable.getClass();
        while (c != null) {
            try {
                final Field f = c.getDeclaredField("observers");
                f.setAccessible(true);
                final Object v = f.get(observable);
                if (v instanceof Set) {
                    return new HashSet<>((Set<Observer>) v);
                }
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            c = c.getSuperclass();
        }
        return Set.of();
    }

    private void checkBoostErrors() {
        if (!boostErrors.isEmpty())
            fail(String.join("\n", boostErrors));
    }

    private static void message(String text) {
        System.out.println(text);
    }

    private static void setEvaluationDate(Date d) {
        Settings.instance.evaluationDate().equal(d);
    }

    /** Official {@code flatRate(date, rate, dayCounter)}. */
    private static Handle<YieldTermStructure> flatRate(Date date,
                                                       double rate,
                                                       DayCounter dayCounter) {
        return new Handle<>(new FlatForward(date, rate, dayCounter), true);
    }

    /** Official {@code flatRate(rate, dayCounter)} (settlement days 0). */
    private static Handle<YieldTermStructure> flatRate(double rate,
                                                       DayCounter dayCounter) {
        return new Handle<>(new FlatForward(0, new NullCalendar(), rate, dayCounter), true);
    }

    /** Placeholder for the official default-constructed (empty) {@code Calendar}. */
    private static final Calendar EMPTY_CALENDAR = new Calendar() {
    };

    private void check(boolean condition, String text) {
        if (!condition)
            boostErrors.add(text);
    }

    /** Official {@code BOOST_CHECK_NO_THROW}. */
    private void checkNoThrow(Runnable body, String text) {
        try {
            body.run();
        } catch (RuntimeException e) {
            boostErrors.add(text + "\n    exception: " + e);
        }
    }

    private void checkExpectedMessage(Runnable body, String expected) {
        try {
            body.run();
        } catch (RuntimeException e) {
            if (e.getMessage() == null || !e.getMessage().contains(expected))
                boostErrors.add("wrong exception message\n    expected: " + expected
                        + "\n    obtained: " + e.getMessage());
            return;
        }
        boostErrors.add("expected exception with message '" + expected + "' not thrown");
    }

    private void checkDateEquals(Date calculated, Date expected, String label) {
        if (!TimeUtils.equals(calculated, expected))
            boostErrors.add(label + "\n    calculated: " + calculated
                    + "\n    expected:   " + expected);
    }

    private void checkDateListEquals(List<Date> calculated,
                                     List<Date> expected,
                                     String label) {
        if (calculated.size() != expected.size()) {
            boostErrors.add(label + " size mismatch\n    calculated: " + calculated.size()
                    + "\n    expected:   " + expected.size());
            return;
        }
        for (int i = 0; i < expected.size(); ++i)
            if (!TimeUtils.equals(calculated.get(i), expected.get(i)))
                boostErrors.add(label + " date mismatch at " + i
                        + "\n    calculated: " + calculated.get(i)
                        + "\n    expected:   " + expected.get(i));
    }

    /** Official test utility {@code Flag}. */
    private static final class Flag implements Observer {
        private boolean up_ = false;
        private final Set<Observable> observables_ = new HashSet<>();

        @Override
        public void registerWith(Observable observable) {
            observable.registerObserver(this);
            observables_.add(observable);
        }

        @Override
        public void unregisterWith(Observable observable) {
            observable.unregisterObserver(this);
            observables_.remove(observable);
        }

        @Override
        public void unregisterWithAll() {
            for (Observable observable : observables_)
                observable.unregisterObserver(this);
            observables_.clear();
        }

        void lower() {
            up_ = false;
        }

        boolean isUp() {
            return up_;
        }

        @Override
        public void update() {
            up_ = true;
        }
    }

    // ------------------------------------------------------------------
    // Official data
    // ------------------------------------------------------------------

    private static final class Datum {
        final int settlementDays;
        final int n;
        final TimeUnit unit;
        final double rate;

        Datum(int settlementDays, int n, TimeUnit unit, double rate) {
            this.settlementDays = settlementDays;
            this.n = n;
            this.unit = unit;
            this.rate = rate;
        }
    }

    private static final Datum[] depositData = {
            new Datum(0, 1, TimeUnit.DAYS, 1.10),
            new Datum(1, 1, TimeUnit.DAYS, 1.10),
            new Datum(2, 1, TimeUnit.WEEKS, 1.40),
            new Datum(2, 2, TimeUnit.WEEKS, 1.50),
            new Datum(2, 1, TimeUnit.MONTHS, 1.70),
            new Datum(2, 2, TimeUnit.MONTHS, 1.90),
            new Datum(2, 3, TimeUnit.MONTHS, 2.05),
            new Datum(2, 4, TimeUnit.MONTHS, 2.08),
            new Datum(2, 5, TimeUnit.MONTHS, 2.11),
            new Datum(2, 6, TimeUnit.MONTHS, 2.13)
    };

    private static final Datum[] estrSwapData = {
            new Datum(2, 1, TimeUnit.WEEKS, 1.245),
            new Datum(2, 2, TimeUnit.WEEKS, 1.269),
            new Datum(2, 3, TimeUnit.WEEKS, 1.277),
            new Datum(2, 1, TimeUnit.MONTHS, 1.281),
            new Datum(2, 2, TimeUnit.MONTHS, 1.18),
            new Datum(2, 3, TimeUnit.MONTHS, 1.143),
            new Datum(2, 4, TimeUnit.MONTHS, 1.125),
            new Datum(2, 5, TimeUnit.MONTHS, 1.116),
            new Datum(2, 6, TimeUnit.MONTHS, 1.111),
            new Datum(2, 7, TimeUnit.MONTHS, 1.109),
            new Datum(2, 8, TimeUnit.MONTHS, 1.111),
            new Datum(2, 9, TimeUnit.MONTHS, 1.117),
            new Datum(2, 10, TimeUnit.MONTHS, 1.129),
            new Datum(2, 11, TimeUnit.MONTHS, 1.141),
            new Datum(2, 12, TimeUnit.MONTHS, 1.153),
            new Datum(2, 15, TimeUnit.MONTHS, 1.218),
            new Datum(2, 18, TimeUnit.MONTHS, 1.308),
            new Datum(2, 21, TimeUnit.MONTHS, 1.407),
            new Datum(2, 2, TimeUnit.YEARS, 1.510),
            new Datum(2, 3, TimeUnit.YEARS, 1.916),
            new Datum(2, 4, TimeUnit.YEARS, 2.254),
            new Datum(2, 5, TimeUnit.YEARS, 2.523),
            new Datum(2, 6, TimeUnit.YEARS, 2.746),
            new Datum(2, 7, TimeUnit.YEARS, 2.934),
            new Datum(2, 8, TimeUnit.YEARS, 3.092),
            new Datum(2, 9, TimeUnit.YEARS, 3.231),
            new Datum(2, 10, TimeUnit.YEARS, 3.380),
            new Datum(2, 11, TimeUnit.YEARS, 3.457),
            new Datum(2, 12, TimeUnit.YEARS, 3.544),
            new Datum(2, 15, TimeUnit.YEARS, 3.702),
            new Datum(2, 20, TimeUnit.YEARS, 3.703),
            new Datum(2, 25, TimeUnit.YEARS, 3.541),
            new Datum(2, 30, TimeUnit.YEARS, 3.369)
    };

    /** Official {@code CommonVars}. */
    private class CommonVars {
        Date today;
        Date settlement;
        Swap.Type type;
        double nominal;
        Calendar calendar;
        int settlementDays;

        Period fixedEstrPeriod;
        Period floatingEstrPeriod;
        DayCounter fixedEstrDayCount;
        BusinessDayConvention fixedEstrConvention;
        BusinessDayConvention floatingEstrConvention;
        Estr estrIndex;
        RelinkableHandle<YieldTermStructure> estrTermStructure = new RelinkableHandle<>();

        Frequency fixedSwapFrequency;
        DayCounter fixedSwapDayCount;
        BusinessDayConvention fixedSwapConvention;
        IborIndex swapIndex;
        RelinkableHandle<YieldTermStructure> swapTermStructure = new RelinkableHandle<>();

        CommonVars() {
            type = Swap.Type.Payer;
            settlementDays = 2;
            nominal = 100.0;
            fixedEstrConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
            floatingEstrConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
            fixedEstrPeriod = new Period(1, TimeUnit.YEARS);
            floatingEstrPeriod = new Period(1, TimeUnit.YEARS);
            fixedEstrDayCount = new Actual360();
            estrIndex = new Estr(estrTermStructure);
            fixedSwapConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
            fixedSwapFrequency = Frequency.ANNUAL;
            fixedSwapDayCount = new Thirty360(Thirty360.Convention.BondBasis);
            swapIndex = new Euribor3M(swapTermStructure);
            calendar = estrIndex.fixingCalendar();
            today = new Date(5, Month.FEBRUARY, 2009);
            setEvaluationDate(today);
            settlement = calendar.advance(today, settlementDays * 1, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING);
            estrTermStructure.linkTo(
                    new FlatForward(today, 0.05, new Actual365Fixed()), true);
        }

        OvernightIndexedSwap makeSwap(Period length,
                                      Double fixedRate,
                                      double spread,
                                      boolean telescopicValueDates) {
            return makeSwap(length, fixedRate, spread, telescopicValueDates, null);
        }

        OvernightIndexedSwap makeSwap(Period length,
                                      Double fixedRate,
                                      double spread,
                                      boolean telescopicValueDates,
                                      Date effectiveDate) {
            return makeSwap(length, fixedRate, spread, telescopicValueDates,
                    effectiveDate, 0, RateAveraging.Compound, null);
        }

        OvernightIndexedSwap makeSwap(Period length,
                                      Double fixedRate,
                                      double spread,
                                      boolean telescopicValueDates,
                                      Date effectiveDate,
                                      int paymentLag,
                                      RateAveraging averagingMethod,
                                      Integer roundingPrecision) {
            MakeOIS builder = new MakeOIS(length, estrIndex);
            if (fixedRate != null)
                builder = builder.withFixedRate(fixedRate);
            builder = builder
                    .withEffectiveDate(effectiveDate == null ? settlement : effectiveDate)
                    .withOvernightLegSpread(spread)
                    .withNominal(nominal)
                    .withPaymentLag(paymentLag)
                    .withDiscountingTermStructure(estrTermStructure)
                    .withTelescopicValueDates(telescopicValueDates)
                    .withAveragingMethod(averagingMethod)
                    .withRoundingPrecision(roundingPrecision);
            return builder.makeSwap();
        }

        OvernightIndexedSwap makeSwapWithLookback(Period length,
                                                  double fixedRate,
                                                  int paymentLag,
                                                  int lookbackDays,
                                                  int lockoutDays,
                                                  boolean applyObservationShift,
                                                  boolean telescopicValueDates) {
            return new MakeOIS(length, estrIndex)
                    .withFixedRate(fixedRate)
                    .withEffectiveDate(settlement)
                    .withNominal(nominal)
                    .withPaymentLag(paymentLag)
                    .withDiscountingTermStructure(estrTermStructure)
                    .withLookbackDays(lookbackDays)
                    .withLockoutDays(lockoutDays)
                    .withObservationShift(applyObservationShift)
                    .withTelescopicValueDates(telescopicValueDates)
                    .makeSwap();
        }
    }

    // ------------------------------------------------------------------
    // Official testFairRate
    // ------------------------------------------------------------------

    @Test
    void testFairRate() {
        message("Testing Estr-swap calculation of fair fixed rate...");

        CommonVars vars = new CommonVars();

        Period[] lengths = {
                new Period(1, TimeUnit.YEARS),
                new Period(2, TimeUnit.YEARS),
                new Period(5, TimeUnit.YEARS),
                new Period(10, TimeUnit.YEARS),
                new Period(20, TimeUnit.YEARS)
        };
        double[] spreads = {-0.001, -0.01, 0.0, 0.01, 0.001};

        for (Period length : lengths) {
            for (double spread : spreads) {

                OvernightIndexedSwap swap =
                        vars.makeSwap(length, 0.0, spread, false);
                OvernightIndexedSwap swap2 =
                        vars.makeSwap(length, 0.0, spread, true);
                if (Math.abs(swap.fairRate() - swap2.fairRate()) > 1.0e-10) {
                    boostErrors.add("fair rates are different:\n"
                            + "    length: " + length + " \n"
                            + "    floating spread: " + spread + "\n"
                            + "    fair rate (non telescopic value dates): " + swap.fairRate()
                            + "\n    fair rate (telescopic value dates)    : " + swap2.fairRate());
                }
                swap = vars.makeSwap(length, swap.fairRate(), spread, false);
                if (Math.abs(swap.NPV()) > 1.0e-10) {
                    boostErrors.add("recalculating with implied rate (non telescopic value dates):\n"
                            + "    length: " + length + " \n"
                            + "    floating spread: " + spread + "\n"
                            + "    swap value: " + swap.NPV());
                }
                swap = vars.makeSwap(length, swap.fairRate(), spread, true);
                if (Math.abs(swap.NPV()) > 1.0e-10) {
                    boostErrors.add("recalculating with implied rate (telescopic value dates):\n"
                            + "    length: " + length + " \n"
                            + "    floating spread: " + spread + "\n"
                            + "    swap value: " + swap.NPV());
                }
            }
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testFairSpread
    // ------------------------------------------------------------------

    @Test
    void testFairSpread() {
        message("Testing Estr-swap calculation of fair floating spread...");

        CommonVars vars = new CommonVars();

        Period[] lengths = {
                new Period(1, TimeUnit.YEARS),
                new Period(2, TimeUnit.YEARS),
                new Period(5, TimeUnit.YEARS),
                new Period(10, TimeUnit.YEARS),
                new Period(20, TimeUnit.YEARS)
        };
        double[] rates = {0.04, 0.05, 0.06, 0.07};

        for (Period length : lengths) {
            for (double j : rates) {

                OvernightIndexedSwap swap = vars.makeSwap(length, j, 0.0, false);
                OvernightIndexedSwap swap2 = vars.makeSwap(length, j, 0.0, true);
                double fairSpread = swap.fairSpread();
                double fairSpread2 = swap2.fairSpread();
                if (Math.abs(fairSpread - fairSpread2) > 1.0e-10) {
                    boostErrors.add(
                            "fair spreads are different:\n"
                                    + "\n     length: " + length
                                    + "\n fixed rate: " + j
                                    + "\nfair spread (non telescopic value dates): " + fairSpread
                                    + "\nfair spread (telescopic value dates)    : " + fairSpread2);
                }
                swap = vars.makeSwap(length, j, fairSpread, false);
                if (Math.abs(swap.NPV()) > 1.0e-10) {
                    boostErrors.add("\nrecalculating with implied spread (non telescopic value dates):"
                            + "\n     length: " + length
                            + "\n fixed rate: " + j + "\nfair spread: "
                            + fairSpread + "\n swap value: " + swap.NPV());
                }
                swap = vars.makeSwap(length, j, fairSpread, true);
                if (Math.abs(swap.NPV()) > 1.0e-10) {
                    boostErrors.add("\nrecalculating with implied spread (telescopic value dates):"
                            + "\n     length: " + length
                            + "\n fixed rate: " + j + "\nfair spread: "
                            + fairSpread + "\n swap value: " + swap.NPV());
                }
            }
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testCachedValue
    // ------------------------------------------------------------------

    @Test
    void testCachedValue() {
        message("Testing Estr-swap calculation against cached value...");

        CommonVars vars = new CommonVars();

        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, vars.settlementDays,
                TimeUnit.DAYS);
        double flat = 0.05;
        vars.estrTermStructure.linkTo(
                new FlatForward(vars.settlement, flat, new Actual360()), true);
        double fixedRate = Math.exp(flat) - 1;
        OvernightIndexedSwap swap =
                vars.makeSwap(new Period(1, TimeUnit.YEARS), fixedRate, 0.0, false);
        OvernightIndexedSwap swap2 =
                vars.makeSwap(new Period(1, TimeUnit.YEARS), fixedRate, 0.0, true);
        double cachedNPV = 0.001730450147;
        double tolerance = 1.0e-11;
        if (Math.abs(swap.NPV() - cachedNPV) > tolerance)
            boostErrors.add("\nfailed to reproduce cached swap value (non telescopic value dates):"
                    + "\ncalculated: " + swap.NPV()
                    + "\n  expected: " + cachedNPV
                    + "\n tolerance:" + tolerance);
        if (Math.abs(swap2.NPV() - cachedNPV) > tolerance)
            // Official quirk: the message prints swap->NPV() (the
            // non-telescopic swap), not swap2->NPV().
            boostErrors.add("\nfailed to reproduce cached swap value (telescopic value dates):"
                    + "\ncalculated: " + swap.NPV()
                    + "\n  expected: " + cachedNPV
                    + "\n tolerance:" + tolerance);

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testSeasonedSwaps
    // ------------------------------------------------------------------

    @Test
    void testSeasonedSwaps() {
        message("Testing seasoned Estr-swap calculation...");

        CommonVars vars = new CommonVars();

        Period[] lengths = {
                new Period(1, TimeUnit.YEARS),
                new Period(2, TimeUnit.YEARS),
                new Period(5, TimeUnit.YEARS),
                new Period(10, TimeUnit.YEARS),
                new Period(20, TimeUnit.YEARS)
        };
        double[] spreads = {-0.001, -0.01, 0.0, 0.01, 0.001};

        Date effectiveDate = new Date(2, Month.FEBRUARY, 2009);

        // fake fixing values
        vars.estrIndex.addFixing(new Date(2, Month.FEBRUARY, 2009), 0.0010, false);
        vars.estrIndex.addFixing(new Date(3, Month.FEBRUARY, 2009), 0.0011, false);
        vars.estrIndex.addFixing(new Date(4, Month.FEBRUARY, 2009), 0.0012, false);
        vars.estrIndex.addFixing(new Date(5, Month.FEBRUARY, 2009), 0.0013, false);

        for (Period length : lengths) {
            for (double spread : spreads) {

                OvernightIndexedSwap swap =
                        vars.makeSwap(length, 0.0, spread, false, effectiveDate);
                OvernightIndexedSwap swap2 =
                        vars.makeSwap(length, 0.0, spread, true, effectiveDate);
                if (Math.abs(swap.NPV() - swap2.NPV()) > 1.0e-10) {
                    boostErrors.add("swap npv is different:\n"
                            + "    length: " + length + " \n"
                            + "    floating spread: " + spread + "\n"
                            + "    swap value (non telescopic value dates): " + swap.NPV()
                            + "\n    swap value (telescopic value dates    ): " + swap2.NPV());
                }
            }
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official helper testBootstrap (not a test case)
    // ------------------------------------------------------------------

    private void testBootstrap(boolean telescopicValueDates,
                               RateAveraging averagingMethod) {
        testBootstrap(telescopicValueDates, averagingMethod, 1.0e-8);
    }

    private void testBootstrap(boolean telescopicValueDates,
                               RateAveraging averagingMethod,
                               double tolerance) {

        CommonVars vars = new CommonVars();

        int paymentLag = 2;

        List<RateHelper> estrHelpers = new ArrayList<>();
        Handle<Quote> spread = new Handle<>(new SimpleQuote(0.0), true);

        Euribor3M euribor3m = new Euribor3M();
        Estr estr = new Estr();

        for (Datum i : depositData) {
            double rate = 0.01 * i.rate;
            Handle<Quote> quote = new Handle<>(new SimpleQuote(rate), true);
            Period term = new Period(i.n, i.unit);
            RateHelper helper = new DepositRateHelper(quote, term, i.settlementDays,
                    euribor3m.fixingCalendar(), euribor3m.businessDayConvention(),
                    euribor3m.endOfMonth(), euribor3m.dayCounter());

            if (TimeUtils.leq(term, new Period(2, TimeUnit.DAYS)))
                estrHelpers.add(helper);
        }

        for (Datum i : estrSwapData) {
            double rate = 0.01 * i.rate;
            Handle<Quote> quote = new Handle<>(new SimpleQuote(rate), true);
            Period term = new Period(i.n, i.unit);
            RateHelper helper = new OISRateHelper(i.settlementDays,
                    term,
                    quote,
                    estr,
                    new Handle<>(null, false),
                    telescopicValueDates,
                    paymentLag,
                    BusinessDayConvention.FOLLOWING,
                    Frequency.ANNUAL,
                    EMPTY_CALENDAR,
                    new Period(0, TimeUnit.DAYS),
                    spread,
                    SwapRateHelper.Pillar.LastRelevantDate,
                    new Date(),
                    averagingMethod);
            estrHelpers.add(helper);
        }

        PiecewiseYieldCurve estrTS = new PiecewiseYieldCurve(
                vars.today, estrHelpers, new Actual365Fixed());

        vars.estrTermStructure.linkTo(estrTS, true);

        // test curve consistency
        for (Datum i : estrSwapData) {
            double expected = i.rate / 100;
            Period term = new Period(i.n, i.unit);
            // test telescopic value dates (in bootstrap) against non telescopic value dates (swap here)
            OvernightIndexedSwap swap = vars.makeSwap(term, 0.0, 0.0, false,
                    null, paymentLag, averagingMethod, null);
            double calculated = swap.fairRate();
            double error = Math.abs(expected - calculated);

            if (error > tolerance)
                boostErrors.add("curve inconsistency:"
                        + "\n swap length:     " + term
                        + "\n quoted rate:     " + expected
                        + "\n calculated rate: " + calculated
                        + "\n error:           " + error
                        + "\n tolerance:       " + tolerance);
        }
    }

    // ------------------------------------------------------------------
    // Official testBaseBootstrap ... testBootstrapWithTelescopicDatesAndArithmeticAverage
    // ------------------------------------------------------------------

    @Test
    void testBaseBootstrap() {
        message("Testing Estr-swap curve building with daily compounded ON rates...");
        testBootstrap(false, RateAveraging.Compound);
        checkBoostErrors();
    }

    @Test
    void testBootstrapWithArithmeticAverage() {
        message("Testing Estr-swap curve building with arithmetic average ON rates...");
        testBootstrap(false, RateAveraging.Simple);
        checkBoostErrors();
    }

    @Test
    void testBootstrapWithTelescopicDates() {
        message(
                "Testing Estr-swap curve building with telescopic value dates and DCON rates...");
        testBootstrap(true, RateAveraging.Compound);
        checkBoostErrors();
    }

    @Test
    void testBootstrapWithTelescopicDatesAndArithmeticAverage() {
        message(
                "Testing Estr-swap curve building with telescopic value dates and AAON rates...");
        // Given that we are using an approximation that omits
        // the required convexity correction, a lower tolerance
        // is needed.
        testBootstrap(true, RateAveraging.Simple, 1.0e-5);
        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testBootstrapWithCustomPricer
    // ------------------------------------------------------------------

    @Test
    void testBootstrapWithCustomPricer() {
        message("Testing Estr-swap curve building with custom pricer...");

        CommonVars vars = new CommonVars();

        int paymentLag = 2;
        boolean telescopicValueDates = false;
        RateAveraging averagingMethod = RateAveraging.Simple;
        FloatingRateCouponPricer pricer =
                new ArithmeticAveragedOvernightIndexedCouponPricer(0.02, 0.15, true);

        List<RateHelper> estrHelpers = new ArrayList<>();
        Handle<Quote> spread = new Handle<>(new SimpleQuote(0.0), true);

        Estr estr = new Estr();

        for (Datum i : estrSwapData) {
            double rate = 0.01 * i.rate;
            Handle<Quote> quote = new Handle<>(new SimpleQuote(rate), true);
            Period term = new Period(i.n, i.unit);
            RateHelper helper = new OISRateHelper(i.settlementDays,
                    term,
                    quote,
                    estr,
                    new Handle<>(null, false),
                    telescopicValueDates,
                    paymentLag,
                    BusinessDayConvention.FOLLOWING,
                    Frequency.ANNUAL,
                    EMPTY_CALENDAR,
                    new Period(0, TimeUnit.DAYS),
                    spread,
                    SwapRateHelper.Pillar.LastRelevantDate,
                    new Date(),
                    averagingMethod,
                    null,
                    null,
                    EMPTY_CALENDAR,
                    null,
                    0,
                    false,
                    pricer);
            estrHelpers.add(helper);
        }

        PiecewiseYieldCurve estrTS = new PiecewiseYieldCurve(
                vars.today, estrHelpers, new Actual365Fixed());

        vars.estrTermStructure.linkTo(estrTS, true);

        // test curve consistency
        for (Datum i : estrSwapData) {
            double expected = i.rate / 100;
            Period term = new Period(i.n, i.unit);

            OvernightIndexedSwap swap = vars.makeSwap(term, 0.0, 0.0, false,
                    null, paymentLag, averagingMethod, null);
            CashflowUtil.setCouponPricer(swap.overnightLeg(), pricer);

            double calculated = swap.fairRate();
            double error = Math.abs(expected - calculated);
            double tolerance = 1.0e-8;

            if (error > tolerance)
                boostErrors.add("curve inconsistency:"
                        + "\n swap length:     " + term
                        + "\n quoted rate:     " + expected
                        + "\n calculated rate: " + calculated
                        + "\n error:           " + error
                        + "\n tolerance:       " + tolerance);
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official helper testBootstrapWithLookback (not a test case)
    // ------------------------------------------------------------------

    private void testBootstrapWithLookback(int lookbackDays,
                                           int lockoutDays,
                                           boolean applyObservationShift,
                                           boolean telescopicValueDates,
                                           int paymentLag) {

        CommonVars vars = new CommonVars();

        List<RateHelper> estrHelpers = new ArrayList<>();

        Estr estr = new Estr();
        Handle<Quote> spread = new Handle<>(new SimpleQuote(0.0), true);

        for (Datum i : estrSwapData) {
            double rate = 0.01 * i.rate;
            Handle<Quote> quote = new Handle<>(new SimpleQuote(rate), true);
            Period term = new Period(i.n, i.unit);
            RateHelper helper = new OISRateHelper(i.settlementDays,
                    term,
                    quote,
                    estr,
                    new Handle<>(null, false),
                    telescopicValueDates,
                    paymentLag,
                    BusinessDayConvention.FOLLOWING,
                    Frequency.ANNUAL,
                    EMPTY_CALENDAR,
                    new Period(0, TimeUnit.DAYS),
                    spread,
                    SwapRateHelper.Pillar.LastRelevantDate,
                    new Date(),
                    RateAveraging.Compound,
                    null,
                    null,
                    EMPTY_CALENDAR,
                    lookbackDays,
                    lockoutDays,
                    applyObservationShift);
            estrHelpers.add(helper);
        }

        PiecewiseYieldCurve estrTS = new PiecewiseYieldCurve(vars.today, estrHelpers,
                new Actual365Fixed(), BootstrapTraits.ForwardRate, new BackwardFlat());

        vars.estrTermStructure.linkTo(estrTS, true);

        // test curve consistency
        for (Datum i : estrSwapData) {
            double expected = i.rate / 100;
            Period term = new Period(i.n, i.unit);
            OvernightIndexedSwap swap = vars.makeSwapWithLookback(term, 0.0, paymentLag,
                    lookbackDays, lockoutDays, applyObservationShift, telescopicValueDates);
            double calculated = swap.fairRate();
            double error = Math.abs(expected - calculated);
            double tolerance = 1e-8;

            if (error > tolerance)
                boostErrors.add("curve inconsistency:"
                        + "\n swap length:     " + term
                        + "\n quoted rate:     " + expected
                        + "\n calculated rate: " + calculated
                        + "\n error:           " + error
                        + "\n tolerance:       " + tolerance);
        }
    }

    @Test
    void testBootstrapWithLookbackDays() {
        message("Testing Estr-swap curve building with lookback days...");

        int lookbackDays = 2;
        int lockoutDays = 0;
        boolean applyObservationShift = false;
        int paymentLag = 2;

        testBootstrapWithLookback(lookbackDays, lockoutDays, applyObservationShift,
                false, paymentLag);

        checkExpectedMessage(
                () -> testBootstrapWithLookback(lookbackDays, lockoutDays,
                        applyObservationShift, true, paymentLag),
                "Telescopic formula cannot be applied");

        checkBoostErrors();
    }

    @Test
    void testBootstrapWithLookbackDaysAndShift() {
        message("Testing Estr-swap curve building with lookback days and observation shift...");

        int lookbackDays = 2;
        int lockoutDays = 0;
        boolean applyObservationShift = true;
        int paymentLag = 2;

        testBootstrapWithLookback(lookbackDays, lockoutDays, applyObservationShift,
                false, paymentLag);

        testBootstrapWithLookback(lookbackDays, lockoutDays, applyObservationShift,
                true, paymentLag);

        checkBoostErrors();
    }

    @Test
    void testBootstrapWithLockoutDays() {
        message("Testing Estr-swap curve building with lookback and lockout days...");

        int lookbackDays = 2;
        int lockoutDays = 2;
        boolean applyObservationShift = false;
        int paymentLag = 0;

        testBootstrapWithLookback(lookbackDays, lockoutDays, applyObservationShift,
                false, paymentLag);

        checkExpectedMessage(
                () -> testBootstrapWithLookback(lookbackDays, lockoutDays,
                        applyObservationShift, true, paymentLag),
                "Telescopic formula cannot be applied");

        checkBoostErrors();
    }

    @Test
    void testBootstrapWithLockoutDaysAndShift() {
        message("Testing Estr-swap curve building with lookback and lockout days and observation shift...");

        int lookbackDays = 2;
        int lockoutDays = 2;
        boolean applyObservationShift = true;
        int paymentLag = 0;

        testBootstrapWithLookback(lookbackDays, lockoutDays, applyObservationShift,
                false, paymentLag);

        testBootstrapWithLookback(lookbackDays, lockoutDays, applyObservationShift,
                true, paymentLag);

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testBootstrapRegression
    // ------------------------------------------------------------------

    @Test
    void testBootstrapRegression() {
        message("Testing 1.16 regression with OIS bootstrap...");

        Datum[] data = {
                new Datum(0, 1, TimeUnit.DAYS, 0.0066),
                new Datum(2, 1, TimeUnit.WEEKS, 0.006445),
                new Datum(2, 2, TimeUnit.WEEKS, 0.006455),
                new Datum(2, 3, TimeUnit.WEEKS, 0.00645),
                new Datum(2, 1, TimeUnit.MONTHS, 0.00675),
                new Datum(2, 2, TimeUnit.MONTHS, 0.007),
                new Datum(2, 3, TimeUnit.MONTHS, 0.00724),
                new Datum(2, 4, TimeUnit.MONTHS, 0.007533),
                new Datum(2, 5, TimeUnit.MONTHS, 0.00785),
                new Datum(2, 6, TimeUnit.MONTHS, 0.00814),
                new Datum(2, 9, TimeUnit.MONTHS, 0.00889),
                new Datum(2, 1, TimeUnit.YEARS, 0.00967),
                new Datum(2, 2, TimeUnit.YEARS, 0.01221),
                new Datum(2, 3, TimeUnit.YEARS, 0.01413),
                new Datum(2, 4, TimeUnit.YEARS, 0.01555),
                new Datum(2, 5, TimeUnit.YEARS, 0.01672),
                new Datum(2, 10, TimeUnit.YEARS, 0.02005),
                new Datum(2, 12, TimeUnit.YEARS, 0.0208),
                new Datum(2, 15, TimeUnit.YEARS, 0.02152),
                new Datum(2, 20, TimeUnit.YEARS, 0.02215),
                new Datum(2, 25, TimeUnit.YEARS, 0.02233),
                new Datum(2, 30, TimeUnit.YEARS, 0.02234),
                new Datum(2, 40, TimeUnit.YEARS, 0.02233)
        };

        setEvaluationDate(new Date(21, Month.FEBRUARY, 2017));

        List<RateHelper> helpers = new ArrayList<>();
        FedFunds index = new FedFunds();
        double spread = 0.0;

        helpers.add(new DepositRateHelper(data[0].rate,
                new Period(data[0].n, data[0].unit),
                index.fixingDays(),
                index.fixingCalendar(),
                index.businessDayConvention(),
                index.endOfMonth(),
                index.dayCounter()));

        for (int i = 1; i < data.length; ++i) {
            helpers.add(new OISRateHelper(
                    data[i].settlementDays,
                    new Period(data[i].n, data[i].unit),
                    new Handle<>(new SimpleQuote(data[i].rate), true),
                    index,
                    new Handle<>(null, false),
                    false, 2,
                    BusinessDayConvention.FOLLOWING, Frequency.ANNUAL,
                    EMPTY_CALENDAR, new Period(0, TimeUnit.DAYS), spread,
                    // this bootstrap fails with the default LastRelevantDate choice
                    SwapRateHelper.Pillar.MaturityDate));
        }

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(0,
                new UnitedStates(UnitedStates.Market.GovernmentBond),
                helpers, new Actual365Fixed(), BootstrapTraits.Discount,
                new MonotonicLogCubic());

        checkNoThrow(() -> curve.discount(1.0), "curve.discount(1.0) threw");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official test131BootstrapRegression
    // ------------------------------------------------------------------

    @Test
    void test131BootstrapRegression() {
        message("Testing 1.31 regression with OIS bootstrap...");

        Date today = new Date(11, Month.DECEMBER, 2012);
        setEvaluationDate(today);

        Estr estr = new Estr();

        List<RateHelper> helpers = new ArrayList<>();
        helpers.add(new OISRateHelper(2, new Period(1, TimeUnit.WEEKS),
                new Handle<>(new SimpleQuote(0.070 / 100), true), estr));
        helpers.add(new OISRateHelper(
                new Date(16, Month.JANUARY, 2013),
                new Date(13, Month.FEBRUARY, 2013),
                new Handle<>(new SimpleQuote(0.046 / 100), true), estr));

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(0, new Target(),
                helpers, new Actual365Fixed(), BootstrapTraits.ForwardRate,
                new BackwardFlat());
        checkNoThrow(curve::nodes, "curve.nodes() threw");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testBootstrapWithDifferentCalendars
    // ------------------------------------------------------------------

    @Test
    void testBootstrapWithDifferentCalendars() {
        message("Testing OIS bootstrap when the swap maturity is not a fixing day for the index...");

        Date today = new Date(10, Month.APRIL, 2025);
        setEvaluationDate(today);

        Datum[] data = {
                new Datum(2, 1, TimeUnit.YEARS, 0.037755),
                new Datum(2, 2, TimeUnit.YEARS, 0.034115),
                new Datum(2, 3, TimeUnit.YEARS, 0.033417)
        };

        List<RateHelper> helpers = new ArrayList<>();
        Sofr index = new Sofr();

        Calendar calendar = new UnitedStates(UnitedStates.Market.FederalReserve);

        for (Datum i : data) {
            helpers.add(new OISRateHelper(
                    i.settlementDays,
                    new Period(i.n, i.unit),
                    new Handle<>(new SimpleQuote(i.rate), true),
                    index,
                    new Handle<>(null, false),
                    false, 0,
                    BusinessDayConvention.FOLLOWING, Frequency.ANNUAL,
                    calendar, new Period(0, TimeUnit.DAYS), 0.0,
                    SwapRateHelper.Pillar.LastRelevantDate, new Date(),
                    RateAveraging.Compound, null, null,
                    calendar, null, 0, false,
                    (FloatingRateCouponPricer) null,
                    DateGenerationRule.BACKWARD, calendar));
        }

        // Good Friday; holiday for SOFR but not for Federal Reserve
        Date lastMaturity = helpers.get(helpers.size() - 1).maturityDate();
        if (!TimeUtils.equals(lastMaturity, new Date(14, Month.APRIL, 2028)))
            boostErrors.add("maturityDate check failed"
                    + "\n    calculated: " + lastMaturity
                    + "\n    expected:   " + new Date(14, Month.APRIL, 2028));
        // end of last fixing
        Date lastRelevant = helpers.get(helpers.size() - 1).latestRelevantDate();
        if (!TimeUtils.equals(lastRelevant, new Date(17, Month.APRIL, 2028)))
            boostErrors.add("latestRelevantDate check failed"
                    + "\n    calculated: " + lastRelevant
                    + "\n    expected:   " + new Date(17, Month.APRIL, 2028));

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(today, helpers,
                new Actual365Fixed(), BootstrapTraits.ForwardRate, new BackwardFlat());
        checkNoThrow(curve::nodes, "curve.nodes() threw");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testConstructorsAndNominals
    // ------------------------------------------------------------------

    @Test
    void testConstructorsAndNominals() {
        message("Testing different constructors for OIS...");

        CommonVars vars = new CommonVars();

        Date spot = vars.calendar.advance(vars.today, 2, TimeUnit.DAYS);
        double nominal = 100000.0;

        // constant notional, same schedule

        Schedule schedule = new MakeSchedule()
                .from(spot)
                .to(vars.calendar.advance(spot, 2, TimeUnit.YEARS))
                .withCalendar(vars.calendar)
                .withFrequency(Frequency.ANNUAL)
                .toSchedule();

        OvernightIndexedSwap ois1 = new OvernightIndexedSwap(Swap.Type.Payer,
                nominal,
                schedule,
                0.03,
                new Actual360(),
                vars.estrIndex,
                0.0);

        check(TimeUtils.equals(ois1.fixedSchedule().tenor(),
                new Period(1, TimeUnit.YEARS)), "ois_1 fixed tenor");
        check(TimeUtils.equals(ois1.overnightSchedule().tenor(),
                new Period(1, TimeUnit.YEARS)), "ois_1 overnight tenor");
        check(ois1.paymentFrequency() == Frequency.ANNUAL, "ois_1 paymentFrequency");

        check(ois1.nominal() == nominal, "ois_1.nominal()");

        check(ois1.nominals().size() == 1, "ois_1.nominals().size()");
        check(ois1.nominals().get(0) == nominal, "ois_1.nominals()[0]");

        check(ois1.fixedNominals().size() == 1, "ois_1.fixedNominals().size()");
        check(ois1.fixedNominals().get(0) == nominal, "ois_1.fixedNominals()[0]");

        check(ois1.overnightNominals().size() == 1, "ois_1.overnightNominals().size()");
        check(ois1.overnightNominals().get(0) == nominal, "ois_1.overnightNominals()[0]");

        // amortizing notionals, same schedule

        OvernightIndexedSwap ois2 = new OvernightIndexedSwap(Swap.Type.Payer,
                List.of(nominal, nominal / 2),
                schedule,
                0.03,
                new Actual360(),
                vars.estrIndex,
                0.0);

        check(TimeUtils.equals(ois2.fixedSchedule().tenor(),
                new Period(1, TimeUnit.YEARS)), "ois_2 fixed tenor");
        check(TimeUtils.equals(ois2.overnightSchedule().tenor(),
                new Period(1, TimeUnit.YEARS)), "ois_2 overnight tenor");
        check(ois2.paymentFrequency() == Frequency.ANNUAL, "ois_2 paymentFrequency");

        checkExpectedMessage(ois2::nominal, "nominal is not constant");

        check(ois2.nominals().size() == 2, "ois_2.nominals().size()");
        check(ois2.nominals().get(0) == nominal, "ois_2.nominals()[0]");
        check(ois2.nominals().get(1) == nominal / 2, "ois_2.nominals()[1]");

        check(ois2.fixedNominals().size() == 2, "ois_2.fixedNominals().size()");
        check(ois2.fixedNominals().get(0) == nominal, "ois_2.fixedNominals()[0]");
        check(ois2.fixedNominals().get(1) == nominal / 2, "ois_2.fixedNominals()[1]");

        check(ois2.overnightNominals().size() == 2, "ois_2.overnightNominals().size()");
        check(ois2.overnightNominals().get(0) == nominal, "ois_2.overnightNominals()[0]");
        check(ois2.overnightNominals().get(1) == nominal / 2, "ois_2.overnightNominals()[1]");

        // constant notional, different schedules

        Schedule fixedSchedule = schedule;
        Schedule overnightSchedule = new MakeSchedule()
                .from(spot)
                .to(vars.calendar.advance(spot, 2, TimeUnit.YEARS))
                .withCalendar(vars.calendar)
                .withFrequency(Frequency.SEMIANNUAL)
                .toSchedule();

        OvernightIndexedSwap ois3 = new OvernightIndexedSwap(Swap.Type.Payer,
                nominal,
                fixedSchedule,
                0.03,
                new Actual360(),
                overnightSchedule,
                vars.estrIndex,
                0.0);

        check(TimeUtils.equals(ois3.fixedSchedule().tenor(),
                new Period(1, TimeUnit.YEARS)), "ois_3 fixed tenor");
        check(TimeUtils.equals(ois3.overnightSchedule().tenor(),
                new Period(6, TimeUnit.MONTHS)), "ois_3 overnight tenor");
        check(ois3.paymentFrequency() == Frequency.SEMIANNUAL, "ois_3 paymentFrequency");

        check(ois3.nominal() == nominal, "ois_3.nominal()");

        check(ois3.nominals().size() == 1, "ois_3.nominals().size()");
        check(ois3.nominals().get(0) == nominal, "ois_3.nominals()[0]");

        check(ois3.fixedNominals().size() == 1, "ois_3.fixedNominals().size()");
        check(ois3.fixedNominals().get(0) == nominal, "ois_3.fixedNominals()[0]");

        check(ois3.overnightNominals().size() == 1, "ois_3.overnightNominals().size()");
        check(ois3.overnightNominals().get(0) == nominal, "ois_3.overnightNominals()[0]");

        // amortizing notionals, different schedules

        OvernightIndexedSwap ois4 = new OvernightIndexedSwap(Swap.Type.Payer,
                List.of(nominal, nominal / 2),
                fixedSchedule,
                0.03,
                new Actual360(),
                List.of(nominal, nominal, nominal / 2, nominal / 2),
                overnightSchedule,
                vars.estrIndex);

        check(TimeUtils.equals(ois4.fixedSchedule().tenor(),
                new Period(1, TimeUnit.YEARS)), "ois_4 fixed tenor");
        check(TimeUtils.equals(ois4.overnightSchedule().tenor(),
                new Period(6, TimeUnit.MONTHS)), "ois_4 overnight tenor");
        check(ois4.paymentFrequency() == Frequency.SEMIANNUAL, "ois_4 paymentFrequency");

        checkExpectedMessage(ois4::nominal, "nominal is not constant");

        checkExpectedMessage(ois4::nominals, "different nominals");

        check(ois4.fixedNominals().size() == 2, "ois_4.fixedNominals().size()");
        check(ois4.fixedNominals().get(0) == nominal, "ois_4.fixedNominals()[0]");
        check(ois4.fixedNominals().get(1) == nominal / 2, "ois_4.fixedNominals()[1]");

        check(ois4.overnightNominals().size() == 4, "ois_4.overnightNominals().size()");
        check(ois4.overnightNominals().get(0) == nominal, "ois_4.overnightNominals()[0]");
        check(ois4.overnightNominals().get(1) == nominal, "ois_4.overnightNominals()[1]");
        check(ois4.overnightNominals().get(2) == nominal / 2, "ois_4.overnightNominals()[2]");
        check(ois4.overnightNominals().get(3) == nominal / 2, "ois_4.overnightNominals()[3]");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testNotifications
    // ------------------------------------------------------------------

    @Test
    void testNotifications() {
        message("Testing cash-flow notifications for OIS...");

        CommonVars vars = new CommonVars();

        Date spot = vars.calendar.advance(vars.today, 2, TimeUnit.DAYS);
        double nominal = 100000.0;

        Schedule schedule = new MakeSchedule()
                .from(spot)
                .to(vars.calendar.advance(spot, 2, TimeUnit.YEARS))
                .withCalendar(vars.calendar)
                .withFrequency(Frequency.ANNUAL)
                .toSchedule();

        RelinkableHandle<YieldTermStructure> forecast_handle = new RelinkableHandle<>();
        forecast_handle.linkTo(new FlatForward(0, new NullCalendar(), 0.02,
                new Actual360()), true);

        RelinkableHandle<YieldTermStructure> discount_handle = new RelinkableHandle<>();
        discount_handle.linkTo(new FlatForward(0, new NullCalendar(), 0.02,
                new Actual360()), true);

        Estr index = new Estr(forecast_handle);

        OvernightIndexedSwap ois = new OvernightIndexedSwap(Swap.Type.Payer,
                nominal,
                schedule,
                0.03,
                new Actual360(),
                index,
                0.0);
        ois.setPricingEngine(new DiscountingSwapEngine(discount_handle));
        ois.NPV();

        Flag flag = new Flag();
        flag.registerWith(ois);
        flag.lower();

        forecast_handle.linkTo(new FlatForward(0, new NullCalendar(), 0.03,
                new Actual360()), true);

        if (!flag.isUp())
            fail("OIS was not notified of curve change");
    }

    // ------------------------------------------------------------------
    // Official testMakeOISDefaultSettlementDays
    // ------------------------------------------------------------------

    @Test
    void testMakeOISDefaultSettlementDays() {
        message("Testing default settlement days in MakeOIS...");

        Date today = new Date(12, Month.MAY, 2025);
        setEvaluationDate(today);

        // Create all overnight indices
        String[] names = {
                "SONIA", "CORRA", "EONIA", "ESTR", "FedFunds", "SOFR", "AONIA",
                "TONAR", "SARON", "NZOCR", "DESTR", "SWESTR", "KOFR"
        };
        OvernightIndex[] indices = {
                // 0-day settlement index
                new Sonia(),
                // 1-day settlement index
                new Corra(),
                // 2-day settlement indices
                new Eonia(),
                new Estr(),
                new FedFunds(),
                new Sofr(),
                new Aonia(),
                new Tonar(),
                new Saron(),
                new Nzocr(),
                new Destr(),
                new Swestr(),
                new Kofr()
        };

        // Test default settlement days
        for (int i = 0; i < names.length; ++i) {
            OvernightIndexedSwap swap = new MakeOIS(
                    new Period(6, TimeUnit.MONTHS), indices[i])
                    .withFixedRate(0.01)
                    .makeSwap();
            Date expected;
            if (names[i].equals("SONIA")) {
                expected = today; // T+0 settlement for SONIA
            } else if (names[i].equals("CORRA")) {
                expected = today.add(1); // T+1 settlement for CORRA
            } else {
                expected = today.add(2); // T+2 settlement for all others
            }
            checkDateEquals(swap.startDate(), expected,
                    names[i] + " default settlement days");
        }

        // Test manual override
        for (int i = 0; i < names.length; ++i) {
            // Override settlement days: 2 for CORRA, 1 for all others
            int settlementDaysOverride = names[i].equals("CORRA") ? 2 : 1;
            OvernightIndexedSwap swap = new MakeOIS(
                    new Period(6, TimeUnit.MONTHS), indices[i])
                    .withFixedRate(0.01)
                    .withSettlementDays(settlementDaysOverride)
                    .makeSwap();
            Date expected = today.add(settlementDaysOverride);
            checkDateEquals(swap.startDate(), expected,
                    names[i] + " settlement days override");
        }

        // Test weekend handling
        Date weekend = new Date(10, Month.MAY, 2025); // Saturday
        setEvaluationDate(weekend);

        // Test 0-day settlement index on weekend
        {
            OvernightIndexedSwap swap = new MakeOIS(
                    new Period(6, TimeUnit.MONTHS), indices[0])
                    .withFixedRate(0.01)
                    .makeSwap(); // SONIA
            Date expected = new Date(12, Month.MAY, 2025); // Monday
            checkDateEquals(swap.startDate(), expected, "SONIA weekend");
        }

        // Test 1-day settlement index on weekend
        {
            OvernightIndexedSwap swap = new MakeOIS(
                    new Period(6, TimeUnit.MONTHS), indices[1])
                    .withFixedRate(0.01)
                    .makeSwap(); // CORRA
            Date expected = new Date(12, Month.MAY, 2025); // Monday: T+1 from the actual trade date
            checkDateEquals(swap.startDate(), expected, "CORRA weekend");
        }

        // Test 2-day settlement index on weekend
        {
            OvernightIndexedSwap swap = new MakeOIS(
                    new Period(6, TimeUnit.MONTHS), indices[2])
                    .withFixedRate(0.01)
                    .makeSwap(); // EONIA
            Date expected = new Date(13, Month.MAY, 2025); // Tuesday: T+2 from the actual trade date
            checkDateEquals(swap.startDate(), expected, "EONIA weekend");
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testMakeOisEndOfMonthRegression2453
    // ------------------------------------------------------------------

    @Test
    void testMakeOisEndOfMonthRegression2453() {

        /* See https://github.com/lballabio/QuantLib/issues/2453. Before the fix, the swap will roll
         * backwards from 18 December 2028 (instead of 17 December 2028) and create a front stub. */

        message("Testing end-of-month regression in MakeOIS...");

        Date today = new Date(16, Month.DECEMBER, 2025);
        setEvaluationDate(today);

        Aonia aonia = new Aonia(flatRate(0.03, new Actual365Fixed()));
        OvernightIndexedSwap swap = new MakeOIS(new Period(3, TimeUnit.YEARS), aonia)
                .withSettlementDays(1)
                .withEndOfMonth(true)
                .makeSwap();

        checkDateEquals(swap.overnightSchedule().date(0),
                new Date(17, Month.DECEMBER, 2025), "overnightSchedule()[0]");
        checkDateEquals(swap.overnightSchedule().date(1),
                new Date(17, Month.DECEMBER, 2026), "overnightSchedule()[1]");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testNonstandardSwapConversionPreservesObservationConventions
    // ------------------------------------------------------------------

    @Test
    void testNonstandardSwapConversionPreservesObservationConventions() {
        message("Testing preservation of overnight conventions when "
                + "converting to NonstandardSwap...");

        Date today = new Date(30, Month.JUNE, 2025);
        setEvaluationDate(today);
        Handle<YieldTermStructure> curve = flatRate(today, 0.03, new Actual360());
        Sofr sofr = new Sofr(curve);
        Calendar calendar = sofr.fixingCalendar();
        Date start = calendar.advance(today, new Period(1, TimeUnit.YEARS));
        Date end = calendar.advance(start, new Period(2, TimeUnit.YEARS));
        Schedule schedule = new Schedule(start, end, new Period(6, TimeUnit.MONTHS),
                calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        OvernightIndexedSwap source = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, 0.03, new Actual360(), sofr, 0.0, 2,
                BusinessDayConvention.FOLLOWING, calendar, true,
                RateAveraging.Compound, 5, 2, true, null);
        NonstandardSwap converted = new NonstandardSwap(source);
        OvernightIndexedCoupon sourceCoupon =
                (OvernightIndexedCoupon) source.overnightLeg().get(0);
        OvernightIndexedCoupon convertedCoupon =
                (OvernightIndexedCoupon) converted.floatingLeg().get(0);

        check(convertedCoupon.fixingDays() == sourceCoupon.fixingDays(),
                "converted fixingDays differs from source");
        check(convertedCoupon.lockoutDays() == sourceCoupon.lockoutDays(),
                "converted lockoutDays differs from source");
        check(convertedCoupon.applyObservationShift()
                        == sourceCoupon.applyObservationShift(),
                "converted applyObservationShift differs from source");
        checkDateListEquals(convertedCoupon.valueDates(), sourceCoupon.valueDates(),
                "converted valueDates");
        checkDateListEquals(convertedCoupon.fixingDates(), sourceCoupon.fixingDates(),
                "converted fixingDates");

        OvernightIndexedSwap simpleSource = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, 0.03, new Actual360(), sofr, 0.0, 2,
                BusinessDayConvention.FOLLOWING, calendar, false,
                RateAveraging.Simple, null, 0, false, null);
        NonstandardSwap simpleConverted = new NonstandardSwap(simpleSource);
        OvernightIndexedCoupon simpleConvertedCoupon =
                (OvernightIndexedCoupon) simpleConverted.floatingLeg().get(0);
        check(simpleConvertedCoupon.averagingMethod() == RateAveraging.Simple,
                "simple converted averagingMethod");

        // Java adaptation: OvernightIndexedSwap is priced by
        // DiscountingSwapEngine while NonstandardSwap (a plain Swap) is
        // priced by DiscountingMultiLegSwapEngine; the NPVs must agree.
        DiscountingSwapEngine swapEngine = new DiscountingSwapEngine(curve);
        DiscountingMultiLegSwapEngine multiLegEngine =
                new DiscountingMultiLegSwapEngine(curve);
        source.setPricingEngine(swapEngine);
        converted.setPricingEngine(multiLegEngine);
        simpleSource.setPricingEngine(swapEngine);
        simpleConverted.setPricingEngine(multiLegEngine);
        double npvDifference = converted.NPV() - source.NPV();
        if (Math.abs(npvDifference) > 1.0e-12)
            boostErrors.add("converted NPV differs from source NPV"
                    + "\n    difference: " + npvDifference);
        double simpleDifference = simpleConverted.NPV() - simpleSource.NPV();
        if (Math.abs(simpleDifference) > 1.0e-12)
            boostErrors.add("simple converted NPV differs from source NPV"
                    + "\n    difference: " + simpleDifference);

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testSettlementDaysEffectiveDateConflict
    // ------------------------------------------------------------------

    @Test
    void testSettlementDaysEffectiveDateConflict() {
        message("Testing that MakeOIS rejects "
                + "settlementDays and effectiveDate together...");

        SavedSettings backup = new SavedSettings();
        try {
            Date today = new Date(5, Month.FEBRUARY, 2009);
            setEvaluationDate(today);

            RelinkableHandle<YieldTermStructure> yts = new RelinkableHandle<>();
            yts.linkTo(new FlatForward(today, 0.05, new Actual365Fixed()), true);

            Estr index = new Estr(yts);
            Date effectiveDate = new Date(9, Month.FEBRUARY, 2009);

            // settlementDays first, then effectiveDate
            checkExpectedMessage(
                    () -> new MakeOIS(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .withSettlementDays(2)
                            .withEffectiveDate(effectiveDate)
                            .makeSwap(),
                    "cannot set both");

            // effectiveDate first, then settlementDays
            checkExpectedMessage(
                    () -> new MakeOIS(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .withEffectiveDate(effectiveDate)
                            .withSettlementDays(2)
                            .makeSwap(),
                    "cannot set both");

            // withSettlementDays alone works
            OvernightIndexedSwap swap1 =
                    new MakeOIS(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .withSettlementDays(2)
                            .makeSwap();
            check(!TimeUtils.equals(swap1.startDate(), new Date()),
                    "withSettlementDays alone produced a null start date");

            // withEffectiveDate alone works
            OvernightIndexedSwap swap2 =
                    new MakeOIS(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .withEffectiveDate(effectiveDate)
                            .makeSwap();
            checkDateEquals(swap2.startDate(), effectiveDate,
                    "withEffectiveDate alone start date");

            // neither set (constructor defaults) works
            OvernightIndexedSwap swap3 =
                    new MakeOIS(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .makeSwap();
            check(!TimeUtils.equals(swap3.startDate(), new Date()),
                    "constructor defaults produced a null start date");

            checkBoostErrors();
        } finally {
            backup.restore();
        }
    }

    // ------------------------------------------------------------------
    // Official testRoundingPrecision
    // ------------------------------------------------------------------

    @Test
    void testRoundingPrecision() {

        message("Testing rounding of the compounded rate in overnight-indexed swaps...");

        CommonVars vars = new CommonVars();

        int precision = 6;
        double fixedRate = 0.03;
        Period length = new Period(2, TimeUnit.YEARS);

        OvernightIndexedSwap plainSwap =
                vars.makeSwap(length, fixedRate, 0.0, false);
        OvernightIndexedSwap roundedSwap =
                vars.makeSwap(length, fixedRate, 0.0, false, null, 0,
                        RateAveraging.Compound, precision);

        check(roundedSwap.roundingPrecision() != null
                        && roundedSwap.roundingPrecision() == precision,
                "roundedSwap roundingPrecision != " + precision);
        check(plainSwap.roundingPrecision() == null,
                "plainSwap unexpectedly has a roundingPrecision");

        Rounding round = new ClosestRounding(precision, 5);
        boolean anyRoundingApplied = false;
        for (int i = 0; i < roundedSwap.overnightLeg().size(); ++i) {
            Coupon rounded = (Coupon) roundedSwap.overnightLeg().get(i);
            Coupon plain = (Coupon) plainSwap.overnightLeg().get(i);

            // the projected rate is not affected by the rounding...
            if (Math.abs(rounded.rate() - plain.rate()) > 1.0e-15)
                boostErrors.add("rounding changed the projected rate:"
                        + "\n    without rounding: " + plain.rate()
                        + "\n    with rounding:    " + rounded.rate());

            // ...but the amount is computed off the rounded rate
            double expected = rounded.nominal() * round.value(rounded.rate())
                    * rounded.accrualPeriod();
            if (Math.abs(rounded.amount() - expected) > 1.0e-10)
                boostErrors.add("amount not consistent with the rounded rate:"
                        + "\n    expected:   " + expected
                        + "\n    calculated: " + rounded.amount());

            if (rounded.amount() != plain.amount())
                anyRoundingApplied = true;
        }
        if (!anyRoundingApplied)
            boostErrors.add("all coupon amounts unchanged; "
                    + "rounding precision was not propagated to the overnight leg");

        // the engine prices off the rounded amounts, so the leg NPV
        // remains consistent with the discounted sum of the cashflows
        double calculated = roundedSwap.overnightLegNPV();
        double expectedNPV = 0.0;
        for (CashFlow cf : roundedSwap.overnightLeg())
            expectedNPV += cf.amount()
                    * vars.estrTermStructure.currentLink().discount(cf.date());
        if (Math.abs(calculated - expectedNPV) > 1.0e-10)
            boostErrors.add("overnight-leg NPV inconsistent with discounted rounded cashflows:"
                    + "\n    NPV:            " + calculated
                    + "\n    discounted sum: " + expectedNPV);

        // MakeOIS solves the ATM rate on the same rounded coupons the
        // returned swap is built with, so the swap is at market
        OvernightIndexedSwap atmSwap =
                vars.makeSwap(length, null, 0.0, false, null, 0,
                        RateAveraging.Compound, precision);
        if (Math.abs(atmSwap.NPV()) > 1.0e-10)
            boostErrors.add("ATM swap with rounding does not price to zero:"
                    + "\n    NPV: " + atmSwap.NPV());

        // the constructor propagates the rounding precision like MakeOIS
        OvernightIndexedSwap ctorSwap = new OvernightIndexedSwap(
                Swap.Type.Payer, vars.nominal,
                roundedSwap.fixedSchedule(),
                fixedRate, vars.fixedEstrDayCount,
                roundedSwap.overnightSchedule(),
                vars.estrIndex, 0.0, 0, BusinessDayConvention.FOLLOWING,
                EMPTY_CALENDAR, false, RateAveraging.Compound,
                null, 0, false, precision);
        for (int i = 0; i < ctorSwap.overnightLeg().size(); ++i) {
            double viaCtor = ctorSwap.overnightLeg().get(i).amount();
            double viaMakeOIS = roundedSwap.overnightLeg().get(i).amount();
            if (viaCtor != viaMakeOIS)
                boostErrors.add("constructor and MakeOIS produce different rounded amounts:"
                        + "\n    constructor: " + viaCtor
                        + "\n    MakeOIS:     " + viaMakeOIS);
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testSpotDateFromNonBusinessEvaluationDate
    // ------------------------------------------------------------------

    @Test
    void testSpotDateFromNonBusinessEvaluationDate() {

        message("Testing that the OIS spot date is calculated from "
                + "the actual evaluation date when the latter is not a "
                + "business day...");

        // Saturday
        Date today = new Date(20, Month.JUNE, 2026);
        setEvaluationDate(today);

        Estr index = new Estr();
        Calendar calendar = index.fixingCalendar();

        // settlement days are counted from the actual trade date,
        // not from the next business day
        Date expectedStart = calendar.advance(today, 2, TimeUnit.DAYS);

        OvernightIndexedSwap swap = new MakeOIS(new Period(1, TimeUnit.YEARS), index)
                .withFixedRate(0.03)
                .withSettlementDays(2)
                .makeSwap();

        if (!TimeUtils.equals(swap.startDate(), expectedStart))
            fail("OIS start date not calculated from the actual "
                    + "evaluation date:\n"
                    + "    expected: " + expectedStart + "\n"
                    + "    obtained: " + swap.startDate());
    }

    // ------------------------------------------------------------------
    // Official testSettlementCalendar
    // ------------------------------------------------------------------

    @Test
    void testSettlementCalendar() {

        message("Testing that the OIS spot date can be calculated "
                + "on an explicit settlement calendar...");

        // 3 July 2026 is a TARGET business day, but a US holiday
        // (Independence Day observed), so the settlement calendar and the
        // index fixing calendar diverge between here and the spot date.
        Date today = new Date(2, Month.JULY, 2026);
        setEvaluationDate(today);

        Estr index = new Estr();
        Calendar settlementCalendar = new JointCalendar(new Target(),
                new UnitedStates(UnitedStates.Market.Settlement));

        Date expectedStart = settlementCalendar.advance(today, 2, TimeUnit.DAYS);

        OvernightIndexedSwap swap = new MakeOIS(new Period(1, TimeUnit.YEARS), index)
                .withFixedRate(0.03)
                .withSettlementDays(2)
                .withSettlementCalendar(settlementCalendar)
                .makeSwap();

        if (!TimeUtils.equals(swap.startDate(), expectedStart))
            fail("OIS start date not calculated on the settlement "
                    + "calendar:\n"
                    + "    expected: " + expectedStart + "\n"
                    + "    obtained: " + swap.startDate());

        // sanity check: the two calendars must actually diverge here
        check(!TimeUtils.equals(expectedStart,
                        index.fixingCalendar().advance(today, 2, TimeUnit.DAYS)),
                "expectedStart equals the fixing-calendar spot date");

        checkBoostErrors();
    }
}
