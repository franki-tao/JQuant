package indexes;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.Currencies;
import jquant.indexes.EquityIndex;
import jquant.indexes.IndexManager;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Month;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official BOOST ports of {@code test-suite/equityindex.cpp}
 * (suite {@code EquityIndexTests}):
 * <ul>
 *   <li>{@link #testTodaysFixing()};</li>
 *   <li>{@link #testTodaysFixingWithSpotAsProxy()};</li>
 *   <li>{@link #testFixingForecast()};</li>
 *   <li>{@link #testFixingForecastWithoutDividend()};</li>
 *   <li>{@link #testFixingForecastWithoutSpot()};</li>
 *   <li>{@link #testFixingForecastWithoutSpotAndHistoricalFixing()};</li>
 *   <li>{@link #testSpotChange()};</li>
 *   <li>{@link #testErrorWhenInvalidFixingDate()};</li>
 *   <li>{@link #testErrorWhenFixingMissing()};</li>
 *   <li>{@link #testErrorWhenInterestHandleMissing()};</li>
 *   <li>{@link #testFixingObservability()};</li>
 *   <li>{@link #testNoErrorIfTodayIsNotBusinessDay()}.</li>
 * </ul>
 *
 * <p>Official dates, fixings and the {@code 1.0e-8} absolute tolerance are
 * transcribed unchanged.
 *
 * <p>Quirks kept:
 * <ul>
 *   <li>{@code testNoErrorIfTodayIsNotBusinessDay} creates a clone of the
 *       index but calls {@code fixing} on the original {@code vars.equityIndex}
 *       (the clone is unused); the same call is ported here.</li>
 *   <li>JQuant's {@link Date#toString()} is {@code MM/dd/yyyy}, whereas
 *       official {@code operator<<} prints e.g. {@code January 1st, 2023}.
 *       The error assertions therefore match the official message prefix and
 *       the project-formatted date.</li>
 * </ul>
 */
public class EquityIndexTest {

    private SavedSettings savedSettings;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
    }

    @AfterEach
    void restoreSettings() {
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    private static YieldTermStructure flatRate(double rate,
                                               DayCounter dayCounter) {
        return new FlatForward(0, new NullCalendar(), rate, dayCounter);
    }

    private static final class CommonVars {

        Date today;
        Calendar calendar;
        DayCounter dayCount;

        EquityIndex equityIndex;
        final RelinkableHandle<YieldTermStructure> interestHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<YieldTermStructure> dividendHandle =
                new RelinkableHandle<>();
        SimpleQuote spot;
        final RelinkableHandle<Quote> spotHandle =
                new RelinkableHandle<>();

        CommonVars(boolean addTodaysFixing) {
            calendar = new Target();
            dayCount = new Actual365Fixed();

            equityIndex = new EquityIndex("eqIndex", calendar, Currencies.eur(),
                    interestHandle, dividendHandle, spotHandle);

            today = calendar.adjust(new Date(27, Month.JANUARY, 2023));

            if (addTodaysFixing)
                equityIndex.addFixing(today, 8690.0, false);

            Settings.instance.evaluationDate().equal(today);

            interestHandle.linkTo(flatRate(0.03, dayCount), true);
            dividendHandle.linkTo(flatRate(0.01, dayCount), true);

            spot = new SimpleQuote(8700.0);
            spotHandle.linkTo(spot, true);
        }
    }

    @Test
    public void testTodaysFixing() {
        CommonVars vars = new CommonVars(true);
        final double tolerance = 1.0e-8;

        final double historicalIndex = 8690.0;
        double todaysFixing = vars.equityIndex.fixing(vars.today, false);
        assertEquals(historicalIndex, todaysFixing, tolerance,
                "today's fixing should be equal to historical index");

        final double spot = 8700.0;
        double forecastedFixing = vars.equityIndex.fixing(vars.today, true);
        assertEquals(spot, forecastedFixing, tolerance,
                "today's fixing forecast should be equal to spot");
    }

    @Test
    public void testTodaysFixingWithSpotAsProxy() {
        CommonVars vars = new CommonVars(false);
        final double tolerance = 1.0e-8;

        final double spot = 8700.0;
        double fixing = vars.equityIndex.fixing(vars.today, false);
        assertEquals(spot, fixing, tolerance,
                "today's fixing should be equal to spot when historical index not added");
    }

    @Test
    public void testFixingForecast() {
        CommonVars vars = new CommonVars(true);
        final double tolerance = 1.0e-8;

        Date forecastedDate = new Date(20, Month.MAY, 2030);

        double forecast = vars.equityIndex.fixing(forecastedDate, false);
        double expectedForecast = vars.spotHandle.currentLink().value()
                * vars.dividendHandle.currentLink().discount(forecastedDate)
                / vars.interestHandle.currentLink().discount(forecastedDate);

        assertEquals(expectedForecast, forecast, tolerance,
                "could not replicate index forecast");
    }

    @Test
    public void testFixingForecastWithoutDividend() {
        CommonVars vars = new CommonVars(true);
        final double tolerance = 1.0e-8;

        Date forecastedDate = new Date(20, Month.MAY, 2030);

        EquityIndex equityIndexExDiv = vars.equityIndex.clone(
                vars.interestHandle, new Handle<>(null, false), vars.spotHandle);

        double forecast = equityIndexExDiv.fixing(forecastedDate, false);
        double expectedForecast = vars.spotHandle.currentLink().value()
                / vars.interestHandle.currentLink().discount(forecastedDate);

        assertEquals(expectedForecast, forecast, tolerance,
                "could not replicate index forecast without dividend");
    }

    @Test
    public void testFixingForecastWithoutSpot() {
        CommonVars vars = new CommonVars(true);
        final double tolerance = 1.0e-8;

        Date forecastedDate = new Date(20, Month.MAY, 2030);

        EquityIndex equityIndexExSpot = vars.equityIndex.clone(
                vars.interestHandle, vars.dividendHandle,
                new Handle<>(null, false));

        double forecast = equityIndexExSpot.fixing(forecastedDate, false);
        double expectedForecast = equityIndexExSpot.pastFixing(vars.today)
                * vars.dividendHandle.currentLink().discount(forecastedDate)
                / vars.interestHandle.currentLink().discount(forecastedDate);

        assertEquals(expectedForecast, forecast, tolerance,
                "could not replicate index forecast without spot handle");
    }

    @Test
    public void testFixingForecastWithoutSpotAndHistoricalFixing() {
        CommonVars vars = new CommonVars(false);

        Date forecastedDate = new Date(20, Month.MAY, 2030);

        EquityIndex equityIndexExSpot = vars.equityIndex.clone(
                vars.interestHandle, vars.dividendHandle,
                new Handle<>(null, false));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> equityIndexExSpot.fixing(forecastedDate, false));
        assertTrue(error.getMessage().contains(
                        "Cannot forecast equity index, missing both spot and historical index"),
                "unexpected error message: " + error.getMessage());
    }

    @Test
    public void testSpotChange() {
        CommonVars vars = new CommonVars(true);
        final double tolerance = 1.0e-8;

        SimpleQuote newSpot = new SimpleQuote(9000.0);
        vars.spotHandle.linkTo(newSpot, true);
        assertEquals(newSpot.value(),
                vars.equityIndex.spot().currentLink().value(), tolerance,
                "could not re-link spot quote to new value");

        vars.spotHandle.linkTo(vars.spot, true);
        assertEquals(vars.spot.value(),
                vars.equityIndex.spot().currentLink().value(), tolerance,
                "could not re-link spot quote back to old value");
    }

    @Test
    public void testErrorWhenInvalidFixingDate() {
        CommonVars vars = new CommonVars(true);

        Date invalidDate = new Date(1, Month.JANUARY, 2023);
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> vars.equityIndex.fixing(invalidDate, false));
        assertTrue(error.getMessage().contains("Fixing date"),
                "unexpected error message: " + error.getMessage());
        assertTrue(error.getMessage().contains(invalidDate.toString()),
                "unexpected error message: " + error.getMessage());
        assertTrue(error.getMessage().contains("is not valid"),
                "unexpected error message: " + error.getMessage());
    }

    @Test
    public void testErrorWhenFixingMissing() {
        CommonVars vars = new CommonVars(true);

        Date missingDate = new Date(2, Month.JANUARY, 2023);
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> vars.equityIndex.fixing(missingDate, false));
        assertTrue(error.getMessage().contains("Missing eqIndex fixing for"),
                "unexpected error message: " + error.getMessage());
        assertTrue(error.getMessage().contains(missingDate.toString()),
                "unexpected error message: " + error.getMessage());
    }

    @Test
    public void testErrorWhenInterestHandleMissing() {
        CommonVars vars = new CommonVars(true);

        Date forecastedDate = new Date(20, Month.MAY, 2030);

        EquityIndex equityIndexExDiv = vars.equityIndex.clone(
                new Handle<>(null, false), new Handle<>(null, false),
                new Handle<>(null, false));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> equityIndexExDiv.fixing(forecastedDate, false));
        assertTrue(error.getMessage().contains(
                        "null interest rate term structure set to this instance of eqIndex"),
                "unexpected error message: " + error.getMessage());
    }

    @Test
    public void testFixingObservability() {
        CommonVars vars = new CommonVars(true);

        EquityIndex i1 = new EquityIndex("observableEquityIndex",
                vars.calendar, Currencies.eur());

        Flag flag = new Flag();
        flag.registerWith(i1);
        try {
            flag.lower();

            EquityIndex i2 = new EquityIndex("observableEquityIndex",
                    vars.calendar, Currencies.eur());

            i2.addFixing(vars.today, 100.0, false);
            assertTrue(flag.isUp(),
                    "Observer was not notified of added equity index fixing");
        } finally {
            flag.unregisterWithAll();
        }
    }

    @Test
    public void testNoErrorIfTodayIsNotBusinessDay() {
        CommonVars vars = new CommonVars(true);

        Date today = new Date(28, Month.JANUARY, 2023);
        Date forecastedDate = new Date(20, Month.MAY, 2030);

        Settings.instance.evaluationDate().equal(today);

        // Official quirk: the clone is created but the fixing is requested
        // from the original index.
        EquityIndex equityIndex = vars.equityIndex.clone(
                vars.interestHandle, vars.dividendHandle,
                new Handle<>(null, false));

        assertDoesNotThrow(
                () -> vars.equityIndex.fixing(forecastedDate, false));
    }

    /** Official {@code Flag} observer. */
    private static final class Flag implements Observer {
        private final Set<Observable> registered = new HashSet<>();
        private boolean up;

        void lower() {
            up = false;
        }

        boolean isUp() {
            return up;
        }

        @Override
        public void registerWith(Observable observable) {
            if (observable == null)
                return;
            observable.registerObserver(this);
            registered.add(observable);
        }

        @Override
        public void unregisterWith(Observable o) {
            if (o != null) {
                o.unregisterObserver(this);
                registered.remove(o);
            }
        }

        @Override
        public void unregisterWithAll() {
            for (Observable o : registered)
                o.unregisterObserver(this);
            registered.clear();
        }

        @Override
        public void update() {
            up = true;
        }
    }
}
