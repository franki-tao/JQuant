package termstructures;

import jquant.Handle;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.RateAveraging;
import jquant.indexes.IndexManager;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Sofr;
import jquant.instruments.OvernightIndexFuture;
import jquant.math.interpolations.impl.Linear;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.Pillar;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.OvernightIndexFutureRateHelper;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.termstructures.yield.SofrFutureRateHelper;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/sofrfutures.cpp} tests
 * (suite {@code SofrFuturesTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; messages are accumulated and the test fails at the end. Official
 * {@code BOOST_TEST_MESSAGE} is printed.
 */
public class SofrFuturesTest {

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

    /** Official {@code QL_CHECK_SMALL}: absolute smallness. */
    private void checkSmall(double value, double tolerance) {
        if (Math.abs(value) > tolerance)
            boostErrors.add("checkSmall failed:"
                    + "\n    value:     " + String.format("%.12g", value)
                    + "\n    tolerance: " + String.format("%.12g", tolerance));
    }

    /** Official {@code SofrQuotes} fixture. */
    private record SofrQuote(Frequency freq, Month month, int year, double price) {
    }

    @Test
    public void testBootstrap() {
        message("Testing bootstrap over SOFR futures...");

        Date today = new Date(26, Month.OCTOBER, 2018);
        setEvaluationDate(today);

        SofrQuote[] sofrQuotes = {
                new SofrQuote(Frequency.MONTHLY, Month.OCTOBER, 2018, 97.8175),
                new SofrQuote(Frequency.MONTHLY, Month.NOVEMBER, 2018, 97.770),
                new SofrQuote(Frequency.MONTHLY, Month.DECEMBER, 2018, 97.685),
                new SofrQuote(Frequency.MONTHLY, Month.JANUARY, 2019, 97.595),
                new SofrQuote(Frequency.MONTHLY, Month.FEBRUARY, 2019, 97.590),
                new SofrQuote(Frequency.MONTHLY, Month.MARCH, 2019, 97.525),
                new SofrQuote(Frequency.QUARTERLY, Month.MARCH, 2019, 97.440),
                new SofrQuote(Frequency.QUARTERLY, Month.JUNE, 2019, 97.295),
                new SofrQuote(Frequency.QUARTERLY, Month.SEPTEMBER, 2019, 97.220),
                new SofrQuote(Frequency.QUARTERLY, Month.DECEMBER, 2019, 97.170),
                new SofrQuote(Frequency.QUARTERLY, Month.MARCH, 2020, 97.160),
                new SofrQuote(Frequency.QUARTERLY, Month.JUNE, 2020, 97.165),
                new SofrQuote(Frequency.QUARTERLY, Month.SEPTEMBER, 2020, 97.175),
        };

        OvernightIndex index = new Sofr();
        index.addFixing(new Date(1, Month.OCTOBER, 2018), 0.0222, false);
        index.addFixing(new Date(2, Month.OCTOBER, 2018), 0.022, false);
        index.addFixing(new Date(3, Month.OCTOBER, 2018), 0.022, false);
        index.addFixing(new Date(4, Month.OCTOBER, 2018), 0.0218, false);
        index.addFixing(new Date(5, Month.OCTOBER, 2018), 0.0216, false);
        index.addFixing(new Date(9, Month.OCTOBER, 2018), 0.0215, false);
        index.addFixing(new Date(10, Month.OCTOBER, 2018), 0.0215, false);
        index.addFixing(new Date(11, Month.OCTOBER, 2018), 0.0217, false);
        index.addFixing(new Date(12, Month.OCTOBER, 2018), 0.0218, false);
        index.addFixing(new Date(15, Month.OCTOBER, 2018), 0.0221, false);
        index.addFixing(new Date(16, Month.OCTOBER, 2018), 0.0218, false);
        index.addFixing(new Date(17, Month.OCTOBER, 2018), 0.0218, false);
        index.addFixing(new Date(18, Month.OCTOBER, 2018), 0.0219, false);
        index.addFixing(new Date(19, Month.OCTOBER, 2018), 0.0219, false);
        index.addFixing(new Date(22, Month.OCTOBER, 2018), 0.0218, false);
        index.addFixing(new Date(23, Month.OCTOBER, 2018), 0.0217, false);
        index.addFixing(new Date(24, Month.OCTOBER, 2018), 0.0218, false);
        index.addFixing(new Date(25, Month.OCTOBER, 2018), 0.0219, false);

        List<RateHelper> helpers = new ArrayList<>();
        for (SofrQuote sofrQuote : sofrQuotes)
            helpers.add(new SofrFutureRateHelper(sofrQuote.price(),
                    sofrQuote.month(), sofrQuote.year(), sofrQuote.freq()));

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(today, helpers,
                new Actual365Fixed(), BootstrapTraits.Discount, new Linear());

        // test curve with one of the futures
        OvernightIndex sofr = new Sofr(new Handle<>(curve, true));
        SimpleQuote convQuote = new SimpleQuote();
        OvernightIndexFuture sf = new OvernightIndexFuture(sofr,
                new Date(20, Month.MARCH, 2019),
                new Date(19, Month.JUNE, 2019),
                new Handle<>(convQuote, true));

        double tolerance = 1.0e-9;
        for (double convAdj : new double[]{0.0, 0.1}) {
            convQuote.setValue(convAdj);
            double expectedPrice = 100.0 * (1 - (0.0256 + convAdj));
            double error = Math.abs(sf.NPV() - expectedPrice);
            if (error > tolerance) {
                boostErrors.add("sample futures:\n"
                        + "\n estimated price: " + String.format("%.8g", sf.NPV())
                        + "\n expected price:  " + String.format("%.8g", expectedPrice)
                        + "\n error:           " + String.format("%.8g", error)
                        + "\n tolerance:       " + String.format("%.8g", tolerance));
            }
        }

        checkBoostErrors();
    }

    @Test
    public void testBootstrapWithJuneteenth() {
        message("Testing bootstrap over SOFR futures when third Wednesday "
                + "falls on Juneteenth...");

        Date today = new Date(27, Month.JUNE, 2024);
        setEvaluationDate(today);

        SofrQuote[] sofrQuotes = {
                new SofrQuote(Frequency.QUARTERLY, Month.JUNE, 2024, 97.220),
                new SofrQuote(Frequency.QUARTERLY, Month.SEPTEMBER, 2024, 97.170),
                new SofrQuote(Frequency.QUARTERLY, Month.DECEMBER, 2024, 97.160),
                new SofrQuote(Frequency.QUARTERLY, Month.MARCH, 2025, 97.165),
                new SofrQuote(Frequency.QUARTERLY, Month.JUNE, 2025, 97.175),
        };

        OvernightIndex index = new Sofr();
        index.addFixing(new Date(18, Month.JUNE, 2024), 0.02, false);
        index.addFixing(new Date(20, Month.JUNE, 2024), 0.02, false);
        index.addFixing(new Date(21, Month.JUNE, 2024), 0.02, false);
        index.addFixing(new Date(24, Month.JUNE, 2024), 0.02, false);
        index.addFixing(new Date(25, Month.JUNE, 2024), 0.02, false);
        index.addFixing(new Date(26, Month.JUNE, 2024), 0.02, false);
        index.addFixing(new Date(27, Month.JUNE, 2024), 0.02, false);

        List<RateHelper> helpers = new ArrayList<>();
        for (SofrQuote sofrQuote : sofrQuotes)
            helpers.add(new SofrFutureRateHelper(sofrQuote.price(),
                    sofrQuote.month(), sofrQuote.year(), sofrQuote.freq()));

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(today, helpers,
                new Actual365Fixed(), BootstrapTraits.Discount, new Linear());

        OvernightIndex sofr = new Sofr(new Handle<>(curve, true));
        OvernightIndexFuture sf = new OvernightIndexFuture(sofr,
                new Date(19, Month.JUNE, 2024),
                new Date(18, Month.SEPTEMBER, 2024));

        double expectedPrice = 97.220;
        double tolerance = 1.0e-9;

        double error = Math.abs(sf.NPV() - expectedPrice);
        if (error > tolerance) {
            boostErrors.add("sample futures:\n"
                    + "\n estimated price: " + String.format("%.8g", sf.NPV())
                    + "\n expected price:  " + String.format("%.8g", expectedPrice)
                    + "\n error:           " + String.format("%.8g", error)
                    + "\n tolerance:       " + String.format("%.8g", tolerance));
        }

        checkBoostErrors();
    }

    @Test
    public void testCompoundedRateWithHolidayMaturity() {
        message("Testing compounded SOFR futures when maturity is a holiday...");

        Date today = new Date(18, Month.JUNE, 2024);
        setEvaluationDate(today);

        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(today, 0.0, new Actual360()), true);
        OvernightIndex sofr = new Sofr(curve);

        double previousFixing = 0.03;
        double todaysFixing = 0.09;
        sofr.addFixing(new Date(17, Month.JUNE, 2024), previousFixing, false);
        sofr.addFixing(today, todaysFixing, false);

        Date valueDate = new Date(17, Month.JUNE, 2024);
        Date maturityDate = new Date(19, Month.JUNE, 2024); // Juneteenth
        OvernightIndexFuture future =
                new OvernightIndexFuture(sofr, valueDate, maturityDate);

        DayCounter dc = sofr.dayCounter();
        double compoundFactor =
                (1.0 + previousFixing * dc.yearFraction(valueDate, today))
                        * (1.0 + todaysFixing
                        * dc.yearFraction(today, maturityDate));
        double expectedRate = (compoundFactor - 1.0)
                / dc.yearFraction(valueDate, maturityDate);
        double expectedPrice = 100.0 * (1.0 - expectedRate);

        checkSmall(future.NPV() - expectedPrice, 1.0e-12);

        checkBoostErrors();
    }

    @Test
    public void testPillarDates() {
        message("Testing pillar date support in SOFR futures helpers...");

        Date today = new Date(15, Month.MARCH, 2024);
        setEvaluationDate(today);

        Handle<Quote> price = new Handle<>(new SimpleQuote(99.0), true);
        OvernightIndex index = new Sofr();

        Date valueDate = new Date(20, Month.MARCH, 2024);
        Date maturityDate = new Date(20, Month.JUNE, 2024);

        // Default pillar (LastRelevantDate)
        OvernightIndexFutureRateHelper h1 =
                new OvernightIndexFutureRateHelper(price, valueDate,
                        maturityDate, index);
        assertEquals(maturityDate.serialNumber(),
                h1.pillarDate().serialNumber());

        // maturity pillar
        Handle<Quote> emptyConvexity = new Handle<>(null, false);
        OvernightIndexFutureRateHelper h2 =
                new OvernightIndexFutureRateHelper(price, valueDate,
                        maturityDate, index, emptyConvexity,
                        RateAveraging.Compound, Pillar.Choice.MaturityDate);
        assertEquals(maturityDate.serialNumber(),
                h2.pillarDate().serialNumber());

        // Custom pillar
        Date custom = new Date(20, Month.APRIL, 2024);
        OvernightIndexFutureRateHelper h3 =
                new OvernightIndexFutureRateHelper(price, valueDate,
                        maturityDate, index, emptyConvexity,
                        RateAveraging.Compound, Pillar.Choice.CustomDate,
                        custom);
        assertEquals(custom.serialNumber(), h3.pillarDate().serialNumber());

        // Invalid custom pillar (after maturity)
        Date badCustom = new Date(20, Month.JULY, 2024);
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> new OvernightIndexFutureRateHelper(price, valueDate,
                        maturityDate, index, emptyConvexity,
                        RateAveraging.Compound, Pillar.Choice.CustomDate,
                        badCustom));
        assertTrue(exception.getMessage()
                .contains("after end of reference period"));

        // SOFR helper custom pillar. Official `{}` for the convexity
        // variant value-initializes its first alternative (Rate 0.0), i.e.
        // a live quote rather than an empty handle.
        Date sofrCustom = new Date(15, Month.JULY, 2024);
        SofrFutureRateHelper sh = new SofrFutureRateHelper(price,
                Month.JUNE, 2024, Frequency.QUARTERLY,
                new Handle<>(new SimpleQuote(0.0), true),
                Pillar.Choice.CustomDate, sofrCustom);
        assertEquals(sofrCustom.serialNumber(),
                sh.pillarDate().serialNumber());

        checkBoostErrors();
    }

    @Test
    public void testOvernightIndexFutureRateHelperNotification() {
        // Official message typo kept verbatim.
        message("Testing that OvernightIndexRateFutureHelper is not notified "
                + "during bootstrap...");
        Date today = new Date(26, Month.OCTOBER, 2018);
        setEvaluationDate(today);

        OvernightIndexFutureRateHelper futHelper =
                new OvernightIndexFutureRateHelper(
                        new Handle<>(new SimpleQuote(97.52), true),
                        new Date(20, Month.MARCH, 2019),
                        new Date(19, Month.JUNE, 2019), new Sofr());
        // The 3-argument constructor is Discount + LogLinear.
        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(today,
                new ArrayList<>(List.of(futHelper)), new Actual360());
        Flag f = new Flag();
        f.registerWith(futHelper);
        curve.nodes(); // force evaluation
        assertFalse(f.isUp());
    }

    @Test
    public void testHelperFuture() {
        message("Testing the future underlying a SOFR futures helper...");

        Date today = new Date(26, Month.OCTOBER, 2018);
        setEvaluationDate(today);

        SofrFutureRateHelper helper = new SofrFutureRateHelper(97.8175,
                Month.OCTOBER, 2018, Frequency.MONTHLY);

        OvernightIndexFuture future = helper.future();
        assertNotNull(future);
        assertEquals(new Date(1, Month.OCTOBER, 2018).serialNumber(),
                future.valueDate().serialNumber());
        assertEquals(new Date(1, Month.NOVEMBER, 2018).serialNumber(),
                future.maturityDate().serialNumber());
        assertEquals(future.valueDate().serialNumber(),
                helper.earliestDate().serialNumber());
        assertEquals(new Sofr().name(), future.overnightIndex().name());
    }

    @Test
    public void testForwardCurveStartingAfterEvaluationDate() {
        message("Testing SOFR futures with a forwarding curve starting after "
                + "the evaluation date...");

        Date today = new Date(18, Month.JUNE, 2024);
        setEvaluationDate(today);

        // the next business day, since June 19th is Juneteenth
        Date curveStart = new Date(20, Month.JUNE, 2024);
        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(curveStart, 0.05, new Actual360()), true);
        OvernightIndex sofr = new Sofr(curve);
        sofr.addFixing(new Date(17, Month.JUNE, 2024), 0.05, false);

        Date valueDate = new Date(17, Month.JUNE, 2024);
        Date maturityDate = new Date(17, Month.JULY, 2024);
        Handle<Quote> emptyConvexity = new Handle<>(null, false);
        OvernightIndexFuture averaged = new OvernightIndexFuture(sofr,
                valueDate, maturityDate, emptyConvexity, RateAveraging.Simple);
        OvernightIndexFuture compounded = new OvernightIndexFuture(sofr,
                valueDate, maturityDate, emptyConvexity,
                RateAveraging.Compound);

        // today's rate is neither fixed nor covered by the curve
        IllegalArgumentException averagedException = assertThrows(
                IllegalArgumentException.class, averaged::NPV);
        assertTrue(averagedException.getMessage()
                .contains("the forwarding term structure starts on"));
        IllegalArgumentException compoundedException = assertThrows(
                IllegalArgumentException.class, compounded::NPV);
        assertTrue(compoundedException.getMessage()
                .contains("the forwarding term structure starts on"));

        // once it is fixed, the curve covers the rest of the period
        sofr.addFixing(today, 0.05, false);
        assertDoesNotThrow(averaged::NPV);
        assertDoesNotThrow(compounded::NPV);
    }

    /** Official test utility {@code Flag}. */
    private static final class Flag implements Observer {
        private boolean up_ = false;
        private final Set<Observable> observables_ = new HashSet<>();

        public boolean isUp() {
            return up_;
        }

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

        @Override
        public void update() {
            up_ = true;
        }
    }
}
