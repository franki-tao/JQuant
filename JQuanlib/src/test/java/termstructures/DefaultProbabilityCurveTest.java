package termstructures;

import jquant.Handle;
import jquant.Protection;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.IndexManager;
import jquant.instruments.CreditDefaultSwap;
import jquant.math.interpolations.impl.BackwardFlat;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.math.interpolations.impl.LogLinear;
import jquant.patterns.Observer;
import jquant.pricingengines.credit.MidPointCdsEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.credit.DefaultDensityTraits;
import jquant.termstructures.credit.DefaultProbabilityHelper;
import jquant.termstructures.credit.DefaultProbabilityIterativeBootstrap;
import jquant.termstructures.credit.DefaultProbabilityTraits;
import jquant.termstructures.credit.FlatHazardRate;
import jquant.termstructures.credit.HazardRateTraits;
import jquant.termstructures.credit.InterpolatedHazardRateCurve;
import jquant.termstructures.credit.PiecewiseDefaultCurve;
import jquant.termstructures.credit.SpreadCdsHelper;
import jquant.termstructures.credit.SurvivalProbabilityTraits;
import jquant.termstructures.credit.UpfrontCdsHelper;
import jquant.termstructures.yield.DiscountCurve;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.ZeroCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.WeekendsOnly;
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
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/defaultprobabilitycurves.cpp} tests
 * (suite {@code DefaultProbabilityCurveTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; the messages are accumulated and the test fails at the end. Official
 * {@code BOOST_TEST_MESSAGE} is printed.
 */
public class DefaultProbabilityCurveTest {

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

    /** Official {@code QL_CHECK_CLOSE}/{@code BOOST_CHECK_CLOSE}: percentage-relative. */
    private void checkClose(double calculated, double expected, double tolerance) {
        if (Math.abs(calculated - expected) > Math.abs(expected) * tolerance / 100.0)
            boostErrors.add("Failed to check close\n    calculated: " + calculated
                    + "\n    expected:   " + expected);
    }

    private static void setEvaluationDate(Date d) {
        Settings.instance.evaluationDate().equal(d);
    }

    // ------------------------------------------------------------------
    // Official testDefaultProbability
    // ------------------------------------------------------------------

    @Test
    void testDefaultProbability() {
        message("Testing default-probability structure...");

        double hazardRate = 0.0100;
        Handle<Quote> hazardRateQuote =
                new Handle<>(new SimpleQuote(hazardRate), true);
        DayCounter dayCounter = new Actual360();
        Calendar calendar = new Target();
        int n = 20;

        double tolerance = 1.0e-10;
        Date today = Settings.instance.evaluationDate().Date();
        Date startDate = today;
        Date endDate = startDate;

        FlatHazardRate flatHazardRate =
                new FlatHazardRate(startDate, hazardRateQuote, dayCounter);

        for (int i = 0; i < n; i++) {
            startDate = endDate;
            endDate = calendar.advance(endDate, 1, TimeUnit.YEARS);

            double pStart = flatHazardRate.defaultProbability(startDate);
            double pEnd = flatHazardRate.defaultProbability(endDate);

            double pBetweenComputed =
                    flatHazardRate.defaultProbability(startDate, endDate);

            double pBetween = pEnd - pStart;

            if (Math.abs(pBetween - pBetweenComputed) > tolerance)
                boostErrors.add(
                        "Failed to reproduce probability(d1, d2) "
                                + "for default probability structure\n"
                                + "    calculated probability: "
                                + String.format(Locale.ROOT, "%.12f", pBetweenComputed)
                                + "\n    expected probability:   "
                                + String.format(Locale.ROOT, "%.12f", pBetween));

            double t2 = dayCounter.yearFraction(today, endDate);
            double timeProbability = flatHazardRate.defaultProbability(t2);
            double dateProbability =
                    flatHazardRate.defaultProbability(endDate);

            if (Math.abs(timeProbability - dateProbability) > tolerance)
                boostErrors.add(
                        "single-time probability and single-date probability do not match\n"
                                + "    time probability: " + timeProbability
                                + "\n    date probability: " + dateProbability);

            double t1 = dayCounter.yearFraction(today, startDate);
            timeProbability = flatHazardRate.defaultProbability(t1, t2);
            dateProbability = flatHazardRate.defaultProbability(startDate, endDate);

            if (Math.abs(timeProbability - dateProbability) > tolerance)
                boostErrors.add(
                        "double-time probability and double-date probability do not match\n"
                                + "    time probability: " + timeProbability
                                + "\n    date probability: " + dateProbability);
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testFlatHazardRate
    // ------------------------------------------------------------------

    @Test
    void testFlatHazardRate() {
        message("Testing flat hazard rate...");

        double hazardRate = 0.0100;
        Handle<Quote> hazardRateQuote =
                new Handle<>(new SimpleQuote(hazardRate), true);
        DayCounter dayCounter = new Actual360();
        Calendar calendar = new Target();
        int n = 20;

        double tolerance = 1.0e-10;
        Date today = Settings.instance.evaluationDate().Date();
        Date startDate = today;
        Date endDate = startDate;

        FlatHazardRate flatHazardRate =
                new FlatHazardRate(today, hazardRateQuote, dayCounter);

        for (int i = 0; i < n; i++) {
            endDate = calendar.advance(endDate, 1, TimeUnit.YEARS);
            double t = dayCounter.yearFraction(startDate, endDate);
            double probability = 1.0 - Math.exp(-hazardRate * t);
            double computedProbability = flatHazardRate.defaultProbability(t);

            if (Math.abs(probability - computedProbability) > tolerance)
                boostErrors.add(
                        "Failed to reproduce probability for flat hazard rate\n"
                                + "    calculated probability: " + computedProbability
                                + "\n    expected probability:   " + probability);
        }

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testBootstrapFromSpread / testBootstrapFromUpfront
    // ------------------------------------------------------------------

    private void testBootstrapFromSpread(DefaultProbabilityTraits traits,
                                         Interpolator interpolator) {
        Calendar calendar = new Target();

        Date today = Settings.instance.evaluationDate().Date();

        int settlementDays = 1;

        double[] quote = {0.005, 0.006, 0.007, 0.009};
        int[] n = {1, 2, 3, 5};

        Frequency frequency = Frequency.QUARTERLY;
        BusinessDayConvention convention = BusinessDayConvention.FOLLOWING;
        DateGenerationRule rule = DateGenerationRule.TWENTIETH_IMM;
        DayCounter dayCounter =
                new Thirty360(Thirty360.Convention.BondBasis);
        double recoveryRate = 0.4;

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new FlatForward(today, 0.06, new Actual360()),
                true);

        List<DefaultProbabilityHelper> helpers = new ArrayList<>();

        for (int i = 0; i < n.length; i++)
            helpers.add(new SpreadCdsHelper(
                    quote[i], new Period(n[i], TimeUnit.YEARS),
                    settlementDays, calendar,
                    frequency, convention, rule,
                    dayCounter, recoveryRate,
                    discountCurve));

        RelinkableHandle<DefaultProbabilityTermStructure> piecewiseCurve =
                new RelinkableHandle<>();
        piecewiseCurve.linkTo(
                new PiecewiseDefaultCurve(traits, interpolator, today, helpers,
                        new Thirty360(Thirty360.Convention.BondBasis)), true);

        double notional = 1.0;
        double tolerance = 1.0e-6;

        {
            SavedSettings restore = new SavedSettings();
            try {
                // ensure apple-to-apple comparison
                Settings.instance.setIncludeTodaysCashFlows(true);

                for (int i = 0; i < n.length; i++) {
                    Date protectionStart = today.add(settlementDays);
                    Date startDate = calendar.adjust(protectionStart, convention);
                    Date endDate = today.add(new Period(n[i], TimeUnit.YEARS));

                    Schedule schedule = new Schedule(startDate, endDate,
                            new Period(frequency), calendar,
                            convention, BusinessDayConvention.UNADJUSTED,
                            rule, false, new Date(), new Date());

                    CreditDefaultSwap cds = new CreditDefaultSwap(
                            Protection.Side.Buyer, notional, quote[i],
                            schedule, convention, dayCounter,
                            true, true, protectionStart,
                            null, new DayCounter(), true, new Date(), 3);
                    cds.setPricingEngine(new MidPointCdsEngine(
                            piecewiseCurve, recoveryRate, discountCurve));

                    // test
                    double inputRate = quote[i];
                    double computedRate = cds.fairSpread();
                    if (Math.abs(inputRate - computedRate) > tolerance)
                        boostErrors.add(
                                "Failed to reproduce fair spread for " + n[i]
                                        + "Y credit-default swaps\n"
                                        + "    computed rate: " + computedRate
                                        + "\n    input rate:    " + inputRate);
                }
            } finally {
                restore.restore();
            }
        }
    }

    private void testBootstrapFromUpfront(DefaultProbabilityTraits traits,
                                          Interpolator interpolator) {
        Calendar calendar = new Target();

        Date today = Settings.instance.evaluationDate().Date();

        int settlementDays = 1;

        double[] quote = {0.01, 0.02, 0.04, 0.06};
        int[] n = {2, 3, 5, 7};

        double fixedRate = 0.05;
        Frequency frequency = Frequency.QUARTERLY;
        BusinessDayConvention convention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        DateGenerationRule rule = DateGenerationRule.CDS;
        DayCounter dayCounter = new Actual360();
        double recoveryRate = 0.4;
        int upfrontSettlementDays = 3;

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new FlatForward(today, 0.06, new Actual360()),
                true);

        List<DefaultProbabilityHelper> helpers = new ArrayList<>();

        for (int i = 0; i < n.length; i++)
            helpers.add(new UpfrontCdsHelper(
                    quote[i], fixedRate,
                    new Period(n[i], TimeUnit.YEARS),
                    settlementDays, calendar,
                    frequency, convention, rule,
                    dayCounter, recoveryRate,
                    discountCurve,
                    upfrontSettlementDays,
                    true, true, new Date(), new Actual360(true)));

        RelinkableHandle<DefaultProbabilityTermStructure> piecewiseCurve =
                new RelinkableHandle<>();
        piecewiseCurve.linkTo(
                new PiecewiseDefaultCurve(traits, interpolator, today, helpers,
                        new Thirty360(Thirty360.Convention.BondBasis)), true);

        double notional = 1.0;
        double tolerance = 1.0e-6;

        {
            SavedSettings backup = new SavedSettings();
            try {
                // ensure apple-to-apple comparison
                Settings.instance.setIncludeTodaysCashFlows(true);

                for (int i = 0; i < n.length; i++) {
                    Date protectionStart = today.add(settlementDays);
                    Date startDate = protectionStart;
                    Date endDate = CreditDefaultSwap.cdsMaturity(
                            today, new Period(n[i], TimeUnit.YEARS), rule);
                    Date upfrontDate = calendar.advance(today,
                            upfrontSettlementDays,
                            TimeUnit.DAYS,
                            convention);

                    Schedule schedule = new Schedule(startDate, endDate,
                            new Period(frequency), calendar,
                            convention, BusinessDayConvention.UNADJUSTED,
                            rule, false, new Date(), new Date());

                    CreditDefaultSwap cds = new CreditDefaultSwap(
                            Protection.Side.Buyer, notional,
                            quote[i], fixedRate,
                            schedule, convention, dayCounter,
                            true, true, protectionStart,
                            upfrontDate,
                            null,
                            new Actual360(true),
                            true, new Date(), 3);
                    cds.setPricingEngine(new MidPointCdsEngine(
                            piecewiseCurve, recoveryRate, discountCurve, true));

                    // test
                    double inputUpfront = quote[i];
                    double computedUpfront = cds.fairUpfront();
                    if (Math.abs(inputUpfront - computedUpfront) > tolerance)
                        boostErrors.add(
                                "Failed to reproduce fair upfront for " + n[i]
                                        + "Y credit-default swaps\n"
                                        + "    computed: " + computedUpfront
                                        + "\n    expected: " + inputUpfront);
                }
            } finally {
                backup.restore();
            }
        }
    }

    // ------------------------------------------------------------------
    // Consistency cases
    // ------------------------------------------------------------------

    @Test
    void testFlatHazardConsistency() {
        message("Testing piecewise-flat hazard-rate consistency...");
        testBootstrapFromSpread(new HazardRateTraits(), new BackwardFlat());
        testBootstrapFromUpfront(new HazardRateTraits(), new BackwardFlat());
        checkBoostErrors();
    }

    @Test
    void testFlatDensityConsistency() {
        message("Testing piecewise-flat default-density consistency...");
        testBootstrapFromSpread(new DefaultDensityTraits(), new BackwardFlat());
        testBootstrapFromUpfront(new DefaultDensityTraits(), new BackwardFlat());
        checkBoostErrors();
    }

    @Test
    void testLinearDensityConsistency() {
        message("Testing piecewise-linear default-density consistency...");
        testBootstrapFromSpread(new DefaultDensityTraits(), new Linear());
        testBootstrapFromUpfront(new DefaultDensityTraits(), new Linear());
        checkBoostErrors();
    }

    @Test
    void testLogLinearSurvivalConsistency() {
        message("Testing log-linear survival-probability consistency...");
        testBootstrapFromSpread(new SurvivalProbabilityTraits(), new LogLinear());
        testBootstrapFromUpfront(new SurvivalProbabilityTraits(), new LogLinear());
        checkBoostErrors();
    }

    @Test
    void testSingleInstrumentBootstrap() {
        message("Testing single-instrument curve bootstrap...");

        Calendar calendar = new Target();

        Date today = Settings.instance.evaluationDate().Date();

        int settlementDays = 0;

        double quote = 0.005;
        Period tenor = new Period(2, TimeUnit.YEARS);

        Frequency frequency = Frequency.QUARTERLY;
        BusinessDayConvention convention = BusinessDayConvention.FOLLOWING;
        DateGenerationRule rule = DateGenerationRule.TWENTIETH_IMM;
        DayCounter dayCounter =
                new Thirty360(Thirty360.Convention.BondBasis);
        double recoveryRate = 0.4;

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new FlatForward(today, 0.06, new Actual360()),
                true);

        List<DefaultProbabilityHelper> helpers = new ArrayList<>(1);

        helpers.add(new SpreadCdsHelper(quote, tenor,
                settlementDays, calendar,
                frequency, convention, rule,
                dayCounter, recoveryRate,
                discountCurve));

        PiecewiseDefaultCurve defaultCurve =
                new PiecewiseDefaultCurve(new HazardRateTraits(),
                        new BackwardFlat(), today, helpers, dayCounter);
        defaultCurve.recalculate();

        checkBoostErrors();
    }

    @Test
    void testUpfrontBootstrap() {
        message("Testing bootstrap on upfront quotes...");

        // Setting this to false would prevent the upfront from being used.
        // By checking that the bootstrap works, we indirectly check that
        // UpfrontCdsHelper::impliedQuote() overrides it.
        Settings.instance.setIncludeTodaysCashFlows(false);

        testBootstrapFromUpfront(new HazardRateTraits(), new BackwardFlat());

        // This checks that UpfrontCdsHelper::impliedQuote() didn't
        // override the flag permanently; after the bootstrap, it should
        // go back to its previous value.
        Boolean flag = Settings.instance.includeTodaysCashFlows().orElse(null);
        if (!Boolean.FALSE.equals(flag))
            boostErrors.add("Cash-flow settings improperly modified");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Official testIterativeBootstrapRetries
    // ------------------------------------------------------------------

    @Test
    void testIterativeBootstrapRetries() {
        message("Testing iterative bootstrap with retries...");

        Date asof = new Date(1, Month.APRIL, 2020);
        setEvaluationDate(asof);
        DayCounter tsDayCounter = new Actual365Fixed();

        // USD discount curve built out of FedFunds OIS swaps.
        List<Date> usdCurveDates = List.of(
                new Date(1, Month.APRIL, 2020),
                new Date(2, Month.APRIL, 2020),
                new Date(14, Month.APRIL, 2020),
                new Date(21, Month.APRIL, 2020),
                new Date(28, Month.APRIL, 2020),
                new Date(6, Month.MAY, 2020),
                new Date(5, Month.JUNE, 2020),
                new Date(7, Month.JULY, 2020),
                new Date(5, Month.AUGUST, 2020),
                new Date(8, Month.SEPTEMBER, 2020),
                new Date(7, Month.OCTOBER, 2020),
                new Date(5, Month.NOVEMBER, 2020),
                new Date(7, Month.DECEMBER, 2020),
                new Date(6, Month.JANUARY, 2021),
                new Date(5, Month.FEBRUARY, 2021),
                new Date(5, Month.MARCH, 2021),
                new Date(7, Month.APRIL, 2021),
                new Date(4, Month.APRIL, 2022),
                new Date(3, Month.APRIL, 2023),
                new Date(3, Month.APRIL, 2024),
                new Date(3, Month.APRIL, 2025),
                new Date(5, Month.APRIL, 2027),
                new Date(3, Month.APRIL, 2030),
                new Date(3, Month.APRIL, 2035),
                new Date(3, Month.APRIL, 2040),
                new Date(4, Month.APRIL, 2050));

        List<Double> usdCurveDfs = List.of(
                1.000000000,
                0.999955835,
                0.999931070,
                0.999914629,
                0.999902799,
                0.999887990,
                0.999825782,
                0.999764392,
                0.999709076,
                0.999647785,
                0.999594638,
                0.999536198,
                0.999483093,
                0.999419291,
                0.999379417,
                0.999324981,
                0.999262356,
                0.999575101,
                0.996135441,
                0.995228348,
                0.989366687,
                0.979271200,
                0.961150726,
                0.926265361,
                0.891640651,
                0.839314063);

        Handle<YieldTermStructure> usdYts =
                new Handle<>(new DiscountCurve(usdCurveDates, usdCurveDfs,
                        tsDayCounter), true);

        // CDS spreads
        List<Period> cdsPeriods = List.of(
                new Period(6, TimeUnit.MONTHS),
                new Period(1, TimeUnit.YEARS),
                new Period(2, TimeUnit.YEARS),
                new Period(3, TimeUnit.YEARS),
                new Period(4, TimeUnit.YEARS),
                new Period(5, TimeUnit.YEARS));
        double[] cdsSpreads = {
                2.957980250,
                3.076933100,
                2.944524520,
                2.844498960,
                2.769234420,
                2.713474100};
        double recoveryRate = 0.035;

        // Conventions
        int settlementDays = 1;
        Calendar calendar = new WeekendsOnly();
        Frequency frequency = Frequency.QUARTERLY;
        BusinessDayConvention paymentConvention =
                BusinessDayConvention.FOLLOWING;
        DateGenerationRule rule = DateGenerationRule.CDS2015;
        DayCounter dayCounter = new Actual360();
        DayCounter lastPeriodDayCounter = new Actual360(true);

        // Create the CDS spread helpers.
        List<DefaultProbabilityHelper> instruments = new ArrayList<>();
        for (int i = 0; i < cdsSpreads.length; i++)
            instruments.add(new SpreadCdsHelper(
                    cdsSpreads[i], cdsPeriods.get(i), settlementDays, calendar,
                    frequency, paymentConvention, rule, dayCounter,
                    recoveryRate, usdYts, true, true, new Date(),
                    lastPeriodDayCounter));

        // Create the default curve with the default IterativeBootstrap.
        DefaultProbabilityTermStructure dptsDefault =
                new PiecewiseDefaultCurve(new SurvivalProbabilityTraits(),
                        new LogLinear(), asof, instruments, tsDayCounter);

        // Check that the default curve throws by requesting a default
        // probability.
        Date testDate = new Date(21, Month.DECEMBER, 2020);
        checkExceptionMessage(() -> dptsDefault.survivalProbability(testDate),
                "1st iteration: failed at 1st alive instrument");

        // Create the default curve with an IterativeBootstrap allowing for
        // 4 retries.
        // Use a maxFactor value of 1.0 so that we still use the previous
        // survival probability at each pillar. In other words, the survival
        // probability cannot increase with time so best max at current
        // pillar is the previous pillar's value - there is no point
        // increasing it on a retry.
        DefaultProbabilityIterativeBootstrap ib =
                new DefaultProbabilityIterativeBootstrap(
                        null, null, null, 5, 1.0, 10.0);
        DefaultProbabilityTermStructure dptsRetry =
                new PiecewiseDefaultCurve(new SurvivalProbabilityTraits(),
                        new LogLinear(), asof, instruments, tsDayCounter, ib);

        // Check that the default curve still throws. It throws at the third
        // pillar because the survival probability is too low at the second
        // pillar.
        checkExceptionMessage(() -> dptsRetry.survivalProbability(testDate),
                "1st iteration: failed at 3rd alive instrument");

        // Create the default curve with an IterativeBootstrap that allows
        // for 4 retries and does not throw.
        DefaultProbabilityIterativeBootstrap ibNoThrow =
                new DefaultProbabilityIterativeBootstrap(
                        null, null, null, 5, 1.0, 10.0, true, 2);
        DefaultProbabilityTermStructure dptsNoThrow =
                new PiecewiseDefaultCurve(new SurvivalProbabilityTraits(),
                        new LogLinear(), asof, instruments, tsDayCounter,
                        ibNoThrow);
        checkNoThrow(() -> dptsNoThrow.survivalProbability(testDate));

        checkBoostErrors();
    }

    private void checkExceptionMessage(Runnable action, String expectedMessage) {
        try {
            action.run();
            boostErrors.add("Expected exception not thrown (expected message: "
                    + expectedMessage + ")");
        } catch (IllegalArgumentException e) {
            String m = e.getMessage();
            if (m == null || !m.contains(expectedMessage))
                boostErrors.add("Unexpected exception message\n    message:  "
                        + m + "\n    expected: " + expectedMessage);
        }
    }

    private void checkNoThrow(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            boostErrors.add("Unexpected exception thrown: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Official testJumps
    // ------------------------------------------------------------------

    private double[] ratio(List<Date> dates, List<Double> rates,
                           DayCounter dc,
                           List<Handle<Quote>> jumps,
                           List<Date> jumpDates, double t) {
        ZeroCurve yield = new ZeroCurve(dates, rates, dc,
                new NullCalendar(), jumps, jumpDates);
        InterpolatedHazardRateCurve credit =
                new InterpolatedHazardRateCurve(dates, rates, dc,
                        new NullCalendar(), jumps, jumpDates, new Linear());
        double bare = Math.exp(-0.02 * t);
        return new double[]{
                yield.discount(t) / bare,
                credit.survivalProbability(t) / bare};
    }

    @Test
    void testJumps() {
        message("Testing that credit-curve jumps behave like yield-curve jumps...");

        Date today = new Date(15, Month.JUNE, 2024);
        setEvaluationDate(today);
        DayCounter dc = new Actual365Fixed();
        double tolerance = 1.0e-10;

        List<Date> dates = List.of(today, today.add(10 * 365));
        List<Double> rates = List.of(0.02, 0.02);

        Handle<Quote> q = new Handle<>(new SimpleQuote(0.99), true);

        // a jump whose date is already in the past must be ignored
        {
            double[] r = ratio(dates, rates, dc,
                    List.of(q), List.of(today.substract(30)), 1.0);
            double y = r[0];
            double c = r[1];
            checkClose(y, 1.0, tolerance);
            checkClose(c, y, tolerance);
        }
        // a jump on the reference date must be ignored
        {
            double[] r = ratio(dates, rates, dc,
                    List.of(q), List.of(today), 1.0);
            double y = r[0];
            double c = r[1];
            checkClose(y, 1.0, tolerance);
            checkClose(c, y, tolerance);
        }
        // unsorted jump dates: the jump before t applies, the one after does not
        {
            Handle<Quote> a = new Handle<>(new SimpleQuote(0.90), true);
            Handle<Quote> b = new Handle<>(new SimpleQuote(0.95), true);
            double[] r = ratio(dates, rates, dc,
                    List.of(a, b),
                    List.of(today.add(5 * 365), today.add(365)), 2.0);
            double y = r[0];
            double c = r[1];
            checkClose(y, 0.95, tolerance);
            checkClose(c, y, tolerance);
        }
        // a jump inside the interval still applies
        {
            double[] r = ratio(dates, rates, dc,
                    List.of(q), List.of(today.add(180)), 1.0);
            double y = r[0];
            double c = r[1];
            checkClose(y, 0.99, tolerance);
            checkClose(c, y, tolerance);
        }

        checkBoostErrors();
    }
}
