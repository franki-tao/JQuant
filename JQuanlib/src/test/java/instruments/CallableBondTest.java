package instruments;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.experimental.callablebonds.BlackCallableFixedRateBondEngine;
import jquant.experimental.callablebonds.BlackCallableZeroCouponBondEngine;
import jquant.experimental.callablebonds.CallableBond;
import jquant.experimental.callablebonds.CallableFixedRateBond;
import jquant.experimental.callablebonds.CallableZeroCouponBond;
import jquant.experimental.callablebonds.TreeCallableFixedRateBondEngine;
import jquant.experimental.callablebonds.TreeCallableZeroCouponBondEngine;
import jquant.indexes.IndexManager;
import jquant.instruments.Bond;
import jquant.instruments.Callability;
import jquant.instruments.FixedRateBond;
import jquant.instruments.ZeroCouponBond;
import jquant.models.ShortRateModel;
import jquant.models.shortrate.onefactormodels.HullWhite;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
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
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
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
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/callablebonds.cpp} tests
 * (suite {@code CallableBondTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; the messages are accumulated and the test fails at the end. Official
 * {@code BOOST_TEST_MESSAGE} is printed.
 */
public class CallableBondTest {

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

    private static List<Callability> callSchedule(Callability.Type type, double price,
                                                  List<Date> dates) {
        List<Callability> schedule = new ArrayList<>();
        for (Date date : dates)
            schedule.add(new Callability(new Bond.Price(price,
                    Bond.Price.Type.CLEAN), type, date));
        return schedule;
    }

    /** Fixture from official {@code struct Globals}. */
    private static final class Globals {
        Date today, settlement;
        Calendar calendar;
        DayCounter dayCounter;
        BusinessDayConvention rollingConvention;

        RelinkableHandle<YieldTermStructure> termStructure = new RelinkableHandle<>();
        RelinkableHandle<ShortRateModel> model = new RelinkableHandle<>();

        Date issueDate() {
            // ensure that we're in mid-coupon
            return calendar.adjust(today.substract(100));
        }

        Date maturityDate() {
            // ensure that we're in mid-coupon
            return calendar.advance(issueDate(), 10, TimeUnit.YEARS);
        }

        List<Date> evenYears() {
            List<Date> dates = new ArrayList<>();
            for (int i = 2; i < 10; i += 2)
                dates.add(calendar.advance(issueDate(), i, TimeUnit.YEARS));
            return dates;
        }

        List<Date> oddYears() {
            List<Date> dates = new ArrayList<>();
            for (int i = 1; i < 10; i += 2)
                dates.add(calendar.advance(issueDate(), i, TimeUnit.YEARS));
            return dates;
        }

        FlatForward makeFlatCurve(double r) {
            return new FlatForward(settlement, r, dayCounter);
        }

        FlatForward makeFlatCurve(Handle<Quote> r) {
            return new FlatForward(settlement, r, dayCounter);
        }

        Globals() {
            calendar = new Target();
            dayCounter = new Actual365Fixed();
            rollingConvention = BusinessDayConvention.MODIFIED_FOLLOWING;

            today = Settings.instance.evaluationDate().Date().copy();
            settlement = calendar.advance(today, 2, TimeUnit.DAYS);
        }
    }

    private static Schedule semiannualSchedule(Globals vars) {
        return new MakeSchedule().from(vars.issueDate()).to(vars.maturityDate())
                .withCalendar(vars.calendar)
                .withFrequency(Frequency.SEMIANNUAL)
                .withConvention(vars.rollingConvention)
                .withRule(DateGenerationRule.BACKWARD)
                .toSchedule();
    }

    // ------------------------------------------------------------------
    // Batch 1: tree-path cases
    // ------------------------------------------------------------------

    @Test
    void testInterplay() {
        message("Testing interplay of callability and puttability for callable bonds...");

        Globals vars = new Globals();

        vars.termStructure.linkTo(vars.makeFlatCurve(0.03), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        int timeSteps = 240;

        PricingEngine engine = new TreeCallableZeroCouponBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        /* case 1: an earlier out-of-the-money callability must prevent
                   a later in-the-money puttability
        */
        List<Callability> callabilities = new ArrayList<>();

        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call,
                vars.calendar.advance(vars.issueDate(), 4, TimeUnit.YEARS)));

        callabilities.add(new Callability(
                new Bond.Price(1000.0, Bond.Price.Type.CLEAN),
                Callability.Type.Put,
                vars.calendar.advance(vars.issueDate(), 6, TimeUnit.YEARS)));

        CallableZeroCouponBond bond = new CallableZeroCouponBond(3, 100.0,
                vars.calendar, vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        bond.setPricingEngine(engine);

        double expected = callabilities.get(0).price().amount()
                * vars.termStructure.currentLink().discount(callabilities.get(0).date())
                / vars.termStructure.currentLink().discount(bond.settlementDate());

        if (Math.abs(bond.settlementValue() - expected) > 1.0e-2)
            boostErrors.add("callability not exercised correctly:\n"
                    + "    calculated NPV: " + bond.settlementValue() + "\n"
                    + "    expected:       " + expected + "\n"
                    + "    difference:     " + (bond.settlementValue() - expected));

        /* case 2: same as case 1, with an added callability later on */
        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call,
                vars.calendar.advance(vars.issueDate(), 8, TimeUnit.YEARS)));

        bond = new CallableZeroCouponBond(3, 100.0, vars.calendar,
                vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        bond.setPricingEngine(engine);

        if (Math.abs(bond.settlementValue() - expected) > 1.0e-2)
            boostErrors.add("callability not exercised correctly:\n"
                    + "    calculated NPV: " + bond.settlementValue() + "\n"
                    + "    expected:       " + expected + "\n"
                    + "    difference:     " + (bond.settlementValue() - expected));

        /* case 3: an earlier in-the-money puttability must prevent
                   a later in-the-money callability
        */
        callabilities.clear();

        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Put,
                vars.calendar.advance(vars.issueDate(), 4, TimeUnit.YEARS)));

        callabilities.add(new Callability(
                new Bond.Price(10.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call,
                vars.calendar.advance(vars.issueDate(), 6, TimeUnit.YEARS)));

        bond = new CallableZeroCouponBond(3, 100.0, vars.calendar,
                vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        bond.setPricingEngine(engine);

        expected = callabilities.get(0).price().amount()
                * vars.termStructure.currentLink().discount(callabilities.get(0).date())
                / vars.termStructure.currentLink().discount(bond.settlementDate());

        if (Math.abs(bond.settlementValue() - expected) > 1.0e-2)
            boostErrors.add("puttability not exercised correctly:\n"
                    + "    calculated NPV: " + bond.settlementValue() + "\n"
                    + "    expected:       " + expected + "\n"
                    + "    difference:     " + (bond.settlementValue() - expected));

        /* case 4: same as case 3, with an added puttability later on */
        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Put,
                vars.calendar.advance(vars.issueDate(), 8, TimeUnit.YEARS)));

        bond = new CallableZeroCouponBond(3, 100.0, vars.calendar,
                vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        bond.setPricingEngine(engine);

        if (Math.abs(bond.settlementValue() - expected) > 1.0e-2)
            boostErrors.add("puttability not exercised correctly:\n"
                    + "    calculated NPV: " + bond.settlementValue() + "\n"
                    + "    expected:       " + expected + "\n"
                    + "    difference:     " + (bond.settlementValue() - expected));

        checkBoostErrors();
    }

    @Test
    void testConsistency() {
        message("Testing consistency of callable bonds...");

        Globals vars = new Globals();

        vars.termStructure.linkTo(vars.makeFlatCurve(0.032), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        Schedule schedule = semiannualSchedule(vars);

        double[] coupons = {0.05};

        FixedRateBond bond = new FixedRateBond(3, 100.0, schedule,
                coupons, new Thirty360(Thirty360.Convention.BondBasis),
                BusinessDayConvention.FOLLOWING, 100.0);
        bond.setPricingEngine(new DiscountingBondEngine(vars.termStructure));

        List<Callability> callabilities =
                callSchedule(Callability.Type.Call, 110.0, vars.evenYears());
        List<Callability> puttabilities =
                callSchedule(Callability.Type.Put, 90.0, vars.oddYears());

        int timeSteps = 240;

        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        CallableFixedRateBond callable = new CallableFixedRateBond(3, 100.0,
                schedule, coupons, new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        callable.setPricingEngine(engine);

        CallableFixedRateBond puttable = new CallableFixedRateBond(3, 100.0,
                schedule, coupons, new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), puttabilities);
        puttable.setPricingEngine(engine);

        if (bond.cleanPrice() <= callable.cleanPrice())
            boostErrors.add("inconsistent prices:\n"
                    + "    plain bond: " + bond.cleanPrice() + "\n"
                    + "    callable:   " + callable.cleanPrice() + "\n"
                    + " (should be lower)");

        if (bond.cleanPrice() >= puttable.cleanPrice())
            boostErrors.add("inconsistent prices:\n"
                    + "    plain bond: " + bond.cleanPrice() + "\n"
                    + "    puttable:   " + puttable.cleanPrice() + "\n"
                    + " (should be higher)");

        checkBoostErrors();
    }

    @Test
    void testObservability() {
        message("Testing observability of callable bonds...");

        Globals vars = new Globals();

        SimpleQuote observable = new SimpleQuote(0.03);
        Handle<Quote> h = new Handle<>(observable, true);
        vars.termStructure.linkTo(vars.makeFlatCurve(h), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        Schedule schedule = semiannualSchedule(vars);

        double[] coupons = {0.05};

        List<Callability> callabilities = new ArrayList<>();

        for (Date callabilityDate : vars.evenYears())
            callabilities.add(new Callability(new Bond.Price(110.0,
                    Bond.Price.Type.CLEAN), Callability.Type.Call, callabilityDate));
        for (Date puttabilityDate : vars.oddYears())
            callabilities.add(new Callability(new Bond.Price(90.0,
                    Bond.Price.Type.CLEAN), Callability.Type.Put, puttabilityDate));

        CallableZeroCouponBond bond = new CallableZeroCouponBond(3, 100.0,
                vars.calendar, vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        int timeSteps = 240;

        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        bond.setPricingEngine(engine);

        double originalValue = bond.NPV();

        observable.setValue(0.04);

        if (bond.NPV() == originalValue)
            boostErrors.add("callable coupon bond was not notified of observable change");

        checkBoostErrors();
    }

    @Test
    void testDegenerate() {
        message("Repricing bonds using degenerate callable bonds...");

        Globals vars = new Globals();

        vars.termStructure.linkTo(vars.makeFlatCurve(0.034), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        Schedule schedule = semiannualSchedule(vars);

        double[] coupons = {0.05};

        ZeroCouponBond zeroCouponBond = new ZeroCouponBond(3, vars.calendar,
                100.0, vars.maturityDate(), vars.rollingConvention);
        FixedRateBond couponBond = new FixedRateBond(3, 100.0, schedule,
                coupons, new Thirty360(Thirty360.Convention.BondBasis),
                BusinessDayConvention.FOLLOWING, 100.0);

        // no callability
        List<Callability> callabilities = new ArrayList<>();

        CallableZeroCouponBond bond1 = new CallableZeroCouponBond(3, 100.0,
                vars.calendar, vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        CallableFixedRateBond bond2 = new CallableFixedRateBond(3, 100.0,
                schedule, coupons,
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        PricingEngine discountingEngine =
                new DiscountingBondEngine(vars.termStructure);

        zeroCouponBond.setPricingEngine(discountingEngine);
        couponBond.setPricingEngine(discountingEngine);

        int timeSteps = 240;

        PricingEngine treeEngine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        bond1.setPricingEngine(treeEngine);
        bond2.setPricingEngine(treeEngine);

        double tolerance = 1.0e-4;

        if (Math.abs(bond1.cleanPrice() - zeroCouponBond.cleanPrice()) > tolerance)
            boostErrors.add("failed to reproduce zero-coupon bond price:\n"
                    + "    calculated: " + bond1.cleanPrice() + "\n"
                    + "    expected:   " + zeroCouponBond.cleanPrice());

        if (Math.abs(bond2.cleanPrice() - couponBond.cleanPrice()) > tolerance)
            boostErrors.add("failed to reproduce fixed-rate bond price:\n"
                    + "    calculated: " + bond2.cleanPrice() + "\n"
                    + "    expected:   " + couponBond.cleanPrice());

        // out-of-the-money callability
        for (Date callabilityDate : vars.evenYears())
            callabilities.add(new Callability(new Bond.Price(10000.0,
                    Bond.Price.Type.CLEAN), Callability.Type.Call, callabilityDate));
        for (Date puttabilityDate : vars.oddYears())
            callabilities.add(new Callability(new Bond.Price(0.0,
                    Bond.Price.Type.CLEAN), Callability.Type.Put, puttabilityDate));

        bond1 = new CallableZeroCouponBond(3, 100.0, vars.calendar,
                vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        bond2 = new CallableFixedRateBond(3, 100.0, schedule, coupons,
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        bond1.setPricingEngine(treeEngine);
        bond2.setPricingEngine(treeEngine);

        if (Math.abs(bond1.cleanPrice() - zeroCouponBond.cleanPrice()) > tolerance)
            boostErrors.add("failed to reproduce zero-coupon bond price:\n"
                    + "    calculated: " + bond1.cleanPrice() + "\n"
                    + "    expected:   " + zeroCouponBond.cleanPrice());

        if (Math.abs(bond2.cleanPrice() - couponBond.cleanPrice()) > tolerance)
            boostErrors.add("failed to reproduce fixed-rate bond price:\n"
                    + "    calculated: " + bond2.cleanPrice() + "\n"
                    + "    expected:   " + couponBond.cleanPrice());

        checkBoostErrors();
    }

    @Test
    void testCached() {
        message("Testing callable-bond value against cached values...");

        Globals vars = new Globals();

        vars.today = new Date(3, Month.JUNE, 2004);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, 3, TimeUnit.DAYS);

        vars.termStructure.linkTo(vars.makeFlatCurve(0.032), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        Schedule schedule = semiannualSchedule(vars);

        double[] coupons = {0.05};

        List<Callability> callabilities = new ArrayList<>();
        List<Callability> puttabilities = new ArrayList<>();
        List<Callability> allExercises = new ArrayList<>();

        for (Date callabilityDate : vars.evenYears()) {
            Callability exercise = new Callability(new Bond.Price(110.0,
                    Bond.Price.Type.CLEAN), Callability.Type.Call, callabilityDate);
            callabilities.add(exercise);
            allExercises.add(exercise);
        }
        for (Date puttabilityDate : vars.oddYears()) {
            Callability exercise = new Callability(new Bond.Price(100.0,
                    Bond.Price.Type.CLEAN), Callability.Type.Put, puttabilityDate);
            puttabilities.add(exercise);
            allExercises.add(exercise);
        }

        int timeSteps = 240;

        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        double tolerance = 1.0e-8;

        double storedPrice1 = 110.60975477;
        CallableFixedRateBond bond1 = new CallableFixedRateBond(3, 10000.0,
                schedule, coupons, new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        bond1.setPricingEngine(engine);

        if (Math.abs(bond1.cleanPrice() - storedPrice1) > tolerance)
            boostErrors.add("failed to reproduce cached callable-bond price:\n"
                    + "    calculated: " + bond1.cleanPrice() + "\n"
                    + "    expected:   " + storedPrice1);

        double storedPrice2 = 115.16559362;
        CallableFixedRateBond bond2 = new CallableFixedRateBond(3, 10000.0,
                schedule, coupons, new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), puttabilities);
        bond2.setPricingEngine(engine);

        if (Math.abs(bond2.cleanPrice() - storedPrice2) > tolerance)
            boostErrors.add("failed to reproduce cached puttable-bond price:\n"
                    + "    calculated: " + bond2.cleanPrice() + "\n"
                    + "    expected:   " + storedPrice2);

        double storedPrice3 = 110.97509625;
        CallableFixedRateBond bond3 = new CallableFixedRateBond(3, 10000.0,
                schedule, coupons, new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), allExercises);
        bond3.setPricingEngine(engine);

        if (Math.abs(bond3.cleanPrice() - storedPrice3) > tolerance)
            boostErrors.add("failed to reproduce cached callable/puttable-bond price:\n"
                    + "    calculated: " + bond3.cleanPrice() + "\n"
                    + "    expected:   " + storedPrice3);

        checkBoostErrors();
    }

    @Test
    void testSnappingExerciseDate2ClosestCouponDate() {
        message("Testing snap of callability dates to the closest coupon date...");

        /* This is a test case inspired by
         * https://github.com/lballabio/QuantLib/issues/930#issuecomment-853886024 */

        Date today = new Date(18, Month.MAY, 2021);

        setEvaluationDate(today);

        Calendar calendar = new jquant.time.calendars.UnitedStates(
                jquant.time.calendars.UnitedStates.Market.FederalReserve);
        DayCounter accrualDCC = new Thirty360(Thirty360.Convention.USA);
        Frequency frequency = Frequency.SEMIANNUAL;
        RelinkableHandle<YieldTermStructure> termStructure = new RelinkableHandle<>();
        termStructure.linkTo(new FlatForward(today, 0.02,
                new Actual365Fixed()), true);

        final Calendar cal = calendar;
        final DayCounter dcc = accrualDCC;
        final Frequency freq = frequency;
        final RelinkableHandle<YieldTermStructure> ts = termStructure;

        class Bonds {
            CallableFixedRateBond callableBond;
            FixedRateBond fixedRateBond;
        }

        Function<Date, Bonds> makeBonds = callDate -> {
            int settlementDays = 2;
            Date settlementDate = new Date(20, Month.MAY, 2021);
            double coupon = 0.05;
            double faceAmount = 100.00;
            double redemption = faceAmount;
            Date maturityDate = new Date(14, Month.FEBRUARY, 2026);
            Date issueDate = settlementDate.substract(2 * 366);
            Schedule schedule = new MakeSchedule()
                    .from(issueDate)
                    .to(maturityDate)
                    .withFrequency(freq)
                    .withCalendar(cal)
                    .withConvention(BusinessDayConvention.UNADJUSTED)
                    .withTerminationDateConvention(BusinessDayConvention.UNADJUSTED)
                    .backwards()
                    .endOfMonth(false)
                    .toSchedule();
            double[] coupons = new double[schedule.size() - 1];
            java.util.Arrays.fill(coupons, coupon);

            List<Callability> callabilitySchedule = new ArrayList<>();
            callabilitySchedule.add(new Callability(
                    new Bond.Price(faceAmount, Bond.Price.Type.CLEAN),
                    Callability.Type.Call, callDate));

            Bonds result = new Bonds();
            result.callableBond = new CallableFixedRateBond(
                    settlementDays, faceAmount, schedule, coupons, dcc,
                    BusinessDayConvention.FOLLOWING, redemption, issueDate,
                    callabilitySchedule);

            HullWhite model = new HullWhite(ts, 1e-12, 0.003);
            result.callableBond.setPricingEngine(
                    new TreeCallableFixedRateBondEngine(model, 40));

            Schedule fixedRateBondSchedule = schedule.until(callDate);
            double[] fixedRateBondCoupons = new double[schedule.size() - 1];
            java.util.Arrays.fill(fixedRateBondCoupons, coupon);

            result.fixedRateBond = new FixedRateBond(
                    settlementDays, faceAmount, fixedRateBondSchedule,
                    fixedRateBondCoupons, dcc,
                    BusinessDayConvention.FOLLOWING, redemption, issueDate);
            result.fixedRateBond.setPricingEngine(
                    new DiscountingBondEngine(ts));

            return result;
        };

        Date initialCallDate = new Date(14, Month.FEBRUARY, 2022);
        double tolerance = 1e-10;
        double prevOAS = 0.0266;
        double expectedOasStep = 0.00005;

        for (int i = -10; i < 11; i++) {
            Date callDate = initialCallDate.add(i * 1);
            if (cal.isBusinessDay(callDate)) {
                Bonds bonds = makeBonds.apply(callDate);
                double npvFixedRateBond = bonds.fixedRateBond.NPV();
                double npvCallable = bonds.callableBond.NPV();

                if (Math.abs(npvCallable - npvFixedRateBond) > tolerance)
                    boostErrors.add("failed to reproduce bond price at "
                            + callDate + ":\n"
                            + "    calculated: " + npvCallable + "\n"
                            + "    expected:   " + npvFixedRateBond
                            + " +/- " + tolerance);

                double cleanPrice = bonds.callableBond.cleanPrice() - 2.0;
                double oas = bonds.callableBond.OAS(cleanPrice, ts, dcc,
                        Compounding.Continuous, freq);
                if (prevOAS - oas < expectedOasStep)
                    boostErrors.add("failed to get expected change in OAS at "
                            + callDate + ":\n"
                            + "    calculated: " + oas + "\n"
                            + "      previous: " + prevOAS + "\n"
                            + "  should at least change by " + expectedOasStep);
                prevOAS = oas;
            }
        }

        checkBoostErrors();
    }

    @Test
    void testUnexercisableCallability() {
        message("Testing that an unexercisable callability leaves the price alone...");

        Globals vars = new Globals();

        vars.today = new Date(3, Month.JUNE, 2004);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, 3, TimeUnit.DAYS);

        vars.termStructure.linkTo(vars.makeFlatCurve(0.032), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        Schedule schedule = semiannualSchedule(vars);

        int timeSteps = 240;

        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        Function<List<Callability>, Double> price = exercises -> {
            CallableFixedRateBond bond = new CallableFixedRateBond(3, 10000.0,
                    schedule, new double[]{0.05},
                    new Thirty360(Thirty360.Convention.BondBasis),
                    vars.rollingConvention, 100.0, vars.issueDate(), exercises);
            bond.setPricingEngine(engine);
            return bond.cleanPrice();
        };

        Date couponDate = schedule.date(8);
        double tolerance = 1e-10;

        for (Callability.Type type : new Callability.Type[]{
                Callability.Type.Call, Callability.Type.Put}) {
            double strike = type == Callability.Type.Call ? 100.0 : 110.0;
            double unreachable = type == Callability.Type.Call ? 200.0 : 0.0;

            List<Callability> onCouponDate = new ArrayList<>();
            onCouponDate.add(new Callability(
                    new Bond.Price(strike, Bond.Price.Type.CLEAN), type, couponDate));

            double expected = price.apply(onCouponDate);

            for (int days = 1; days <= 7; ++days) {
                List<Callability> exercises = new ArrayList<>();
                exercises.add(new Callability(
                        new Bond.Price(unreachable, Bond.Price.Type.DIRTY),
                        type, couponDate.substract(days)));
                exercises.add(onCouponDate.get(0));

                double calculated = price.apply(exercises);
                if (Math.abs(calculated - expected) > tolerance)
                    boostErrors.add("unexercisable "
                            + (type == Callability.Type.Call ? "call" : "put")
                            + " on " + couponDate.substract(days)
                            + " changed the price:\n"
                            + "    calculated: " + calculated + "\n"
                            + "    expected:   " + expected);
            }
        }

        checkBoostErrors();
    }

    @Test
    void testCallabilityTypeAfterSettledCallability() {
        message("Testing callability types after a settled callability...");

        Globals vars = new Globals();

        vars.today = new Date(3, Month.JUNE, 2004);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, 3, TimeUnit.DAYS);

        vars.termStructure.linkTo(vars.makeFlatCurve(0.032), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        Schedule schedule = semiannualSchedule(vars);

        int timeSteps = 240;

        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        Function<List<Callability>, Double> price = exercises -> {
            CallableFixedRateBond bond = new CallableFixedRateBond(3, 10000.0,
                    schedule, new double[]{0.05},
                    new Thirty360(Thirty360.Convention.BondBasis),
                    vars.rollingConvention, 100.0, vars.issueDate(), exercises);
            bond.setPricingEngine(engine);
            return bond.cleanPrice();
        };

        double tolerance = 1e-10;

        for (Callability.Type type : new Callability.Type[]{
                Callability.Type.Call, Callability.Type.Put}) {
            Callability.Type settledType = type == Callability.Type.Call
                    ? Callability.Type.Put : Callability.Type.Call;

            List<Callability> live = new ArrayList<>();
            for (int i : new int[]{4, 8})
                live.add(new Callability(new Bond.Price(100.0,
                        Bond.Price.Type.CLEAN), type, schedule.date(i)));

            // a callability on the settlement date has already occurred
            List<Callability> exercises = new ArrayList<>();
            exercises.add(new Callability(new Bond.Price(100.0,
                    Bond.Price.Type.CLEAN), settledType, vars.settlement));
            exercises.addAll(live);

            double expected = price.apply(live);
            double calculated = price.apply(exercises);
            if (Math.abs(calculated - expected) > tolerance)
                boostErrors.add("settled "
                        + (settledType == Callability.Type.Call ? "call" : "put")
                        + " changed the price of a bond with later "
                        + (type == Callability.Type.Call ? "calls" : "puts") + ":\n"
                        + "    calculated: " + calculated + "\n"
                        + "    expected:   " + expected);
        }

        checkBoostErrors();
    }

    @Test
    void testCallableFixedRateBondWithArbitrarySchedule() {
        message("Testing callable fixed-rate bond with arbitrary schedule...");

        Globals vars = new Globals();

        int settlementDays = 2;
        vars.today = new Date(10, Month.JANUARY, 2020);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, settlementDays,
                TimeUnit.DAYS);

        vars.termStructure.linkTo(vars.makeFlatCurve(0.03), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        int timeSteps = 240;
        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        List<Date> dates = new ArrayList<>(4);
        dates.add(new Date(20, Month.FEBRUARY, 2020));
        dates.add(new Date(15, Month.AUGUST, 2020));
        dates.add(new Date(25, Month.SEPTEMBER, 2021));
        dates.add(new Date(27, Month.JANUARY, 2022));

        Schedule schedule = new Schedule(dates, vars.calendar,
                BusinessDayConvention.UNADJUSTED);

        List<Callability> callabilities = new ArrayList<>();
        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call, dates.get(2)));

        double[] coupons = {0.06};

        CallableFixedRateBond callableBond = new CallableFixedRateBond(
                settlementDays, 100.0, schedule, coupons, vars.dayCounter,
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);
        callableBond.setPricingEngine(engine);

        assertDoesNotThrow((org.junit.jupiter.api.function.Executable)
                callableBond::cleanPrice);
    }

    // ------------------------------------------------------------------
    // Batch 2: Black-engine cases
    // ------------------------------------------------------------------

    @Test
    void testBlackEngine() {
        message("Testing Black engine for European callable bonds...");

        Globals vars = new Globals();

        vars.today = new Date(20, Month.SEPTEMBER, 2022);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, 3, TimeUnit.DAYS);

        vars.termStructure.linkTo(vars.makeFlatCurve(0.03), true);

        List<Callability> callabilities = new ArrayList<>();
        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call,
                vars.calendar.advance(vars.issueDate(), 4, TimeUnit.YEARS)));

        CallableZeroCouponBond bond = new CallableZeroCouponBond(3, 10000.0,
                vars.calendar, vars.maturityDate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        bond.setPricingEngine(new BlackCallableZeroCouponBondEngine(
                new Handle<>(new SimpleQuote(0.3), true), vars.termStructure));

        double cached = 74.54521578;
        double calculated = bond.cleanPrice();

        if (Math.abs(calculated - cached) > 1.0e-4)
            boostErrors.add("failed to reproduce cached price:\n"
                    + "    calculated NPV: " + calculated + "\n"
                    + "    cached:         " + cached + "\n"
                    + "    difference:     " + (calculated - cached));

        checkBoostErrors();
    }

    @Test
    void testImpliedVol() {
        message("Testing implied-volatility calculation for callable bonds...");

        Globals vars = new Globals();

        vars.termStructure.linkTo(vars.makeFlatCurve(0.03), true);

        Schedule schedule = semiannualSchedule(vars);

        double[] coupons = {0.01};

        List<Callability> callabilities = new ArrayList<>();
        callabilities.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call,
                schedule.at(8)));

        CallableFixedRateBond bond = new CallableFixedRateBond(3, 10000.0,
                schedule, coupons,
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        Bond.Price targetPrice = new Bond.Price(78.50, Bond.Price.Type.DIRTY);
        double volatility = bond.impliedVolatility(targetPrice,
                vars.termStructure,
                1e-8,  // accuracy
                200,   // max evaluations
                1e-4,  // min vol
                1.0);  // max vol

        bond.setPricingEngine(new BlackCallableFixedRateBondEngine(
                new Handle<>(new SimpleQuote(volatility), true),
                vars.termStructure));

        if (Math.abs(bond.dirtyPrice() - targetPrice.amount()) > 1.0e-4)
            boostErrors.add(
                    "failed to reproduce target dirty price with implied volatility:\n"
                    + "    calculated price: " + bond.dirtyPrice() + "\n"
                    + "    expected:         " + targetPrice.amount() + "\n"
                    + "    difference:       "
                    + (bond.dirtyPrice() - targetPrice.amount()));

        targetPrice = new Bond.Price(78.50, Bond.Price.Type.CLEAN);
        volatility = bond.impliedVolatility(targetPrice,
                vars.termStructure,
                1e-8,  // accuracy
                200,   // max evaluations
                1e-4,  // min vol
                1.0);  // max vol

        bond.setPricingEngine(new BlackCallableFixedRateBondEngine(
                new Handle<>(new SimpleQuote(volatility), true),
                vars.termStructure));

        if (Math.abs(bond.cleanPrice() - targetPrice.amount()) > 1.0e-4)
            boostErrors.add(
                    "failed to reproduce target clean price with implied volatility:\n"
                    + "    calculated price: " + bond.cleanPrice() + "\n"
                    + "    expected:         " + targetPrice.amount() + "\n"
                    + "    difference:       "
                    + (bond.cleanPrice() - targetPrice.amount()));

        checkBoostErrors();
    }

    @Test
    void testBlackEngineDeepInTheMoney() {
        message("Testing Black engine for deep ITM European callable bond...");

        Globals vars = new Globals();

        vars.today = new Date(20, Month.SEPTEMBER, 2022);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, 3, TimeUnit.DAYS);

        vars.termStructure.linkTo(vars.makeFlatCurve(0.05), true);

        Schedule schedule = semiannualSchedule(vars);

        double[] coupons = {0.0};

        Date callabilityDate = schedule.at(6);
        double strike = 50.0;  // definitely ITM; see also the volatility value below

        List<Callability> callabilities = new ArrayList<>();
        callabilities.add(new Callability(
                new Bond.Price(50.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call,
                callabilityDate));

        CallableFixedRateBond bond = new CallableFixedRateBond(3, 10000.0,
                schedule, coupons,
                new Thirty360(Thirty360.Convention.BondBasis),
                vars.rollingConvention, 100.0, vars.issueDate(), callabilities);

        double vol = 1e-10;
        bond.setPricingEngine(new BlackCallableFixedRateBondEngine(
                new Handle<>(new SimpleQuote(vol), true),
                vars.termStructure));

        double expected = strike * vars.termStructure.currentLink().discount(callabilityDate)
                / vars.termStructure.currentLink().discount(bond.settlementDate());
        double calculated = bond.cleanPrice();

        if (Math.abs(calculated - expected) > 1.0e-8)
            boostErrors.add("failed to reproduce expected price:\n"
                    + "    calculated: " + calculated + "\n"
                    + "    expected:   " + expected);

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // Batch 3: OAS, ex-coupon continuity, effective duration/convexity
    // ------------------------------------------------------------------

    @Test
    void testCallableBondOasWithDifferentNotinals() {
        message("Testing callable fixed-rate bond OAS with different notionals...");

        Globals vars = new Globals();

        int settlementDays = 2;
        vars.today = new Date(10, Month.JANUARY, 2020);
        setEvaluationDate(vars.today);
        vars.settlement = vars.calendar.advance(vars.today, settlementDays,
                TimeUnit.DAYS);

        double[] coupons = {0.055};
        DayCounter dc = vars.dayCounter;
        Compounding compounding = Compounding.Compounded;
        Frequency frequency = Frequency.SEMIANNUAL;

        vars.termStructure.linkTo(vars.makeFlatCurve(0.03), true);
        vars.model.linkTo(new HullWhite(vars.termStructure), true);

        int timeSteps = 240;
        PricingEngine engine = new TreeCallableFixedRateBondEngine(
                vars.model.currentLink(), timeSteps, vars.termStructure);

        Schedule schedule = semiannualSchedule(vars);

        Date firstCallDate = schedule.at(schedule.size() - 5);
        Date lastCallDate = schedule.at(schedule.size() - 2);
        Schedule callabilityDates = schedule.after(firstCallDate);
        callabilityDates = callabilityDates.until(lastCallDate);

        List<Callability> callSchedule = new ArrayList<>();
        for (Date callDate : callabilityDates.dates()) {
            Bond.Price callPrice = new Bond.Price(100.0, Bond.Price.Type.CLEAN);
            callSchedule.add(new Callability(callPrice, Callability.Type.Call,
                    callDate));
        }

        CallableFixedRateBond callableBond100 = new CallableFixedRateBond(
                settlementDays, 100.0, schedule, coupons, vars.dayCounter,
                vars.rollingConvention, 100.0, vars.issueDate(), callSchedule);
        callableBond100.setPricingEngine(engine);

        CallableFixedRateBond callableBond25 = new CallableFixedRateBond(
                settlementDays, 25.0, schedule, coupons, vars.dayCounter,
                vars.rollingConvention, 100.0, vars.issueDate(), callSchedule);
        callableBond25.setPricingEngine(engine);

        double cleanPrice = 96.0;
        double oas100 = callableBond100.OAS(cleanPrice, vars.termStructure, dc,
                compounding, frequency);
        double oas25 = callableBond25.OAS(cleanPrice, vars.termStructure, dc,
                compounding, frequency);
        if (oas100 != oas25)
            boostErrors.add(
                    "failed to reproduce equal OAS with different notionals:\n"
                    + String.format("    OAS(bps) with notional 100.0:   %.2f%n",
                            oas100 * 10000)
                    + String.format("    OAS(bps) with notional 25.0:    %.2f",
                            oas25 * 10000));

        double oas = 0.0300;
        double cleanPrice100 = callableBond100.cleanPriceOAS(oas,
                vars.termStructure, dc, compounding, frequency);
        double cleanPrice25 = callableBond25.cleanPriceOAS(oas,
                vars.termStructure, dc, compounding, frequency);
        if (cleanPrice100 != cleanPrice25)
            boostErrors.add(
                    "failed to reproduce equal clean price given OAS with different notionals:\n"
                    + String.format("    clean price with notional 100.0:   %.2f%n",
                            cleanPrice100)
                    + String.format("    clean price with notional 25.0:    %.2f",
                            cleanPrice25));

        checkBoostErrors();
    }

    @Test
    void testOasContinuityThroughExCouponWindow() {
        message("Testing OAS continuity when call date crosses ex-coupon period...");

        /* This is a test case inspired by
         * https://github.com/lballabio/QuantLib/issues/2236
         *
         * When a call date falls between the ex-coupon date and the payment date,
         * OAS should vary smoothly (within tree discretization noise). Before the
         * fix, OAS jumped from ~+154 bps to ~-513 bps at the ex-coupon boundary
         * due to an inconsistency between how the tree continuation value includes
         * coupons and how the call price uses negative accrued during ex-coupon. */

        Date today = new Date(31, Month.JANUARY, 2024);
        setEvaluationDate(today);

        int settlementDays = 0;
        Calendar calendar = new UnitedStates(UnitedStates.Market.NYSE);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        BusinessDayConvention bdc = BusinessDayConvention.UNADJUSTED;
        Frequency frequency = Frequency.QUARTERLY;
        Period exCouponPeriod = new Period(14, TimeUnit.DAYS);

        Date issueDate = today;
        Date maturityDate = new Date(31, Month.JANUARY, 2029);
        double faceAmount = 100.0;
        double[] coupons = {0.06};
        double redemption = 100.0;

        Handle<YieldTermStructure> termStructure = new Handle<>(
                new FlatForward(today, 0.04, dc), true);
        ShortRateModel model = new HullWhite(termStructure);

        Schedule schedule = new MakeSchedule()
                .from(issueDate)
                .to(maturityDate)
                .withFrequency(frequency)
                .withCalendar(calendar)
                .withConvention(bdc)
                .withTerminationDateConvention(bdc)
                .backwards()
                .endOfMonth(true)
                .toSchedule();

        // First coupon payment date after today
        Date firstPaymentDate = schedule.date(1);
        Date exCouponDate = firstPaymentDate.substract(exCouponPeriod);

        // Sweep call date from 1 week before ex-coupon to 1 week after payment
        Date sweepStart = exCouponDate.substract(7);
        Date sweepEnd = firstPaymentDate.add(7);

        double cleanPrice = 100.0;
        Compounding compounding = Compounding.Compounded;

        double maxOas = -Double.MAX_VALUE;
        double minOas = Double.MAX_VALUE;

        for (Date callDate = sweepStart;
             TimeUtils.leq(callDate, sweepEnd);
             callDate = callDate.add(1)) {
            List<Callability> callSchedule = new ArrayList<>();
            callSchedule.add(new Callability(
                    new Bond.Price(redemption, Bond.Price.Type.CLEAN),
                    Callability.Type.Call, callDate));

            CallableFixedRateBond bond = new CallableFixedRateBond(
                    settlementDays, faceAmount, schedule, coupons, dc,
                    bdc, redemption, issueDate, callSchedule,
                    exCouponPeriod, new NullCalendar());
            bond.setPricingEngine(new TreeCallableFixedRateBondEngine(
                    model, 100, termStructure));

            double oas = bond.OAS(cleanPrice, termStructure, dc,
                    compounding, frequency) * 10000.0;
            maxOas = Math.max(maxOas, oas);
            minOas = Math.min(minOas, oas);
        }

        double oasRange = maxOas - minOas;

        // OAS should be reasonably continuous through the ex-coupon window.
        // A range of 50 bps allows for tree discretization noise; the bug
        // produced a range of ~667 bps.
        double tolerance = 50.0;
        if (oasRange > tolerance)
            boostErrors.add("OAS discontinuity across ex-coupon window:\n"
                    + String.format("    min OAS: %.2f bps%n", minOas)
                    + String.format("    max OAS: %.2f bps%n", maxOas)
                    + String.format("    range:   %.2f bps%n", oasRange)
                    + String.format("    tolerance: %.2f bps%n", tolerance)
                    + "    (sweep from " + sweepStart + " to " + sweepEnd + ")");

        checkBoostErrors();
    }

    @Test
    void testEffectiveDurationAndConvexity() {
        message("Testing effective duration and convexity of a callable "
                + "fixed-rate bond using dirty price...");

        Date settlementDate = new Date(30, Month.NOVEMBER, 2023);
        setEvaluationDate(settlementDate);

        Date effectiveDate = new Date(20, Month.MAY, 2021);
        Date maturityDate = new Date(1, Month.JUNE, 2029);
        Date firstCouponDate = new Date(1, Month.DECEMBER, 2021);

        Calendar calendar = new UnitedStates(
                UnitedStates.Market.GovernmentBond);
        DayCounter dayCount = new Thirty360(Thirty360.Convention.ISDA);

        Schedule schedule = new Schedule(effectiveDate, maturityDate,
                new Period(6, TimeUnit.MONTHS),
                calendar, BusinessDayConvention.UNADJUSTED,
                BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.BACKWARD, true, firstCouponDate, new Date());

        List<Callability> callSchedule = new ArrayList<>();
        callSchedule.add(new Callability(
                new Bond.Price(102.438, Bond.Price.Type.CLEAN),
                Callability.Type.Call, new Date(1, Month.JUNE, 2024)));
        callSchedule.add(new Callability(
                new Bond.Price(101.219, Bond.Price.Type.CLEAN),
                Callability.Type.Call, new Date(1, Month.JUNE, 2025)));
        callSchedule.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call, new Date(1, Month.JUNE, 2026)));
        callSchedule.add(new Callability(
                new Bond.Price(100.0, Bond.Price.Type.CLEAN),
                Callability.Type.Call, new Date(1, Month.JUNE, 2029)));

        int settlementDays = 2;
        double faceAmount = 100.0;
        double[] coupons = {0.04875};
        double redemption = 100.0;

        CallableFixedRateBond callableBond = new CallableFixedRateBond(
                settlementDays, faceAmount, schedule, coupons,
                dayCount, BusinessDayConvention.UNADJUSTED, redemption,
                effectiveDate, callSchedule);

        Handle<YieldTermStructure> flatRate = new Handle<>(
                new FlatForward(settlementDays, calendar, 0.05, dayCount), true);

        double alpha = 0.03;
        double sigma = 0.012;
        ShortRateModel hw = new HullWhite(flatRate, alpha, sigma);

        int gridSteps = TimeUtils.substract(maturityDate, settlementDate) / 30;
        PricingEngine engine = new TreeCallableFixedRateBondEngine(hw, gridSteps);
        callableBond.setPricingEngine(engine);

        double cleanPrice = 70.926;
        double oas = callableBond.OAS(cleanPrice, flatRate, dayCount,
                Compounding.Compounded, Frequency.SEMIANNUAL, settlementDate);

        double shift = 0.001;
        double effDur = callableBond.effectiveDuration(oas, flatRate, dayCount,
                Compounding.Compounded, Frequency.SEMIANNUAL, shift);
        double effConv = callableBond.effectiveConvexity(oas, flatRate, dayCount,
                Compounding.Compounded, Frequency.SEMIANNUAL, shift);

        // Compute expected duration and convexity manually using dirty price
        double accrued = callableBond.accruedAmount(settlementDate);
        double P0 = callableBond.cleanPriceOAS(oas, flatRate, dayCount,
                Compounding.Compounded, Frequency.SEMIANNUAL, settlementDate)
                + accrued;
        double P_up = callableBond.cleanPriceOAS(oas + shift, flatRate, dayCount,
                Compounding.Compounded, Frequency.SEMIANNUAL, settlementDate)
                + accrued;
        double P_down = callableBond.cleanPriceOAS(oas - shift, flatRate, dayCount,
                Compounding.Compounded, Frequency.SEMIANNUAL, settlementDate)
                + accrued;

        double expectedEffDur = (P_down - P_up) / (2.0 * P0 * shift);
        double expectedEffConv = (P_down + P_up - 2.0 * P0) / (P0 * shift * shift);

        // Value if clean price were incorrectly used in the denominator
        double cleanP0 = P0 - accrued;
        double incorrectEffDur = (P_down - P_up) / (2.0 * cleanP0 * shift);

        checkClose(effDur, expectedEffDur, 1e-4);
        checkClose(effConv, expectedEffConv, 1e-4);

        // Verify that the result differs significantly from the
        // clean-price-denominator calculation
        if (Math.abs(effDur - incorrectEffDur) <= 0.01)
            boostErrors.add("effective duration does not differ from the "
                    + "incorrect clean-price-denominator value:\n"
                    + "    effective duration: " + effDur + "\n"
                    + "    incorrect:          " + incorrectEffDur);

        checkBoostErrors();
    }

    /** Official {@code BOOST_CHECK_CLOSE}: percentage-relative tolerance. */
    private void checkClose(double calculated, double expected, double tolerance) {
        double diff = Math.abs(calculated - expected);
        double allowed = Math.abs(expected) * tolerance / 100.0;
        if (diff > allowed)
            boostErrors.add("checkClose failed:\n"
                    + "    calculated: " + calculated + "\n"
                    + "    expected:   " + expected + "\n"
                    + "    difference: " + diff + "\n"
                    + "    tolerance:  " + tolerance + "%");
    }
}
