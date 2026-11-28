package instruments;

import jquant.Handle;
import jquant.Protection;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.IborCoupon;
import jquant.indexes.Currencies;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.instruments.CreditDefaultSwap;
import jquant.instruments.MakeCreditDefaultSwap;
import jquant.patterns.Observer;
import jquant.pricingengines.credit.IntegralCdsEngine;
import jquant.pricingengines.credit.IsdaCdsEngine;
import jquant.pricingengines.credit.MidPointCdsEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.credit.FlatHazardRate;
import jquant.termstructures.credit.InterpolatedHazardRateCurve;
import jquant.termstructures.yield.DepositRateHelper;
import jquant.termstructures.yield.DiscountCurve;
import jquant.termstructures.yield.FlatForward;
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
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.calendars.WeekendsOnly;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/creditdefaultswap.cpp} tests
 * (suite {@code CreditDefaultSwapTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; the messages are accumulated and the test fails at the end. Official
 * {@code BOOST_TEST_MESSAGE} is printed.
 */
public class CreditDefaultSwapTest {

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

    /** Official {@code QL_CHECK_SMALL}: absolute comparison. */
    private void checkSmall(double value, double tolerance, String what) {
        if (Math.abs(value) > tolerance)
            boostErrors.add(what + "\n    calculated: " + value
                    + "\n    tolerance:  " + tolerance);
    }

    /** Official {@code QL_CHECK_CLOSE}/{@code BOOST_CHECK_CLOSE}: percentage-relative. */
    private void checkClose(double calculated, double expected, double tolerance,
                            String what) {
        if (Math.abs(calculated - expected) > Math.abs(expected) * tolerance / 100.0)
            boostErrors.add(what + "\n    calculated: " + calculated
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(double expected, double actual, String what) {
        if (Double.compare(expected, actual) != 0)
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(int expected, int actual, String what) {
        if (expected != actual)
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(boolean expected, boolean actual, String what) {
        if (expected != actual)
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(String expected, String actual, String what) {
        if (expected == null ? actual != null : !expected.equals(actual))
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkDate(Date expected, Date actual, String what) {
        if (expected.serialNumber() != actual.serialNumber())
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private static void setEvaluationDate(Date d) {
        Settings.instance.evaluationDate().equal(d);
    }

    // ------------------------------------------------------------------
    // Batch 1
    // ------------------------------------------------------------------

    @Test
    void testCachedValue() {
        message("Testing credit-default swap against cached values...");

        // Initialize curves
        setEvaluationDate(new Date(9, Month.JUNE, 2006));
        Date today = Settings.instance.evaluationDate().Date();
        Calendar calendar = new Target();

        Handle<Quote> hazardRate = new Handle<>(new SimpleQuote(0.01234), true);
        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        probabilityCurve.linkTo(
                new FlatHazardRate(0, calendar, hazardRate, new Actual360()), true);

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(
                new FlatForward(today, 0.06, new Actual360()), true);

        // Build the schedule
        Date issueDate = calendar.advance(today, -1, TimeUnit.YEARS);
        Date maturity = calendar.advance(issueDate, 10, TimeUnit.YEARS);
        Frequency frequency = Frequency.SEMIANNUAL;
        BusinessDayConvention convention = BusinessDayConvention.MODIFIED_FOLLOWING;

        Schedule schedule = new Schedule(issueDate, maturity,
                new Period(frequency), calendar, convention, convention,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        // Build the CDS
        double fixedRate = 0.0120;
        DayCounter dayCount = new Actual360();
        double notional = 10000.0;
        double recoveryRate = 0.4;

        CreditDefaultSwap cds = new CreditDefaultSwap(Protection.Side.Seller,
                notional, fixedRate, schedule, convention, dayCount, true, true);
        cds.setPricingEngine(new MidPointCdsEngine(probabilityCurve,
                recoveryRate, discountCurve));

        double npv = 295.0153398;
        double fairRate = 0.007517539081;

        double calculatedNpv = cds.NPV();
        double calculatedFairRate = cds.fairSpread();
        double tolerance = 1.0e-7;

        if (Math.abs(calculatedNpv - npv) > tolerance)
            boostErrors.add("Failed to reproduce NPV with mid-point engine\n"
                    + "    calculated NPV: " + calculatedNpv + "\n"
                    + "    expected NPV:   " + npv);

        if (Math.abs(calculatedFairRate - fairRate) > tolerance)
            boostErrors.add("Failed to reproduce fair rate with mid-point engine\n"
                    + "    calculated fair rate: " + calculatedFairRate + "\n"
                    + "    expected fair rate:   " + fairRate);

        cds.setPricingEngine(new IntegralCdsEngine(new Period(1, TimeUnit.DAYS),
                probabilityCurve, recoveryRate, discountCurve));

        calculatedNpv = cds.NPV();
        calculatedFairRate = cds.fairSpread();
        tolerance = 1.0e-5;

        if (Math.abs(calculatedNpv - npv) > notional * tolerance * 10)
            boostErrors.add("Failed to reproduce NPV with integral engine "
                    + "(step = 1 day)\n"
                    + "    calculated NPV: " + calculatedNpv + "\n"
                    + "    expected NPV:   " + npv);

        if (Math.abs(calculatedFairRate - fairRate) > tolerance)
            boostErrors.add("Failed to reproduce fair rate with integral engine "
                    + "(step = 1 day)\n"
                    + "    calculated fair rate: " + calculatedFairRate + "\n"
                    + "    expected fair rate:   " + fairRate);

        cds.setPricingEngine(new IntegralCdsEngine(new Period(1, TimeUnit.WEEKS),
                probabilityCurve, recoveryRate, discountCurve));

        calculatedNpv = cds.NPV();
        calculatedFairRate = cds.fairSpread();
        tolerance = 1.0e-5;

        if (Math.abs(calculatedNpv - npv) > notional * tolerance * 10)
            boostErrors.add("Failed to reproduce NPV with integral engine "
                    + "(step = 1 week)\n"
                    + "    calculated NPV: " + calculatedNpv + "\n"
                    + "    expected NPV:   " + npv);

        if (Math.abs(calculatedFairRate - fairRate) > tolerance)
            boostErrors.add("Failed to reproduce fair rate with integral engine "
                    + "(step = 1 week)\n"
                    + "    calculated fair rate: " + calculatedFairRate + "\n"
                    + "    expected fair rate:   " + fairRate);

        checkBoostErrors();
    }

    @Test
    void testCachedMarketValue() {
        message("Testing credit-default swap against cached market values...");

        setEvaluationDate(new Date(9, Month.JUNE, 2006));
        Date evalDate = Settings.instance.evaluationDate().Date();
        Calendar calendar = new UnitedStates(UnitedStates.Market.GovernmentBond);

        List<Date> discountDates = Arrays.asList(
                evalDate,
                calendar.advance(evalDate, 1, TimeUnit.WEEKS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 1, TimeUnit.MONTHS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 2, TimeUnit.MONTHS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 3, TimeUnit.MONTHS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 6, TimeUnit.MONTHS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 12, TimeUnit.MONTHS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 2, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 3, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 4, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 5, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 6, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 7, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 8, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 9, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 10, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 15, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING));

        List<Double> dfs = Arrays.asList(
                1.0,
                0.9990151375768731,
                0.99570502636871183,
                0.99118260474528685,
                0.98661167950906203,
                0.9732592953359388,
                0.94724424481038083,
                0.89844996737120875,
                0.85216647839921411,
                0.80775477692556874,
                0.76517289234200347,
                0.72401019553182933,
                0.68503909569219212,
                0.64797499814013748,
                0.61263171936255534,
                0.5791942350748791,
                0.43518868769953606);

        DayCounter curveDayCounter = new Actual360();

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(
                new DiscountCurve(discountDates, dfs, curveDayCounter), true);

        DayCounter dayCounter = new Thirty360(Thirty360.Convention.BondBasis);
        List<Date> dates = Arrays.asList(
                evalDate,
                calendar.advance(evalDate, 6, TimeUnit.MONTHS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 1, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 2, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 3, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 4, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 5, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 7, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING),
                calendar.advance(evalDate, 10, TimeUnit.YEARS,
                        BusinessDayConvention.MODIFIED_FOLLOWING));

        List<Double> defaultProbabilities = Arrays.asList(
                0.0000,
                0.0047,
                0.0093,
                0.0286,
                0.0619,
                0.0953,
                0.1508,
                0.2288,
                0.3666);

        List<Double> hazardRates = new ArrayList<>();
        hazardRates.add(0.0);
        for (int i = 1; i < dates.size(); ++i) {
            double t1 = dayCounter.yearFraction(dates.get(0), dates.get(i - 1));
            double t2 = dayCounter.yearFraction(dates.get(0), dates.get(i));
            double S1 = 1.0 - defaultProbabilities.get(i - 1);
            double S2 = 1.0 - defaultProbabilities.get(i);
            hazardRates.add(Math.log(S1 / S2) / (t2 - t1));
        }

        RelinkableHandle<DefaultProbabilityTermStructure> piecewiseFlatHazardRate =
                new RelinkableHandle<>();
        piecewiseFlatHazardRate.linkTo(
                new InterpolatedHazardRateCurve(dates, hazardRates,
                        new Thirty360(Thirty360.Convention.BondBasis)), true);

        // Testing credit default swap

        // Build the schedule
        Date issueDate = new Date(20, Month.MARCH, 2006);
        Date maturity = new Date(20, Month.JUNE, 2013);
        Frequency cdsFrequency = Frequency.SEMIANNUAL;
        BusinessDayConvention cdsConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;

        Schedule schedule = new Schedule(issueDate, maturity,
                new Period(cdsFrequency), calendar, cdsConvention, cdsConvention,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        // Build the CDS
        double recoveryRate = 0.25;
        double fixedRate = 0.0224;
        DayCounter dayCount = new Actual360();
        double cdsNotional = 100.0;

        CreditDefaultSwap cds = new CreditDefaultSwap(Protection.Side.Seller,
                cdsNotional, fixedRate, schedule, cdsConvention, dayCount,
                true, true);
        cds.setPricingEngine(new MidPointCdsEngine(piecewiseFlatHazardRate,
                recoveryRate, discountCurve));

        double calculatedNpv = cds.NPV();
        double calculatedFairRate = cds.fairSpread();

        double npv = -1.364048777;        // Bloomberg: 98.15598868 - 100.00
        double fairRate = 0.0248429452;   // Bloomberg: 0.0258378

        double tolerance = 1e-9;

        if (Math.abs(npv - calculatedNpv) > tolerance)
            boostErrors.add("Failed to reproduce the npv for the given "
                    + "credit-default swap\n"
                    + "    computed NPV:  " + calculatedNpv + "\n"
                    + "    Given NPV:     " + npv);

        if (Math.abs(fairRate - calculatedFairRate) > tolerance)
            boostErrors.add("Failed to reproduce the fair rate for the given "
                    + "credit-default swap\n"
                    + "    computed fair rate:  " + calculatedFairRate + "\n"
                    + "    Given fair rate:     " + fairRate);

        checkBoostErrors();
    }

    @Test
    void testFairSpread() {
        message("Testing fair-spread calculation for credit-default swaps...");

        // Initialize curves
        Calendar calendar = new Target();
        Date today = calendar.adjust(Date.todaysDate());
        setEvaluationDate(today);

        Handle<Quote> hazardRate = new Handle<>(new SimpleQuote(0.01234), true);
        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        probabilityCurve.linkTo(
                new FlatHazardRate(0, calendar, hazardRate, new Actual360()), true);

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(
                new FlatForward(today, 0.06, new Actual360()), true);

        // Build the schedule
        Date issueDate = calendar.advance(today, -1, TimeUnit.YEARS);
        Date maturity = calendar.advance(issueDate, 10, TimeUnit.YEARS);
        BusinessDayConvention convention = BusinessDayConvention.FOLLOWING;

        Schedule schedule =
                new MakeSchedule().from(issueDate)
                        .to(maturity)
                        .withFrequency(Frequency.QUARTERLY)
                        .withCalendar(calendar)
                        .withTerminationDateConvention(convention)
                        .withRule(DateGenerationRule.TWENTIETH_IMM)
                        .toSchedule();

        // Build the CDS
        double fixedRate = 0.001;
        DayCounter dayCount = new Actual360();
        double notional = 10000.0;
        double recoveryRate = 0.4;

        MidPointCdsEngine engine = new MidPointCdsEngine(probabilityCurve,
                recoveryRate, discountCurve);

        CreditDefaultSwap cds = new CreditDefaultSwap(Protection.Side.Seller,
                notional, fixedRate, schedule, convention, dayCount, true, true);
        cds.setPricingEngine(engine);

        double fairRate = cds.fairSpread();

        CreditDefaultSwap fairCds = new CreditDefaultSwap(Protection.Side.Seller,
                notional, fairRate, schedule, convention, dayCount, true, true);
        fairCds.setPricingEngine(engine);

        double fairNPV = fairCds.NPV();
        double tolerance = 1e-9;

        if (Math.abs(fairNPV) > tolerance)
            boostErrors.add("Failed to reproduce null NPV with calculated "
                    + "fair spread\n"
                    + "    calculated spread: " + fairRate + "\n"
                    + "    calculated NPV:    " + fairNPV);

        checkBoostErrors();
    }

    @Test
    void testFairUpfront() {
        message("Testing fair-upfront calculation for credit-default swaps...");

        // Initialize curves
        Calendar calendar = new Target();
        Date today = calendar.adjust(Date.todaysDate());
        setEvaluationDate(today);

        Handle<Quote> hazardRate = new Handle<>(new SimpleQuote(0.01234), true);
        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        probabilityCurve.linkTo(
                new FlatHazardRate(0, calendar, hazardRate, new Actual360()), true);

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(
                new FlatForward(today, 0.06, new Actual360()), true);

        // Build the schedule
        Date issueDate = today;
        Date maturity = calendar.advance(issueDate, 10, TimeUnit.YEARS);
        BusinessDayConvention convention = BusinessDayConvention.FOLLOWING;

        Schedule schedule =
                new MakeSchedule().from(issueDate)
                        .to(maturity)
                        .withFrequency(Frequency.QUARTERLY)
                        .withCalendar(calendar)
                        .withTerminationDateConvention(convention)
                        .withRule(DateGenerationRule.TWENTIETH_IMM)
                        .toSchedule();

        // Build the CDS
        double fixedRate = 0.05;
        double upfront = 0.001;
        DayCounter dayCount = new Actual360();
        double notional = 10000.0;
        double recoveryRate = 0.4;

        MidPointCdsEngine engine = new MidPointCdsEngine(probabilityCurve,
                recoveryRate, discountCurve, true);

        CreditDefaultSwap cds = new CreditDefaultSwap(Protection.Side.Seller,
                notional, upfront, fixedRate, schedule, convention, dayCount,
                true, true);
        cds.setPricingEngine(engine);

        double fairUpfront = cds.fairUpfront();

        CreditDefaultSwap fairCds = new CreditDefaultSwap(Protection.Side.Seller,
                notional, fairUpfront, fixedRate, schedule, convention, dayCount,
                true, true);
        fairCds.setPricingEngine(engine);

        double fairNPV = fairCds.NPV();
        double tolerance = 1e-9;

        if (Math.abs(fairNPV) > tolerance)
            boostErrors.add("Failed to reproduce null NPV with calculated "
                    + "fair upfront\n"
                    + "    calculated upfront: " + fairUpfront + "\n"
                    + "    calculated NPV:     " + fairNPV);

        // same with null upfront to begin with
        upfront = 0.0;
        CreditDefaultSwap cds2 = new CreditDefaultSwap(Protection.Side.Seller,
                notional, upfront, fixedRate, schedule, convention, dayCount,
                true, true);
        cds2.setPricingEngine(engine);

        fairUpfront = cds2.fairUpfront();

        CreditDefaultSwap fairCds2 = new CreditDefaultSwap(Protection.Side.Seller,
                notional, fairUpfront, fixedRate, schedule, convention, dayCount,
                true, true);
        fairCds2.setPricingEngine(engine);

        fairNPV = fairCds2.NPV();

        if (Math.abs(fairNPV) > tolerance)
            boostErrors.add("Failed to reproduce null NPV with calculated "
                    + "fair upfront\n"
                    + "    calculated upfront: " + fairUpfront + "\n"
                    + "    calculated NPV:     " + fairNPV);

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Batch 2
    // ------------------------------------------------------------------

    @Test
    void testImpliedHazardRate() {
        message("Testing implied hazard-rate for credit-default swaps...");

        // Initialize curves
        Calendar calendar = new Target();
        Date today = calendar.adjust(Date.todaysDate());
        setEvaluationDate(today);

        double h1 = 0.30, h2 = 0.40;
        DayCounter dayCounter = new Actual365Fixed();

        List<Date> dates = Arrays.asList(
                today,
                today.add(new Period(5, TimeUnit.YEARS)),
                today.add(new Period(10, TimeUnit.YEARS)));
        List<Double> hazardRates = Arrays.asList(h1, h1, h2);

        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        probabilityCurve.linkTo(new InterpolatedHazardRateCurve(dates,
                hazardRates, dayCounter), true);

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new FlatForward(today, 0.03, new Actual360()), true);

        Frequency frequency = Frequency.SEMIANNUAL;
        BusinessDayConvention convention = BusinessDayConvention.MODIFIED_FOLLOWING;

        Date issueDate = calendar.advance(today, -6, TimeUnit.MONTHS);
        double fixedRate = 0.0120;
        DayCounter cdsDayCount = new Actual360();
        double notional = 10000.0;
        double recoveryRate = 0.4;

        double latestRate = Double.NaN;
        for (int n = 6; n <= 10; ++n) {
            Date maturity = calendar.advance(issueDate, n, TimeUnit.YEARS);
            Schedule schedule = new Schedule(issueDate, maturity,
                    new Period(frequency), calendar, convention, convention,
                    DateGenerationRule.FORWARD, false, new Date(), new Date());

            CreditDefaultSwap cds = new CreditDefaultSwap(Protection.Side.Seller,
                    notional, fixedRate, schedule, convention, cdsDayCount,
                    true, true);
            cds.setPricingEngine(new MidPointCdsEngine(probabilityCurve,
                    recoveryRate, discountCurve));

            double NPV = cds.NPV();
            double flatRate = cds.impliedHazardRate(NPV, discountCurve,
                    dayCounter, recoveryRate);

            if (flatRate < h1 || flatRate > h2)
                boostErrors.add("implied hazard rate outside expected range\n"
                        + "    maturity: " + n + " years\n"
                        + "    expected minimum: " + h1 + "\n"
                        + "    expected maximum: " + h2 + "\n"
                        + "    implied rate:     " + flatRate);

            if (n > 6 && flatRate < latestRate)
                boostErrors.add("implied hazard rate decreasing with swap maturity\n"
                        + "    maturity: " + n + " years\n"
                        + "    previous rate: " + latestRate + "\n"
                        + "    implied rate:  " + flatRate);

            latestRate = flatRate;

            RelinkableHandle<DefaultProbabilityTermStructure> probability =
                    new RelinkableHandle<>();
            probability.linkTo(new FlatHazardRate(
                    today,
                    new Handle<Quote>(new SimpleQuote(flatRate), true),
                    dayCounter), true);

            CreditDefaultSwap cds2 = new CreditDefaultSwap(Protection.Side.Seller,
                    notional, fixedRate, schedule, convention, cdsDayCount,
                    true, true);
            cds2.setPricingEngine(new MidPointCdsEngine(probability,
                    recoveryRate, discountCurve));

            double NPV2 = cds2.NPV();
            double tolerance = 1.0;
            if (Math.abs(NPV - NPV2) > tolerance)
                boostErrors.add("failed to reproduce NPV with implied rate\n"
                        + "    expected:   " + NPV + "\n"
                        + "    calculated: " + NPV2);
        }

        checkBoostErrors();
    }

    @Test
    void testIsdaEngine() {
        message("Testing ISDA engine calculations for credit-default swaps...");

        boolean usingAtParCoupons = IborCoupon.Settings.instance()
                .usingAtParCoupons();

        Date tradeDate = new Date(21, Month.MAY, 2009);
        setEvaluationDate(tradeDate);

        // build an ISDA compliant yield curve
        // data comes from Markit published rates
        List<RateHelper> isdaRateHelpers = new ArrayList<>();
        int[] depTenors = {1, 2, 3, 6, 9, 12};
        double[] depQuotes = {0.003081,
                0.005525,
                0.007163,
                0.012413,
                0.014,
                0.015488};

        for (int i = 0; i < depTenors.length; i++) {
            isdaRateHelpers.add(new DepositRateHelper(
                    depQuotes[i], new Period(depTenors[i], TimeUnit.MONTHS), 2,
                    new WeekendsOnly(), BusinessDayConvention.MODIFIED_FOLLOWING,
                    false, new Actual360()));
        }
        int[] swapTenors = {2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 25, 30};
        double[] swapQuotes = {0.011907,
                0.01699,
                0.021198,
                0.02444,
                0.026937,
                0.028967,
                0.030504,
                0.031719,
                0.03279,
                0.034535,
                0.036217,
                0.036981,
                0.037246,
                0.037605};

        IborIndex isdaIbor = new IborIndex(
                "IsdaIbor", new Period(3, TimeUnit.MONTHS), 2, Currencies.usd(),
                new WeekendsOnly(), BusinessDayConvention.MODIFIED_FOLLOWING,
                false, new Actual360());
        for (int i = 0; i < swapTenors.length; i++) {
            isdaRateHelpers.add(new SwapRateHelper(
                    swapQuotes[i], new Period(swapTenors[i], TimeUnit.YEARS),
                    new WeekendsOnly(), Frequency.SEMIANNUAL,
                    BusinessDayConvention.MODIFIED_FOLLOWING,
                    new Thirty360(Thirty360.Convention.BondBasis), isdaIbor));
        }

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new PiecewiseYieldCurve(
                0, new WeekendsOnly(), isdaRateHelpers, new Actual365Fixed()), true);

        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        List<Date> termDates = Arrays.asList(
                new Date(20, Month.JUNE, 2010),
                new Date(20, Month.JUNE, 2011),
                new Date(20, Month.JUNE, 2012),
                new Date(20, Month.JUNE, 2016),
                new Date(20, Month.JUNE, 2019));
        double[] spreads = {0.001, 0.1};
        double[] recoveries = {0.2, 0.4};

        double[] markitValues = {
                -97798.29358, // 0.001
                -97776.11889, // 0.001
                914971.5977,  // 0.1
                894985.6298,  // 0.1
                -186921.3594, // 0.001
                -186839.8148, // 0.001
                1646623.672,  // 0.1
                1579803.626,  // 0.1
                -274298.9203,
                -274122.4725,
                2279730.93,
                2147972.527,
                -592420.2297,
                -591571.2294,
                3993550.206,
                3545843.418,
                -797501.1422,
                -795915.9787,
                4702034.688,
                4042340.999};

        /* When using indexes coupons, the risk-free curve is a bit off.
           We might skip the tests altogether and rely on running them
           with indexed coupons disabled, but leaving them can be useful
           anyway. */
        double tolerance = usingAtParCoupons ? 1.0e-6 : 1.0e-3;

        int l = 0;

        for (Date termDate : termDates) {
            for (double spread : spreads) {
                for (double recovery : recoveries) {

                    CreditDefaultSwap quotedTrade =
                            new MakeCreditDefaultSwap(termDate, spread)
                                    .withNominal(10000000.0).makeCds();

                    double h = quotedTrade.impliedHazardRate(0.0, discountCurve,
                            new Actual365Fixed(), recovery, 1e-10,
                            CreditDefaultSwap.PricingModel.ISDA);

                    probabilityCurve.linkTo(
                            new FlatHazardRate(0, new WeekendsOnly(), h,
                                    new Actual365Fixed()), true);

                    IsdaCdsEngine engine = new IsdaCdsEngine(probabilityCurve,
                            recovery, discountCurve, null,
                            IsdaCdsEngine.NumericalFix.Taylor,
                            IsdaCdsEngine.AccrualBias.HalfDayBias,
                            IsdaCdsEngine.ForwardsInCouponPeriod.Piecewise);

                    CreditDefaultSwap conventionalTrade =
                            new MakeCreditDefaultSwap(termDate, 0.01)
                                    .withNominal(10000000.0)
                                    .withPricingEngine(engine).makeCds();

                    checkClose(conventionalTrade.notional()
                                    * conventionalTrade.fairUpfront(),
                            markitValues[l], tolerance,
                            "ISDA fair upfront (term " + termDate + ", spread "
                                    + spread + ", recovery " + recovery + ")");

                    // Now testing that with the calculated fair-upfront, both
                    // Buyer and Seller sides price close to zero
                    CreditDefaultSwap conventionalTradeBuy =
                            new MakeCreditDefaultSwap(termDate, 0.01)
                                    .withNominal(10000000.0)
                                    .withUpfrontRate(conventionalTrade.fairUpfront())
                                    .withSide(Protection.Side.Buyer)
                                    .withPricingEngine(engine).makeCds();

                    checkSmall(conventionalTradeBuy.NPV(), tolerance,
                            "ISDA buyer NPV at fair upfront (term " + termDate
                                    + ", spread " + spread + ", recovery "
                                    + recovery + ")");

                    CreditDefaultSwap conventionalTradeSell =
                            new MakeCreditDefaultSwap(termDate, 0.01)
                                    .withNominal(10000000.0)
                                    .withUpfrontRate(conventionalTrade.fairUpfront())
                                    .withSide(Protection.Side.Seller)
                                    .withPricingEngine(engine).makeCds();

                    checkSmall(conventionalTradeSell.NPV(), tolerance,
                            "ISDA seller NPV at fair upfront (term " + termDate
                                    + ", spread " + spread + ", recovery "
                                    + recovery + ")");

                    l++;
                }
            }
        }

        checkBoostErrors();
    }

    @Test
    void testAccrualRebateAmounts() {
        message("Testing accrual rebate amounts on credit default swaps...");

        // The accrual values are taken from various test results on the ISDA
        // CDS model website https://www.cdsmodel.com/cdsmodel/documentation.html.

        // Inputs
        double notional = 10000000;
        double spread = 0.0100;
        Date maturity = new Date(20, Month.JUNE, 2014);

        List<Date> dates = Arrays.asList(
                new Date(18, Month.MARCH, 2009),
                new Date(19, Month.MARCH, 2009),
                new Date(20, Month.MARCH, 2009),
                new Date(23, Month.MARCH, 2009),
                new Date(19, Month.JUNE, 2009),
                new Date(20, Month.JUNE, 2009),
                new Date(21, Month.JUNE, 2009),
                new Date(22, Month.JUNE, 2009),
                new Date(18, Month.JUNE, 2014),
                new Date(19, Month.JUNE, 2014));
        double[] expected = {
                24166.67,
                0.00,
                277.78,
                1111.11,
                25555.56,
                25833.33,
                0.00,
                277.78,
                25277.78,
                25555.56};

        for (int i = 0; i < dates.size(); ++i) {
            setEvaluationDate(dates.get(i));
            CreditDefaultSwap cds = new MakeCreditDefaultSwap(maturity, spread)
                    .withNominal(notional).makeCds();
            checkSmall(expected[i] - cds.accrualRebate().amount(), 0.01,
                    "accrual rebate on " + dates.get(i));
        }

        checkBoostErrors();
    }

    @Test
    void testIsdaCalculatorReconcileSingleQuote() {
        message("Testing ISDA engine calculations for a single credit-default "
                + "swap record (reconciliation)...");

        Date tradeDate = new Date(26, Month.JULY, 2021);
        setEvaluationDate(tradeDate);

        // build an ISDA compliant yield curve
        // data comes from Markit published rates
        List<RateHelper> isdaRateHelpers = new ArrayList<>();
        int[] depTenors = {1, 3, 6, 12};
        double[] depQuotes = {-0.0056, -0.005440, -0.005190, -0.004930};

        for (int i = 0; i < depTenors.length; i++) {
            isdaRateHelpers.add(new DepositRateHelper(
                    depQuotes[i], new Period(depTenors[i], TimeUnit.MONTHS), 2,
                    new WeekendsOnly(), BusinessDayConvention.MODIFIED_FOLLOWING,
                    false, new Actual360()));
        }
        int[] swapTenors = {2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 30};
        double[] swapQuotes = {-0.004820,
                -0.004420,
                -0.003990,
                -0.003520,
                -0.002970,
                -0.002370,
                -0.001760,
                -0.001140,
                -0.000540,
                0.000570,
                0.001880,
                0.002940,
                0.002820};

        IborIndex isdaIbor = new IborIndex(
                "IsdaIbor", new Period(6, TimeUnit.MONTHS), 2, Currencies.eur(),
                new WeekendsOnly(), BusinessDayConvention.MODIFIED_FOLLOWING,
                false, new Actual360());
        for (int i = 0; i < swapTenors.length; i++) {
            isdaRateHelpers.add(new SwapRateHelper(
                    swapQuotes[i], new Period(swapTenors[i], TimeUnit.YEARS),
                    new WeekendsOnly(), Frequency.ANNUAL,
                    BusinessDayConvention.MODIFIED_FOLLOWING,
                    new Thirty360(Thirty360.Convention.BondBasis), isdaIbor));
        }

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new PiecewiseYieldCurve(
                0, new WeekendsOnly(), isdaRateHelpers, new Actual365Fixed()), true);

        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        Date instrumentMaturity = new Date(20, Month.JUNE, 2026);
        double coupon = 0.01, conventionalSpread = 0.006713, recovery = 0.4;
        double nominal = 1e6, markitValue = -16070.7, expectedAccrual = 1000;
        double tolerance = 1.0e-3;

        CreditDefaultSwap quotedTrade =
                new MakeCreditDefaultSwap(instrumentMaturity, conventionalSpread)
                        .withNominal(nominal).makeCds();

        double h = quotedTrade.impliedHazardRate(0.0, discountCurve,
                new Actual365Fixed(), recovery, 1e-10,
                CreditDefaultSwap.PricingModel.ISDA);

        probabilityCurve.linkTo(
                new FlatHazardRate(0, new WeekendsOnly(), h,
                        new Actual365Fixed()), true);

        IsdaCdsEngine engine = new IsdaCdsEngine(probabilityCurve, recovery,
                discountCurve, null, IsdaCdsEngine.NumericalFix.Taylor,
                IsdaCdsEngine.AccrualBias.HalfDayBias,
                IsdaCdsEngine.ForwardsInCouponPeriod.Piecewise);

        CreditDefaultSwap conventionalTrade =
                new MakeCreditDefaultSwap(instrumentMaturity, coupon)
                        .withNominal(nominal)
                        .withPricingEngine(engine).makeCds();

        double npv = conventionalTrade.NPV();
        double calculatedUpfront = conventionalTrade.notional()
                * conventionalTrade.fairUpfront();
        // to take into account the discount to cash settlement
        double df = calculatedUpfront / npv;
        double derivedAccrual =
                df * (npv -
                        conventionalTrade.defaultLegNPV() -
                        conventionalTrade.couponLegNPV());

        double calculatedAccrual = conventionalTrade.accrualRebate().amount();

        Date settlementDate = conventionalTrade.accrualRebate().date();

        checkClose(npv, markitValue, tolerance, "ISDA reconciliation NPV");
        checkClose(calculatedUpfront, df * markitValue, tolerance,
                "ISDA reconciliation upfront");
        checkClose(derivedAccrual, expectedAccrual, tolerance,
                "ISDA reconciliation derived accrual");
        checkClose(calculatedAccrual, expectedAccrual, tolerance,
                "ISDA reconciliation calculated accrual");
        checkDate(new WeekendsOnly().advance(tradeDate, 3, TimeUnit.DAYS),
                settlementDate, "ISDA reconciliation settlement date");

        checkBoostErrors();
    }

    @Test
    void testIsdaCalculatorReconcileSingleWithIssueDateInThePast() {
        message("Testing ISDA engine calculations for a single credit-default "
                + "swap with issue date in the past...");

        Date valueDate = new Date(26, Month.JULY, 2021);
        setEvaluationDate(valueDate);

        // this is not an IMM date but the settlement date is in the past so the
        // accrual rebate should not be part of the NPV
        Date tradeDate = new Date(20, Month.JULY, 2019);

        // build an ISDA compliant yield curve
        // data comes from Markit published rates
        List<RateHelper> isdaRateHelpers = new ArrayList<>();
        int[] depTenors = {1, 3, 6, 12};
        double[] depQuotes = {-0.0056, -0.005440, -0.005190, -0.004930};

        for (int i = 0; i < depTenors.length; i++) {
            isdaRateHelpers.add(new DepositRateHelper(
                    depQuotes[i], new Period(depTenors[i], TimeUnit.MONTHS), 2,
                    new WeekendsOnly(), BusinessDayConvention.MODIFIED_FOLLOWING,
                    false, new Actual360()));
        }
        int[] swapTenors = {2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 30};
        double[] swapQuotes = {-0.004820,
                -0.004420,
                -0.003990,
                -0.003520,
                -0.002970,
                -0.002370,
                -0.001760,
                -0.001140,
                -0.000540,
                0.000570,
                0.001880,
                0.002940,
                0.002820};

        IborIndex isdaIbor = new IborIndex(
                "IsdaIbor", new Period(6, TimeUnit.MONTHS), 2, Currencies.eur(),
                new WeekendsOnly(), BusinessDayConvention.MODIFIED_FOLLOWING,
                false, new Actual360());
        for (int i = 0; i < swapTenors.length; i++) {
            isdaRateHelpers.add(new SwapRateHelper(
                    swapQuotes[i], new Period(swapTenors[i], TimeUnit.YEARS),
                    new WeekendsOnly(), Frequency.ANNUAL,
                    BusinessDayConvention.MODIFIED_FOLLOWING,
                    new Thirty360(Thirty360.Convention.BondBasis), isdaIbor));
        }

        RelinkableHandle<YieldTermStructure> discountCurve =
                new RelinkableHandle<>();
        discountCurve.linkTo(new PiecewiseYieldCurve(
                0, new WeekendsOnly(), isdaRateHelpers, new Actual365Fixed()), true);

        RelinkableHandle<DefaultProbabilityTermStructure> probabilityCurve =
                new RelinkableHandle<>();
        Date instrumentMaturity = new Date(20, Month.JUNE, 2026);
        double coupon = 0.01, conventionalSpread = 0.006713, recovery = 0.4;

        // because there is no accrual involved, the markit value is decreased
        // as compared to the previous test (old_markit_value - old_accrual,
        // i.e. -16070.7 - 1000)
        double nominal = 1e6, markitValue = -17070.77, expectedAccrual = 0;
        double tolerance = 1.0e-3;

        CreditDefaultSwap quotedTrade =
                new MakeCreditDefaultSwap(instrumentMaturity, conventionalSpread)
                        .withNominal(nominal).makeCds();

        double h = quotedTrade.impliedHazardRate(0.0, discountCurve,
                new Actual365Fixed(), recovery, 1e-10,
                CreditDefaultSwap.PricingModel.ISDA);

        probabilityCurve.linkTo(
                new FlatHazardRate(0, new WeekendsOnly(), h,
                        new Actual365Fixed()), true);

        IsdaCdsEngine engine = new IsdaCdsEngine(probabilityCurve, recovery,
                discountCurve, null, IsdaCdsEngine.NumericalFix.Taylor,
                IsdaCdsEngine.AccrualBias.HalfDayBias,
                IsdaCdsEngine.ForwardsInCouponPeriod.Piecewise);

        CreditDefaultSwap conventionalTrade =
                new MakeCreditDefaultSwap(instrumentMaturity, coupon)
                        .withNominal(nominal)
                        .withPricingEngine(engine)
                        .withTradeDate(tradeDate).makeCds();

        double npv = conventionalTrade.NPV();
        double calculatedAccrual = npv -
                conventionalTrade.defaultLegNPV() -
                conventionalTrade.couponLegNPV();

        checkClose(npv, markitValue, tolerance, "ISDA NPV with past trade date");
        checkClose(calculatedAccrual, expectedAccrual, tolerance,
                "ISDA accrual with past trade date");

        checkBoostErrors();
    }

    @Test
    void testDefaultConventions() {
        message("Testing default conventions for CDS factory class...");

        Date today = new Date(6, Month.MARCH, 2026); // a Friday

        setEvaluationDate(today);

        CreditDefaultSwap cds =
                new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                        .makeCds();

        checkEqual(0.01, cds.runningSpread(), "running spread"); // not actually a default

        checkEqual(1.0, cds.notional(), "default notional");
        checkEqual(true, cds.upfront().isPresent(), "upfront present");
        checkEqual(0.0, cds.upfront().get(), "default upfront");

        checkDate(today, cds.tradeDate(), "default trade date");
        checkEqual(3, cds.cashSettlementDays(), "default cash settlement days");
        checkDate(today.add(5), cds.upfrontPayment().date(),
                "default upfront payment date"); // 3 cash settlement days plus the weekend
        checkDate(today, cds.protectionStartDate(), "default protection start");
        checkDate(CreditDefaultSwap.cdsMaturity(today,
                        new Period(5, TimeUnit.YEARS), DateGenerationRule.CDS),
                cds.protectionEndDate(), "default protection end");

        checkEqual(21, cds.coupons().size(), "default coupon count"); // 5Y quarterly, modulo CDS conventions

        checkEqual(true, cds.settlesAccrual(), "default settles accrual");
        checkEqual(true, cds.paysAtDefaultTime(), "default pays at default time");
        checkEqual(true, cds.rebatesAccrual(), "default rebates accrual");

        FixedRateCoupon first = (FixedRateCoupon) cds.coupons().get(0);
        FixedRateCoupon last = (FixedRateCoupon)
                cds.coupons().get(cds.coupons().size() - 1);

        checkEqual("Actual/360", first.dayCounter().name(),
                "default first coupon day counter");
        checkEqual("Actual/360 (inc)", last.dayCounter().name(),
                "default last coupon day counter");

        Date termDate = CreditDefaultSwap.cdsMaturity(today,
                new Period(3, TimeUnit.YEARS), DateGenerationRule.CDS2015);
        cds = new MakeCreditDefaultSwap(termDate, 0.01).makeCds();
        checkDate(termDate, cds.protectionEndDate(), "term date protection end");

        termDate = CreditDefaultSwap.cdsMaturity(today.substract(4),
                new Period(10, TimeUnit.YEARS), DateGenerationRule.CDS2015);
        Schedule schedule = new Schedule(today.substract(4), termDate,
                new Period(3, TimeUnit.MONTHS), new WeekendsOnly(),
                BusinessDayConvention.FOLLOWING, BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.CDS2015, false, new Date(), new Date());
        cds = new MakeCreditDefaultSwap(schedule, 0.01).makeCds();
        checkDate(schedule.front(), cds.protectionStartDate(),
                "schedule protection start");
        checkDate(schedule.back(), cds.protectionEndDate(),
                "schedule protection end");

        // override the defaults

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withNominal(10000.0)
                .withUpfrontRate(0.02)
                .makeCds();

        checkEqual(10000.0, cds.notional(), "overridden notional");
        first = (FixedRateCoupon) cds.coupons().get(0);
        checkEqual(10000.0, first.nominal(), "overridden coupon notional");

        checkEqual(true, cds.upfront().isPresent(), "overridden upfront present");
        checkEqual(0.02, cds.upfront().get(), "overridden upfront");
        checkEqual(200.0, cds.upfrontPayment().amount(),
                "overridden upfront payment amount");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withCashSettlementDays(2)
                .makeCds();
        checkEqual(2, cds.cashSettlementDays(),
                "overridden cash settlement days");
        checkDate(today.add(4), cds.upfrontPayment().date(),
                "overridden cash settlement date");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withCashSettlementDays(2)
                .withUpfrontDate(today.add(7))
                .makeCds();
        checkEqual(2, cds.cashSettlementDays(),
                "explicit upfront date settlement days");
        checkDate(today.add(7), cds.upfrontPayment().date(),
                "explicit upfront date");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withProtectionStart(today.add(2))
                .makeCds();
        checkDate(today.add(2), cds.protectionStartDate(),
                "overridden protection start");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withCouponTenor(new Period(6, TimeUnit.MONTHS))
                .makeCds();
        checkEqual(11, cds.coupons().size(),
                "semiannual coupon count"); // 5Y semiannually, modulo CDS conventions

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withTradeDate(today.add(3))
                .makeCds();

        checkDate(today.add(3), cds.tradeDate(), "overridden trade date");
        checkEqual(3, cds.cashSettlementDays(), "trade date settlement days");
        checkDate(today.add(6), cds.upfrontPayment().date(),
                "trade date upfront payment");
        checkDate(today.add(3), cds.protectionStartDate(),
                "trade date protection start");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .settleAccrual(false)
                .makeCds();
        checkEqual(false, cds.settlesAccrual(), "settleAccrual(false)");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .payAtDefaultTime(false)
                .makeCds();
        checkEqual(false, cds.paysAtDefaultTime(), "payAtDefaultTime(false)");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .rebateAccrual(false)
                .makeCds();
        checkEqual(false, cds.rebatesAccrual(), "rebateAccrual(false)");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withDayCounter(new Actual365Fixed())
                .makeCds();

        first = (FixedRateCoupon) cds.coupons().get(0);
        last = (FixedRateCoupon) cds.coupons().get(cds.coupons().size() - 1);

        checkEqual("Actual/365 (Fixed)", first.dayCounter().name(),
                "overridden coupon day counter");
        checkEqual("Actual/360 (inc)", last.dayCounter().name(),
                "default last period day counter");

        cds = new MakeCreditDefaultSwap(new Period(5, TimeUnit.YEARS), 0.01)
                .withLastPeriodDayCounter(new Actual365Fixed())
                .makeCds();

        first = (FixedRateCoupon) cds.coupons().get(0);
        last = (FixedRateCoupon) cds.coupons().get(cds.coupons().size() - 1);

        checkEqual("Actual/360", first.dayCounter().name(),
                "default first period day counter");
        checkEqual("Actual/365 (Fixed)", last.dayCounter().name(),
                "overridden last period day counter");

        checkBoostErrors();
    }
}
