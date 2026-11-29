package instruments;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.Dividend;
import jquant.cashflows.FixedDividend;
import jquant.cashflows.SimpleCashFlow;
import jquant.instruments.Callability;
import jquant.instruments.ConvertibleBond;
import jquant.instruments.ConvertibleFixedCouponBond;
import jquant.instruments.ConvertibleFloatingRateBond;
import jquant.instruments.ConvertibleZeroCouponBond;
import jquant.instruments.FixedRateBond;
import jquant.instruments.FloatingRateBond;
import jquant.instruments.ZeroCouponBond;
import jquant.indexes.Euribor1Y;
import jquant.indexes.IndexManager;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.pricingengines.bond.BinomialConvertibleEngine;
import jquant.pricingengines.bond.DiscretizedConvertible;
import jquant.processes.BlackScholesMertonProcess;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.equityfx.BlackVolTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.ForwardSpreadedTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.termstructures.volatility.equityfx.BlackConstantVol;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/convertiblebonds.cpp} tests
 * (suite {@code ConvertibleBondTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; the messages are accumulated and the test fails at the end. Official
 * {@code BOOST_TEST_MESSAGE} is printed.
 */
public class ConvertibleBondTest {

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

    private static void setEvaluationDate(Date d) {
        Settings.instance.evaluationDate().equal(d);
    }

    /** Official {@code struct CommonVars} from convertiblebonds.cpp. */
    private static class CommonVars {
        // global data
        Date today, issueDate, maturityDate;
        Calendar calendar;
        DayCounter dayCounter;
        Frequency frequency;
        int settlementDays, fixingDays;

        RelinkableHandle<Quote> underlying = new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> dividendYield = new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> riskFreeRate = new RelinkableHandle<>();
        RelinkableHandle<BlackVolTermStructure> volatility = new RelinkableHandle<>();
        BlackScholesMertonProcess process;

        RelinkableHandle<Quote> creditSpread = new RelinkableHandle<>();

        List<Callability> no_callability = new ArrayList<>();

        double faceAmount, redemption, conversionRatio;

        // setup
        CommonVars() {
            calendar = new Target();

            today = Settings.instance.evaluationDate().Date();

            dayCounter = new Actual360();
            frequency = Frequency.ANNUAL;
            settlementDays = 3;

            fixingDays = 2;
            issueDate = calendar.advance(today, fixingDays, TimeUnit.DAYS);
            maturityDate = calendar.advance(issueDate, 10, TimeUnit.YEARS);
            // reset to avoid inconsistencies as the schedule is backwards
            issueDate = calendar.advance(maturityDate, -10, TimeUnit.YEARS);
            fixingDays = calendar.businessDaysBetween(today, issueDate);

            underlying.linkTo(new SimpleQuote(50.0), true);
            dividendYield.linkTo(
                    new FlatForward(today, 0.02, dayCounter), true);
            riskFreeRate.linkTo(
                    new FlatForward(today, 0.05, dayCounter), true);
            volatility.linkTo(
                    new BlackConstantVol(today, new NullCalendar(), 0.15, dayCounter), true);

            process = new BlackScholesMertonProcess(underlying, dividendYield,
                    riskFreeRate, volatility);

            creditSpread.linkTo(new SimpleQuote(0.005), true);

            // it fails with 1000000
            // faceAmount = 1000000.0;
            faceAmount = 100.0;
            redemption = 100.0;
            conversionRatio = redemption / underlying.getValue().value();
        }
    }

    // ------------------------------------------------------------------
    // Batch 1
    // ------------------------------------------------------------------

    @Test
    void testBond() {

        /* when deeply out-of-the-money, the value of the convertible bond
           should equal that of the underlying plain-vanilla bond. */

        message("Testing out-of-the-money convertible bonds against vanilla bonds...");

        CommonVars vars = new CommonVars();

        vars.conversionRatio = 1.0e-16;

        jquant.Exercise euExercise =
                new jquant.EuropeanExercise(vars.maturityDate);
        jquant.Exercise amExercise =
                new jquant.AmericanExercise(vars.issueDate, vars.maturityDate);

        int timeSteps = 1001;
        BinomialConvertibleEngine engine = new BinomialConvertibleEngine(
                vars.process, timeSteps, vars.creditSpread,
                BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN);

        Handle<YieldTermStructure> discountCurve = new Handle<>(
                new ForwardSpreadedTermStructure(vars.riskFreeRate,
                        vars.creditSpread), true);

        // zero-coupon

        Schedule schedule = new MakeSchedule()
                .from(vars.issueDate)
                .to(vars.maturityDate)
                .withFrequency(Frequency.ONCE)
                .withCalendar(vars.calendar)
                .backwards()
                .toSchedule();

        ConvertibleZeroCouponBond euZero = new ConvertibleZeroCouponBond(
                euExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, vars.dayCounter,
                schedule, vars.redemption);
        euZero.setPricingEngine(engine);

        ConvertibleZeroCouponBond amZero = new ConvertibleZeroCouponBond(
                amExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, vars.dayCounter,
                schedule, vars.redemption);
        amZero.setPricingEngine(engine);

        ZeroCouponBond zero = new ZeroCouponBond(vars.settlementDays,
                vars.calendar, 100.0, vars.maturityDate,
                BusinessDayConvention.FOLLOWING, vars.redemption,
                vars.issueDate);

        DiscountingBondEngine bondEngine = new DiscountingBondEngine(discountCurve);
        zero.setPricingEngine(bondEngine);

        double tolerance = 1.0e-2 * (vars.faceAmount / 100.0);

        double error = Math.abs(euZero.NPV() - zero.settlementValue());
        if (error > tolerance) {
            boostErrors.add("failed to reproduce zero-coupon bond price:"
                    + "\n    calculated: " + euZero.NPV()
                    + "\n    expected:   " + zero.settlementValue()
                    + "\n    error:      " + error);
        }

        error = Math.abs(amZero.NPV() - zero.settlementValue());
        if (error > tolerance) {
            boostErrors.add("failed to reproduce zero-coupon bond price:"
                    + "\n    calculated: " + amZero.NPV()
                    + "\n    expected:   " + zero.settlementValue()
                    + "\n    error:      " + error);
        }

        // coupon

        double[] coupons = new double[]{0.05};

        schedule = new MakeSchedule()
                .from(vars.issueDate)
                .to(vars.maturityDate)
                .withFrequency(vars.frequency)
                .withCalendar(vars.calendar)
                .backwards()
                .toSchedule();

        ConvertibleFixedCouponBond euFixed = new ConvertibleFixedCouponBond(
                euExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, coupons, vars.dayCounter,
                schedule, vars.redemption);
        euFixed.setPricingEngine(engine);

        ConvertibleFixedCouponBond amFixed = new ConvertibleFixedCouponBond(
                amExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, coupons, vars.dayCounter,
                schedule, vars.redemption);
        amFixed.setPricingEngine(engine);

        FixedRateBond fixed = new FixedRateBond(vars.settlementDays,
                vars.faceAmount, schedule, coupons, vars.dayCounter,
                BusinessDayConvention.FOLLOWING, vars.redemption,
                vars.issueDate);

        fixed.setPricingEngine(bondEngine);

        tolerance = 2.0e-2 * (vars.faceAmount / 100.0);

        error = Math.abs(euFixed.NPV() - fixed.settlementValue());
        if (error > tolerance) {
            boostErrors.add("failed to reproduce fixed-coupon bond price:"
                    + "\n    calculated: " + euFixed.NPV()
                    + "\n    expected:   " + fixed.settlementValue()
                    + "\n    error:      " + error);
        }

        error = Math.abs(amFixed.NPV() - fixed.settlementValue());
        if (error > tolerance) {
            boostErrors.add("failed to reproduce fixed-coupon bond price:"
                    + "\n    calculated: " + amFixed.NPV()
                    + "\n    expected:   " + fixed.settlementValue()
                    + "\n    error:      " + error);
        }

        // floating-rate

        jquant.indexes.IborIndex index = new Euribor1Y(discountCurve);
        List<Double> gearings = new ArrayList<>(List.of(1.0));
        List<Double> spreads = new ArrayList<>();

        ConvertibleFloatingRateBond euFloating = new ConvertibleFloatingRateBond(
                euExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, index, vars.fixingDays,
                spreads, vars.dayCounter, schedule, vars.redemption);
        euFloating.setPricingEngine(engine);

        ConvertibleFloatingRateBond amFloating = new ConvertibleFloatingRateBond(
                amExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, index, vars.fixingDays,
                spreads, vars.dayCounter, schedule, vars.redemption);
        amFloating.setPricingEngine(engine);

        jquant.cashflows.FloatingRateCouponPricer pricer =
                new jquant.cashflows.BlackIborCouponPricer(
                        new Handle<>(null, false));

        Schedule floatSchedule = new Schedule(vars.issueDate, vars.maturityDate,
                new Period(vars.frequency),
                vars.calendar, BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING,
                jquant.time.DateGenerationRule.BACKWARD, false,
                new Date(), new Date());

        FloatingRateBond floating = new FloatingRateBond(vars.settlementDays,
                vars.faceAmount, floatSchedule,
                index, vars.dayCounter, BusinessDayConvention.FOLLOWING,
                vars.fixingDays, gearings, spreads,
                new ArrayList<>(), new ArrayList<>(),
                false,
                vars.redemption, vars.issueDate);

        floating.setPricingEngine(bondEngine);
        jquant.cashflows.CashflowUtil.setCouponPricer(floating.cashflows(), pricer);

        tolerance = 2.0e-2 * (vars.faceAmount / 100.0);

        error = Math.abs(euFloating.NPV() - floating.settlementValue());
        if (error > tolerance) {
            boostErrors.add("failed to reproduce floating-rate bond price:"
                    + "\n    calculated: " + euFloating.NPV()
                    + "\n    expected:   " + floating.settlementValue()
                    + "\n    error:      " + error);
        }

        error = Math.abs(amFloating.NPV() - floating.settlementValue());
        if (error > tolerance) {
            boostErrors.add("failed to reproduce floating-rate bond price:"
                    + "\n    calculated: " + amFloating.NPV()
                    + "\n    expected:   " + floating.settlementValue()
                    + "\n    error:      " + error);
        }

        checkBoostErrors();
    }

    @Test
    void testBinomialConversionAtMaturity() {

        message("Testing binomial convertible-bond conversion at maturity...");

        Date today = new Date(21, Month.SEPTEMBER, 2026);
        setEvaluationDate(today);
        DayCounter dc = new Actual365Fixed();
        Date maturity = today.add(91);
        Handle<Quote> spot = new Handle<>(new SimpleQuote(100.0), true);
        double r = 0.05;
        double sigma = 0.15;
        BlackScholesMertonProcess process = new BlackScholesMertonProcess(
                spot,
                new Handle<>(new FlatForward(today, 0.0, dc), true),
                new Handle<>(new FlatForward(today, r, dc), true),
                new Handle<>(new BlackConstantVol(today, new NullCalendar(), sigma, dc), true));
        Handle<Quote> creditSpread = new Handle<>(new SimpleQuote(0.0), true);
        int timeSteps = 51;
        BinomialConvertibleEngine engine = new BinomialConvertibleEngine(
                process, timeSteps, creditSpread,
                BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN);
        jquant.Exercise europeanExercise =
                new jquant.EuropeanExercise(maturity);
        jquant.Exercise americanExercise =
                new jquant.AmericanExercise(maturity, maturity);
        Schedule schedule = new MakeSchedule()
                .from(today)
                .to(maturity)
                .withFrequency(Frequency.ONCE)
                .withCalendar(new NullCalendar())
                .withConvention(BusinessDayConvention.UNADJUSTED)
                .toSchedule();
        double conversionRatio = 2.0;
        double redemption = 100.0;
        List<Callability> noCallability = new ArrayList<>();
        ConvertibleZeroCouponBond european = new ConvertibleZeroCouponBond(
                europeanExercise, conversionRatio, noCallability,
                today, 0, dc, schedule, redemption);
        ConvertibleZeroCouponBond american = new ConvertibleZeroCouponBond(
                americanExercise, conversionRatio, noCallability,
                today, 0, dc, schedule, redemption);
        european.setPricingEngine(engine);
        american.setPricingEngine(engine);
        double europeanValue = european.NPV();
        double americanValue = american.NPV();

        // Even the lowest terminal CRR stock node converts for more than redemption.
        // Discounting that minimum payoff with the TF lattice's simple rate gives a lower bound.
        double dt = dc.yearFraction(today, maturity) / timeSteps;
        double minimumConversion = conversionRatio * spot.getValue().value()
                * Math.exp(-(timeSteps * sigma * Math.sqrt(dt)));
        double lowerBound = minimumConversion / Math.pow(1.0 + r * dt, timeSteps);
        assertTrue(minimumConversion > redemption);
        if (!(americanValue >= lowerBound - 1.0e-10)) {
            boostErrors.add("Terminal-only American convertible value " + americanValue
                    + " is below discounted minimum conversion value " + lowerBound);
        }
        if (!(Math.abs(americanValue - europeanValue) <= 1.0e-10)) {
            boostErrors.add("Terminal-only American convertible value " + americanValue
                    + " differs from European value " + europeanValue);
        }

        checkBoostErrors();
    }

    @Test
    void testDividendsSpanningSettlementDate() {
        message("Testing convertible bond dividend values spanning the settlement date...");

        setEvaluationDate(new Date(15, Month.JANUARY, 2024));
        CommonVars vars = new CommonVars();

        ConvertibleBond.arguments args = new ConvertibleBond.arguments();
        args.exercise = new jquant.EuropeanExercise(vars.maturityDate);
        args.conversionRatio = vars.conversionRatio;
        args.cashflows.add(
                new SimpleCashFlow(vars.redemption, vars.maturityDate));
        args.issueDate = vars.issueDate;
        args.settlementDate =
                vars.calendar.advance(vars.today, vars.settlementDays, TimeUnit.DAYS);
        args.settlementDays = vars.settlementDays;
        args.redemption = vars.redemption;

        final Date beforeSettlement =
                vars.calendar.advance(vars.today, 1, TimeUnit.DAYS);
        final Date afterSettlement =
                vars.calendar.advance(args.settlementDate, 1, TimeUnit.YEARS);
        final double futureAmount = 10.0;
        final List<Dividend> dividends = List.of(
                new FixedDividend(1.0, beforeSettlement),
                new FixedDividend(futureAmount, afterSettlement));

        DiscretizedConvertible convertible = new DiscretizedConvertible(
                args, vars.process, dividends, vars.creditSpread);

        final double expected = futureAmount
                * vars.riskFreeRate.currentLink().discount(afterSettlement);
        checkEqual(1, convertible.dividendValues().size(),
                "wrong number of dividend values");
        checkClose(convertible.dividendValues().get(0), expected, 1.0e-12,
                "wrong dividend value");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Batch 2
    // ------------------------------------------------------------------

    @Test
    void testOption() {

        /* a zero-coupon convertible bond with no credit spread is
           equivalent to a call option. */

        message("Testing zero-coupon convertible bonds against vanilla option...");

        CommonVars vars = new CommonVars();

        jquant.Exercise euExercise =
                new jquant.EuropeanExercise(vars.maturityDate);

        vars.settlementDays = 0;

        int timeSteps = 2001;
        BinomialConvertibleEngine engine = new BinomialConvertibleEngine(
                vars.process, timeSteps, vars.creditSpread,
                BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN);
        jquant.pricingengines.vanilla.BinomialVanillaEngine vanillaEngine =
                new jquant.pricingengines.vanilla.BinomialVanillaEngine(
                        vars.process, timeSteps,
                        jquant.pricingengines.vanilla.BinomialVanillaEngine.TreeType.COX_ROSS_RUBINSTEIN);

        vars.creditSpread.linkTo(new SimpleQuote(0.0), true);

        double conversionStrike = vars.redemption / vars.conversionRatio;
        jquant.Payoff payoff = new jquant.pricingengines.PlainVanillaPayoff(
                jquant.Option.Type.Call, conversionStrike);

        Schedule schedule = new MakeSchedule()
                .from(vars.issueDate)
                .to(vars.maturityDate)
                .withFrequency(Frequency.ONCE)
                .withCalendar(vars.calendar)
                .backwards()
                .toSchedule();

        ConvertibleZeroCouponBond euZero = new ConvertibleZeroCouponBond(
                euExercise, vars.conversionRatio, vars.no_callability,
                vars.issueDate, vars.settlementDays, vars.dayCounter,
                schedule, vars.redemption);
        euZero.setPricingEngine(engine);

        jquant.EuropeanOption euOption = new jquant.EuropeanOption(
                payoff, euExercise);
        euOption.setPricingEngine(vanillaEngine);

        double tolerance = 5.0e-2 * (vars.faceAmount / 100.0);

        double expected = vars.faceAmount / 100.0
                * (vars.redemption
                * vars.riskFreeRate.currentLink().discount(vars.maturityDate)
                + vars.conversionRatio * euOption.NPV());
        double error = Math.abs(euZero.NPV() - expected);
        if (error > tolerance) {
            boostErrors.add("failed to reproduce plain-option price:"
                    + "\n    calculated: " + euZero.NPV()
                    + "\n    expected:   " + expected
                    + "\n    error:      " + error
                    + "\n    tolerance:      " + tolerance);
        }

        checkBoostErrors();
    }

    @Test
    void testDividendBetweenEvaluationAndSettlement() {
        message("Testing that a dividend between evaluation and settlement date "
                + "is dropped from the convertible bond price...");

        // Evaluation date with a non-zero settlement lag so that a dividend
        // can fall strictly between the evaluation date and the settlement date.
        Date today = new Date(15, Month.JANUARY, 2024);
        setEvaluationDate(today);

        Calendar calendar = new Target();
        DayCounter dayCounter = new Actual360();
        int settlementDays = 3;
        Date settlementDate = calendar.advance(today, settlementDays, TimeUnit.DAYS);

        // A dividend strictly between the evaluation date and settlement date.
        Date exDivDate = calendar.advance(today, 1, TimeUnit.DAYS);
        jquant.math.CommonUtil.QL_REQUIRE(
                jquant.time.TimeUtils.greater(exDivDate, today)
                        && jquant.time.TimeUtils.less(exDivDate, settlementDate),
                "test setup: ex-div date must fall in the settlement lag");
        double dividendAmount = 2.0;

        // Build a simple zero-coupon convertible bond.
        Date maturityDate = calendar.advance(today, 2, TimeUnit.YEARS);
        double redemption = 100.0;
        double spot = 50.0;
        double conversionRatio = 2.0;

        Handle<Quote> underlying = new Handle<>(new SimpleQuote(spot), true);
        Handle<YieldTermStructure> dividendYield = new Handle<>(
                new FlatForward(today, 0.0, dayCounter), true);
        Handle<YieldTermStructure> riskFreeRate = new Handle<>(
                new FlatForward(today, 0.05, dayCounter), true);
        Handle<BlackVolTermStructure> volatility = new Handle<>(
                new BlackConstantVol(today, calendar, 0.20, dayCounter), true);
        BlackScholesMertonProcess process = new BlackScholesMertonProcess(
                underlying, dividendYield, riskFreeRate, volatility);

        Handle<Quote> creditSpread = new Handle<>(new SimpleQuote(0.0), true);

        Schedule schedule = new Schedule(maturityDate.substract(
                new Period(1, TimeUnit.YEARS)), maturityDate,
                new Period(Frequency.ANNUAL), calendar,
                BusinessDayConvention.UNADJUSTED, BusinessDayConvention.UNADJUSTED,
                jquant.time.DateGenerationRule.BACKWARD, false,
                new Date(), new Date());

        jquant.Exercise exercise = new jquant.EuropeanExercise(maturityDate);
        ConvertibleZeroCouponBond bond = new ConvertibleZeroCouponBond(
                exercise, conversionRatio,
                new ArrayList<>(),
                today, settlementDays,
                dayCounter, schedule,
                redemption);

        List<Dividend> dividendsWith = List.of(
                new FixedDividend(dividendAmount, exDivDate));
        List<Dividend> dividendsEmpty = new ArrayList<>();

        BinomialConvertibleEngine engineWith = new BinomialConvertibleEngine(
                process, 500, creditSpread, dividendsWith,
                BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN);
        BinomialConvertibleEngine engineWithout = new BinomialConvertibleEngine(
                process, 500, creditSpread, dividendsEmpty,
                BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN);

        bond.setPricingEngine(engineWith);
        double priceWithDividend = bond.NPV();

        bond.setPricingEngine(engineWithout);
        double priceWithoutDividend = bond.NPV();

        // The in-lag dividend must reduce the price: it is subtracted
        // from s0 but never added back inside the tree (which is
        // anchored at the settlementDate).
        if (priceWithDividend >= priceWithoutDividend) {
            boostErrors.add("in-lag dividend did not reduce the convertible bond price:"
                    + "\n    with dividend:    " + priceWithDividend
                    + "\n    without dividend: " + priceWithoutDividend
                    + "\n    expected: with < without (dividend value must not vanish)");
        }

        // The price drop should be economically meaningful: roughly the dividend
        // amount rolled forward to the settlement date (zero rates here, so
        // approximately the dividend amount itself).  We use a wide tolerance
        // because the convertible's optionality dampens the spot sensitivity.
        double expectedDrop = dividendAmount * conversionRatio;
        double actualDrop = priceWithoutDividend - priceWithDividend;
        if (actualDrop < 0.5 * expectedDrop) {
            boostErrors.add("in-lag dividend price drop is too small:"
                    + "\n    actual drop:   " + actualDrop
                    + "\n    expected (~):  " + expectedDrop);
        }

        checkBoostErrors();
    }

    @Test
    void testRegression() {

        message("Testing fixed-coupon convertible bond in known regression case...");

        Date today = new Date(23, Month.DECEMBER, 2008);
        Date tomorrow = today.add(1);

        setEvaluationDate(tomorrow);

        Handle<Quote> u = new Handle<>(new SimpleQuote(2.9084382818797443), true);

        List<Date> dates = new ArrayList<>(25);
        double[] forwards = new double[25];
        dates.add(new Date(29, Month.DECEMBER, 2008));   forwards[0] = 0.0025999342800;
        dates.add(new Date(5, Month.JANUARY, 2009));     forwards[1] = 0.0025999342800;
        dates.add(new Date(29, Month.JANUARY, 2009));    forwards[2] = 0.0053123275500;
        dates.add(new Date(27, Month.FEBRUARY, 2009));   forwards[3] = 0.0197049598721;
        dates.add(new Date(30, Month.MARCH, 2009));      forwards[4] = 0.0220524845296;
        dates.add(new Date(29, Month.JUNE, 2009));       forwards[5] = 0.0217076395643;
        dates.add(new Date(29, Month.DECEMBER, 2009));   forwards[6] = 0.0230349627478;
        dates.add(new Date(29, Month.DECEMBER, 2010));   forwards[7] = 0.0087631647476;
        dates.add(new Date(29, Month.DECEMBER, 2011));   forwards[8] = 0.0219084299499;
        dates.add(new Date(31, Month.DECEMBER, 2012));   forwards[9] = 0.0244798766219;
        dates.add(new Date(30, Month.DECEMBER, 2013));   forwards[10] = 0.0267885498456;
        dates.add(new Date(29, Month.DECEMBER, 2014));   forwards[11] = 0.0266922867562;
        dates.add(new Date(29, Month.DECEMBER, 2015));   forwards[12] = 0.0271052126386;
        dates.add(new Date(29, Month.DECEMBER, 2016));   forwards[13] = 0.0268829891648;
        dates.add(new Date(29, Month.DECEMBER, 2017));   forwards[14] = 0.0264594744498;
        dates.add(new Date(31, Month.DECEMBER, 2018));   forwards[15] = 0.0273450367424;
        dates.add(new Date(30, Month.DECEMBER, 2019));   forwards[16] = 0.0294852614749;
        dates.add(new Date(29, Month.DECEMBER, 2020));   forwards[17] = 0.0285556119719;
        dates.add(new Date(29, Month.DECEMBER, 2021));   forwards[18] = 0.0305557764659;
        dates.add(new Date(29, Month.DECEMBER, 2022));   forwards[19] = 0.0292244738422;
        dates.add(new Date(29, Month.DECEMBER, 2023));   forwards[20] = 0.0263917004194;
        dates.add(new Date(29, Month.DECEMBER, 2028));   forwards[21] = 0.0239626970243;
        dates.add(new Date(29, Month.DECEMBER, 2033));   forwards[22] = 0.0216417108090;
        dates.add(new Date(29, Month.DECEMBER, 2038));   forwards[23] = 0.0228343838422;
        dates.add(new Date(31, Month.DECEMBER, 2199));   forwards[24] = 0.0228343838422;

        Handle<YieldTermStructure> r = new Handle<>(
                new jquant.termstructures.yield.ForwardCurve(dates, forwards,
                        new Actual360()), true);

        Handle<BlackVolTermStructure> sigma = new Handle<>(
                new BlackConstantVol(tomorrow, new NullCalendar(),
                        21.685235548092248,
                        new jquant.time.daycounters.Thirty360(
                                jquant.time.daycounters.Thirty360.Convention.BondBasis)),
                true);

        jquant.processes.BlackProcess process =
                new jquant.processes.BlackProcess(u, r, sigma);

        Handle<Quote> spread = new Handle<>(
                new SimpleQuote(0.11498700678012874), true);

        Date issueDate = new Date(23, Month.JULY, 2008);
        Date maturityDate = new Date(1, Month.AUGUST, 2013);
        Calendar calendar = new jquant.time.calendars.UnitedStates(
                jquant.time.calendars.UnitedStates.Market.GovernmentBond);
        Schedule schedule = new MakeSchedule()
                .from(issueDate)
                .to(maturityDate)
                .withTenor(new Period(6, TimeUnit.MONTHS))
                .withCalendar(calendar)
                .withConvention(BusinessDayConvention.UNADJUSTED)
                .toSchedule();
        int settlementDays = 3;
        jquant.Exercise exercise = new jquant.EuropeanExercise(maturityDate);
        double conversionRatio = 100.0 / 20.3175;
        double[] coupons = new double[schedule.size() - 1];
        java.util.Arrays.fill(coupons, 0.05);
        DayCounter dayCounter = new jquant.time.daycounters.Thirty360(
                jquant.time.daycounters.Thirty360.Convention.BondBasis);
        List<Callability> no_callability = new ArrayList<>();
        List<Dividend> no_dividends = new ArrayList<>();
        double redemption = 100.0;

        ConvertibleFixedCouponBond bond = new ConvertibleFixedCouponBond(
                exercise, conversionRatio,
                no_callability,
                issueDate, settlementDays,
                coupons, dayCounter,
                schedule, redemption);
        bond.setPricingEngine(new BinomialConvertibleEngine(
                process, 600, spread, no_dividends,
                BinomialConvertibleEngine.TreeType.COX_ROSS_RUBINSTEIN));

        try {
            double x = bond.NPV();  // should throw; if not, an INF was not detected.
            fail("INF result was not detected: " + x + " returned");
        } catch (IllegalArgumentException expected) {
            // as expected. Do nothing.

            // Note: we're expecting an Error we threw, not just any
            // exception.  If something else is thrown, then there's
            // another problem and the test must fail.
        }
    }
}
