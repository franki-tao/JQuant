package termstructures;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.EuriborSwapIsdaFixA;
import jquant.indexes.IndexManager;
import jquant.indexes.SwapIndex;
import jquant.instruments.MakeSwaption;
import jquant.instruments.Swaption;
import jquant.instruments.VanillaSwap;
import jquant.math.MathUtils;
import jquant.math.Matrix;
import jquant.pricingengines.swaption.BlackSwaptionEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.SmileSection;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.FlatSmileSection;
import jquant.termstructures.volatility.swaption.ConstantSwaptionVolatility;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityDiscrete;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityMatrix;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.MathUtils.QL_MAX_REAL;
import static jquant.math.MathUtils.QL_MIN_REAL;
import static jquant.termstructures.volatility.Sarb.VolatilityType.ShiftedLognormal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Swaption-volatility matrix tests.
 *
 * <h2>Official BOOST ports</h2>
 * The following methods are direct ports of official
 * {@code test-suite/swaptionvolatilitymatrix.cpp}:
 * <ul>
 *   <li>{@link #testSwaptionVolMatrixObservability()} — official
 *       {@code testSwaptionVolMatrixObservability};</li>
 *   <li>{@link #testSwaptionVolMatrixCoherence()} — official
 *       {@code testSwaptionVolMatrixCoherence}.</li>
 * </ul>
 * They use the official {@code swaptionvolstructuresutilities.hpp} market
 * conventions ({@code TARGET}, {@code ModifiedFollowing},
 * {@code Actual365Fixed}) and the 6x4 ATM volatility matrix. Note the
 * official quirk that the two "fixed market data" matrices are still built
 * from the {@code volsHandle} constructor; this is transcribed unchanged.
 *
 * <h2>Engineering tests (not official BOOST ports)</h2>
 * They cover the swaption-volatility infrastructure needed by the official
 * {@code cms.cpp} ATM fixture:
 * <ul>
 *   <li>{@link SwaptionVolatilityMatrix} built with the exact official ATM
 *       option/swap tenors and 6x4 matrix, interpolating to the matrix entry
 *       at each node;</li>
 *   <li>{@link ConstantSwaptionVolatility} returning a flat smile section
 *       with the constant volatility for every strike;</li>
 *   <li>quote changes and relinks being visible through the handle-based
 *       matrix constructor.</li>
 * </ul>
 *
 * <p>The engineering dates, tenors and matrix entries are copied verbatim
 * from official {@code test-suite/cms.cpp} CommonVars. The evaluation date is
 * {@code TARGET.adjust(today)} as official, not a fixed historical date.
 */
public class SwaptionVolatilityMatrixTest {

    private static final Calendar CALENDAR = new Target();
    private static final BusinessDayConvention BDC =
            BusinessDayConvention.FOLLOWING;
    private static final DayCounter DC = new Actual365Fixed();
    // Official cms.cpp CommonVars uses Date::todaysDate(), not Date().
    // Java Date() is the empty serial-0 date.

    /** Official cms.cpp ATM option tenors. */
    private static final List<Period> ATM_OPTION_TENORS = List.of(
            new Period(1, TimeUnit.MONTHS),
            new Period(6, TimeUnit.MONTHS),
            new Period(1, TimeUnit.YEARS),
            new Period(5, TimeUnit.YEARS),
            new Period(10, TimeUnit.YEARS),
            new Period(30, TimeUnit.YEARS));

    /** Official cms.cpp ATM swap tenors. */
    private static final List<Period> ATM_SWAP_TENORS = List.of(
            new Period(1, TimeUnit.YEARS),
            new Period(5, TimeUnit.YEARS),
            new Period(10, TimeUnit.YEARS),
            new Period(30, TimeUnit.YEARS));

    /** Official cms.cpp ATM volatilities: rows options, columns swaps. */
    private static final double[][] ATM_VOLATILITIES = {
            {0.1300, 0.1560, 0.1390, 0.1220},
            {0.1440, 0.1580, 0.1460, 0.1260},
            {0.1600, 0.1590, 0.1470, 0.1290},
            {0.1640, 0.1470, 0.1370, 0.1220},
            {0.1400, 0.1300, 0.1250, 0.1100},
            {0.1130, 0.1090, 0.1070, 0.0930}
    };

    private SavedSettings savedSettings;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
        // Official cms.cpp CommonVars.
        Settings.instance.evaluationDate().equal(CALENDAR.adjust(Date.todaysDate()));
    }

    @AfterEach
    void restoreSettings() {
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    private static Matrix atmMatrix() {
        return new Matrix(ATM_VOLATILITIES);
    }

    private static SwaptionVolatilityMatrix atmStructure() {
        return new SwaptionVolatilityMatrix(CALENDAR, BDC, ATM_OPTION_TENORS,
                ATM_SWAP_TENORS, atmMatrix(), DC);
    }

    @Test
    public void atmMatrixInterpolatesAtEveryNode() {
        SwaptionVolatilityMatrix matrix = atmStructure();

        List<Date> optionDates = matrix.optionDates();
        double[] swapLengths = matrix.swapLengths();
        assertEquals(ATM_OPTION_TENORS.size(), optionDates.size());
        assertEquals(ATM_SWAP_TENORS.size(), swapLengths.length);

        // Option dates are the official calendar-advanced tenors; swap
        // lengths are the tenors in years.
        for (int i = 0; i < ATM_OPTION_TENORS.size(); ++i) {
            Date expected = CALENDAR.advance(matrix.referenceDate(),
                    ATM_OPTION_TENORS.get(i), BDC, false);
            assertTrue(TimeUtils.equals(expected, optionDates.get(i)),
                    "option date " + i + ": expected " + expected
                            + ", got " + optionDates.get(i));
        }
        for (int j = 0; j < ATM_SWAP_TENORS.size(); ++j)
            assertEquals(ATM_SWAP_TENORS.get(j).length(), swapLengths[j],
                    0.0);

        for (int i = 0; i < ATM_VOLATILITIES.length; ++i) {
            Date optionDate = optionDates.get(i);
            double optionTime = matrix.timeFromReference(optionDate);
            for (int j = 0; j < ATM_VOLATILITIES[i].length; ++j) {
                double expected = ATM_VOLATILITIES[i][j];

                // Date + swap length (the pre-existing path).
                assertEquals(expected, matrix.volatility(optionDate,
                        swapLengths[j], 0.05, true), 1.0e-14,
                        "date/swap-length node (" + i + "," + j + ")");

                // Date + swap tenor (the new CMS path).
                assertEquals(expected, matrix.volatility(optionDate,
                        ATM_SWAP_TENORS.get(j), 0.05, true), 1.0e-14,
                        "date/swap-tenor node (" + i + "," + j + ")");

                // Black variance derives from the same volatility.
                assertEquals(expected * expected * optionTime,
                        matrix.blackVariance(optionDate,
                                ATM_SWAP_TENORS.get(j), 0.05, true),
                        1.0e-14,
                        "black variance node (" + i + "," + j + ")");
            }
        }
    }

    @Test
    public void atmMatrixSmileSectionIsFlatAtInterpolatedAtmVol() {
        SwaptionVolatilityMatrix matrix = atmStructure();
        Date optionDate = matrix.optionDates().get(1);
        Period swapTenor = ATM_SWAP_TENORS.get(2);

        double atmVol = matrix.volatility(optionDate, swapTenor, 0.05, true);
        SmileSection smile = matrix.smileSection(optionDate, swapTenor, true);

        assertInstanceOf(FlatSmileSection.class, smile);
        assertEquals(atmVol, smile.volatility(0.01), 1.0e-14);
        assertEquals(atmVol, smile.volatility(0.10), 1.0e-14);
        assertTrue(Double.isNaN(smile.atmLevel()),
                "matrix smile section uses the official null ATM level");
        assertEquals(QL_MIN_REAL, smile.minStrike(), 0.0);
        assertEquals(QL_MAX_REAL, smile.maxStrike(), 0.0);
    }

    @Test
    public void constantSwaptionVolatilitySmileSectionIsFlat() {
        ConstantSwaptionVolatility vol = new ConstantSwaptionVolatility(
                0, CALENDAR, BDC, 0.20, DC, ShiftedLognormal, 0.0);

        Date optionDate = CALENDAR.advance(
                Settings.instance.evaluationDate().Date(),
                new Period(1, TimeUnit.YEARS), BDC, false);

        SmileSection byDate = vol.smileSection(
                optionDate, new Period(5, TimeUnit.YEARS));
        assertInstanceOf(FlatSmileSection.class, byDate);
        assertEquals(0.20, byDate.volatility(0.01), 1.0e-15);
        assertEquals(0.20, byDate.volatility(0.10), 1.0e-15);
        assertTrue(Double.isNaN(byDate.atmLevel()));
        assertEquals(QL_MIN_REAL, byDate.minStrike(), 0.0);
        assertEquals(QL_MAX_REAL, byDate.maxStrike(), 0.0);

        SmileSection byTime = vol.smileSection(1.0, 5.0);
        assertInstanceOf(FlatSmileSection.class, byTime);
        assertEquals(0.20, byTime.volatility(0.01), 1.0e-15);
        assertEquals(0.20, byTime.volatility(0.10), 1.0e-15);
    }

    @Test
    public void handleMatrixSeesQuoteChangesAndRelinks() {
        List<List<Handle<Quote>>> handles = new ArrayList<>();
        for (double[] row : ATM_VOLATILITIES) {
            List<Handle<Quote>> handleRow = new ArrayList<>();
            for (double value : row)
                handleRow.add(new Handle<>(new SimpleQuote(value), true));
            handles.add(handleRow);
        }

        SwaptionVolatilityMatrix matrix = new SwaptionVolatilityMatrix(
                CALENDAR, BDC, ATM_OPTION_TENORS, ATM_SWAP_TENORS, handles, DC);

        Date optionDate = matrix.optionDates().get(3);
        Period swapTenor = ATM_SWAP_TENORS.get(1);
        assertEquals(ATM_VOLATILITIES[3][1],
                matrix.volatility(optionDate, swapTenor, 0.05, true), 1.0e-14);

        // A quote change through the registered Link must be visible.
        SimpleQuote changed = (SimpleQuote) handles.get(3).get(1)
                .currentLink();
        changed.setValue(0.9876);
        assertEquals(0.9876,
                matrix.volatility(optionDate, swapTenor, 0.05, true), 1.0e-14);
        // Other nodes are unaffected.
        assertEquals(ATM_VOLATILITIES[0][1],
                matrix.volatility(matrix.optionDates().get(0),
                        swapTenor, 0.05, true), 1.0e-14);

        // A relink of a RelinkableHandle must also be visible.
        RelinkableHandle<Quote> relinkable = new RelinkableHandle<>(
                new SimpleQuote(0.4321), true);
        handles.get(2).set(2, relinkable);
        SwaptionVolatilityMatrix relinked = new SwaptionVolatilityMatrix(
                CALENDAR, BDC, ATM_OPTION_TENORS, ATM_SWAP_TENORS, handles, DC);
        Date relinkedDate = relinked.optionDates().get(2);
        Period relinkedTenor = ATM_SWAP_TENORS.get(2);
        assertEquals(0.4321, relinked.volatility(relinkedDate,
                relinkedTenor, 0.05, true), 1.0e-14);

        relinkable.linkTo(new SimpleQuote(0.5678), true);
        assertEquals(0.5678, relinked.volatility(relinkedDate,
                relinkedTenor, 0.05, true), 1.0e-14);
    }

    // ---------------------------------------------------------------------
    // Official BOOST ports: test-suite/swaptionvolatilitymatrix.cpp
    // ---------------------------------------------------------------------

    @Test
    public void testSwaptionVolMatrixObservability() {
        System.out.println(
                "Testing swaption volatility matrix observability...");

        OfficialCommonVars vars = new OfficialCommonVars();
        List<String> errors = new ArrayList<>();

        // floating reference date, floating market data
        String description = "floating reference date, floating market data";
        vars.makeObservabilityTest(description,
                vars.floatingReferenceDateMatrix(), true, true, errors);

        // fixed reference date, floating market data
        description = "fixed reference date, floating market data";
        vars.makeObservabilityTest(description,
                vars.fixedReferenceDateMatrix(), true, false, errors);

        // floating reference date, fixed market data
        description = "floating reference date, fixed market data";
        vars.makeObservabilityTest(description,
                vars.floatingReferenceDateMatrix(), false, true, errors);

        // fixed reference date, fixed market data
        description = "fixed reference date, fixed market data";
        vars.makeObservabilityTest(description,
                vars.fixedReferenceDateMatrix(), false, false, errors);

        assertTrue(errors.isEmpty(), String.join("\n", errors));

        // fixed reference date and fixed market data, option dates
        //SwaptionVolatilityMatrix(const Date& referenceDate,
        //                         const std::vector<Date>& exerciseDates,
        //                         const std::vector<Period>& swapTenors,
        //                         const Matrix& volatilities,
        //                         const DayCounter& dayCounter);
    }

    @Test
    public void testSwaptionVolMatrixCoherence() {
        System.out.println("Testing swaption volatility matrix...");

        OfficialCommonVars vars = new OfficialCommonVars();

        // floating reference date, floating market data
        String description = "floating reference date, floating market data";
        vars.makeCoherenceTest(description,
                vars.floatingReferenceDateMatrix());

        // fixed reference date, floating market data
        description = "fixed reference date, floating market data";
        vars.makeCoherenceTest(description, vars.fixedReferenceDateMatrix());

        // floating reference date, fixed market data
        description = "floating reference date, fixed market data";
        vars.makeCoherenceTest(description,
                vars.floatingReferenceDateMatrix());

        // fixed reference date, fixed market data
        description = "fixed reference date, fixed market data";
        vars.makeCoherenceTest(description, vars.fixedReferenceDateMatrix());
    }

    /**
     * Official {@code test-suite/swaptionvolstructuresutilities.hpp}
     * {@code SwaptionMarketConventions}.
     */
    private static final class SwaptionMarketConventions {
        private final Calendar calendar;
        private final BusinessDayConvention optionBdc;
        private final DayCounter dayCounter;

        SwaptionMarketConventions() {
            calendar = new Target();
            optionBdc = BusinessDayConvention.MODIFIED_FOLLOWING;
            dayCounter = new Actual365Fixed();
        }
    }

    /**
     * Official {@code test-suite/swaptionvolstructuresutilities.hpp}
     * {@code AtmVolatility}.
     */
    private static final class AtmVolatility {
        private final List<Period> options;
        private final List<Period> swaps;
        private final double[][] vols;
        private final List<List<Handle<Quote>>> volsHandle;

        AtmVolatility() {
            options = List.of(
                    new Period(1, TimeUnit.MONTHS),
                    new Period(6, TimeUnit.MONTHS),
                    new Period(1, TimeUnit.YEARS),
                    new Period(5, TimeUnit.YEARS),
                    new Period(10, TimeUnit.YEARS),
                    new Period(30, TimeUnit.YEARS));
            swaps = List.of(
                    new Period(1, TimeUnit.YEARS),
                    new Period(5, TimeUnit.YEARS),
                    new Period(10, TimeUnit.YEARS),
                    new Period(30, TimeUnit.YEARS));
            vols = new double[][]{
                    {0.1300, 0.1560, 0.1390, 0.1220},
                    {0.1440, 0.1580, 0.1460, 0.1260},
                    {0.1600, 0.1590, 0.1470, 0.1290},
                    {0.1640, 0.1470, 0.1370, 0.1220},
                    {0.1400, 0.1300, 0.1250, 0.1100},
                    {0.1130, 0.1090, 0.1070, 0.0930}
            };
            volsHandle = new ArrayList<>(options.size());
            for (int i = 0; i < options.size(); ++i) {
                List<Handle<Quote>> row = new ArrayList<>(swaps.size());
                for (int j = 0; j < swaps.size(); ++j)
                    // every handle must be reassigned, as the ones created by
                    // default are all linked together.
                    row.add(new Handle<>(new SimpleQuote(vols[i][j]), true));
                volsHandle.add(row);
            }
        }
    }

    /**
     * Official {@code CommonVars} for the two swaption-volatility-matrix
     * cases. As official, the evaluation date is
     * {@code TARGET.adjust(today)} and the curve is a flat 5% curve.
     */
    private static final class OfficialCommonVars {
        private final SwaptionMarketConventions conventions =
                new SwaptionMarketConventions();
        private final AtmVolatility atm = new AtmVolatility();
        private final RelinkableHandle<YieldTermStructure> termStructure =
                new RelinkableHandle<>();

        OfficialCommonVars() {
            Settings.instance.evaluationDate().equal(
                    conventions.calendar.adjust(Date.todaysDate()));
            // Official also builds and stores atmVolMatrix here; neither of
            // these two cases uses it.
            termStructure.linkTo(new FlatForward(0, conventions.calendar,
                    0.05, new Actual365Fixed()), true);
        }

        private SwaptionVolatilityMatrix floatingReferenceDateMatrix() {
            return new SwaptionVolatilityMatrix(conventions.calendar,
                    conventions.optionBdc, atm.options, atm.swaps,
                    atm.volsHandle, conventions.dayCounter);
        }

        private SwaptionVolatilityMatrix fixedReferenceDateMatrix() {
            return new SwaptionVolatilityMatrix(
                    Settings.instance.evaluationDate().Date().copy(),
                    conventions.calendar, conventions.optionBdc,
                    atm.options, atm.swaps, atm.volsHandle,
                    conventions.dayCounter);
        }

        /** Official {@code makeObservabilityTest}. */
        private void makeObservabilityTest(String description,
                                           SwaptionVolatilityStructure vol,
                                           boolean mktDataFloating,
                                           boolean referenceDateFloating,
                                           List<String> errors) {
            double dummyStrike = 0.02;
            Date referenceDate =
                    Settings.instance.evaluationDate().Date().copy();
            Period optionTenor = atm.options.get(0);
            Period swapTenor = atm.swaps.get(0);
            Date optionDate = referenceDate.add(optionTenor);
            double initialVol = vol.volatility(optionDate, swapTenor,
                    dummyStrike, false);
            // testing evaluation date change ...
            double newVol;
            try {
                Settings.instance.evaluationDate().equal(
                        referenceDate.substract(new Period(1, TimeUnit.YEARS)));
                newVol = vol.volatility(optionDate, swapTenor,
                        dummyStrike, false);
            } finally {
                Settings.instance.evaluationDate().equal(referenceDate);
            }
            if (referenceDateFloating && (initialVol == newVol))
                errors.add(description
                        + " the volatility should change when the reference date is changed !");
            if (!referenceDateFloating && (initialVol != newVol))
                errors.add(description
                        + " the volatility should not change when the reference date is changed !");

            // test market data change...
            if (mktDataFloating) {
                Handle<Quote> handle = atm.volsHandle.get(0).get(0);
                double initialVolatility = handle.currentLink().value();
                double changedVol;
                try {
                    ((SimpleQuote) handle.currentLink()).setValue(10.0);
                    changedVol = vol.volatility(optionDate, swapTenor,
                            dummyStrike, false);
                } finally {
                    ((SimpleQuote) handle.currentLink())
                            .setValue(initialVolatility);
                }
                if (initialVol == changedVol)
                    errors.add(description
                            + " the volatility should change when the market data is changed !");
            }
        }

        /** Official {@code makeCoherenceTest}. */
        private void makeCoherenceTest(String description,
                                       SwaptionVolatilityDiscrete vol) {
            for (int i = 0; i < atm.options.size(); ++i) {
                Period optionTenor = atm.options.get(i);
                Date optionDate = vol.optionDateFromTenor(optionTenor);
                if (!TimeUtils.equals(optionDate, vol.optionDates().get(i)))
                    fail("optionDateFromTenor failure for " + description + ":"
                            + "\n       option tenor: " + optionTenor
                            + "\nactual option date : " + optionDate
                            + "\n  exp. option date : "
                            + vol.optionDates().get(i));
                double optionTime = vol.timeFromReference(optionDate);
                if (!MathUtils.close(optionTime, vol.optionTimes()[i]))
                    fail("timeFromReference failure for " + description + ":"
                            + "\n       option tenor: " + optionTenor
                            + "\n       option date : " + optionDate
                            + "\nactual option time : " + optionTime
                            + "\n  exp. option time : "
                            + vol.optionTimes()[i]);
            }

            BlackSwaptionEngine engine = BlackSwaptionEngine.withVolatility(
                    termStructure,
                    new Handle<SwaptionVolatilityStructure>(vol, true));

            for (int j = 0; j < atm.swaps.size(); ++j) {
                Period swapTenor = atm.swaps.get(j);
                double swapLength = vol.swapLength(swapTenor);
                if (!MathUtils.close(swapLength, TimeUtils.years(swapTenor)))
                    fail("convertSwapTenor failure for " + description + ":"
                            + "\n        swap tenor : " + swapTenor
                            + "\n actual swap length: " + swapLength
                            + "\n   exp. swap length: "
                            + TimeUtils.years(swapTenor));

                SwapIndex swapIndex =
                        new EuriborSwapIsdaFixA(swapTenor, termStructure);

                for (int i = 0; i < atm.options.size(); ++i) {
                    Period optionTenor = atm.options.get(i);
                    double expVol = atm.vols[i][j];
                    double tolerance = 1.0e-16;
                    double actVol = vol.volatility(optionTenor, swapTenor,
                            0.05, true);
                    double error = Math.abs(expVol - actVol);
                    if (error > tolerance)
                        fail("recovery of atm vols failed for "
                                + description + ":"
                                + "\noption tenor = " + optionTenor
                                + "\n swap length = " + swapTenor
                                + "\nexpected vol = " + expVol
                                + "\n  actual vol = " + actVol
                                + "\n       error = " + error
                                + "\n   tolerance = " + tolerance);

                    Date optionDate = vol.optionDateFromTenor(optionTenor);
                    actVol = vol.volatility(optionDate, swapTenor,
                            0.05, true);
                    error = Math.abs(expVol - actVol);
                    if (error > tolerance)
                        fail("recovery of atm vols failed for "
                                + description + ":"
                                + "\noption tenor: " + optionTenor
                                + "\noption date : " + optionDate
                                + "\n  swap tenor: " + swapTenor
                                + "\n   exp. vol: " + expVol
                                + "\n actual vol: " + actVol
                                + "\n      error: " + error
                                + "\n  tolerance: " + tolerance);

                    double optionTime = vol.timeFromReference(optionDate);
                    actVol = vol.volatility(optionTime, swapLength,
                            0.05, true);
                    error = Math.abs(expVol - actVol);
                    if (error > tolerance)
                        fail("recovery of atm vols failed for "
                                + description + ":"
                                + "\noption tenor: " + optionTenor
                                + "\noption time : " + optionTime
                                + "\n  swap tenor: " + swapTenor
                                + "\n swap length: " + swapLength
                                + "\n    exp. vol: " + expVol
                                + "\n  actual vol: " + actVol
                                + "\n       error: " + error
                                + "\n   tolerance: " + tolerance);

                    // ATM swaption
                    Swaption swaption = new MakeSwaption(swapIndex,
                            optionTenor)
                            .withPricingEngine(engine)
                            .makeSwaption();

                    Date exerciseDate = swaption.exercise().dates().get(0);
                    if (!TimeUtils.equals(exerciseDate,
                            vol.optionDates().get(i)))
                        fail("\noptionDateFromTenor mismatch for "
                                + description + ":"
                                + "\n      option tenor: " + optionTenor
                                + "\nactual option date: " + exerciseDate
                                + "\n  exp. option date: "
                                + vol.optionDates().get(i));

                    VanillaSwap swap = (VanillaSwap) swaption.underlying();
                    Date start = swap.startDate();
                    Date end = swap.maturityDate();
                    double swapLength2 = vol.swapLength(start, end);
                    if (!MathUtils.close(swapLength2, swapLength))
                        fail("\nswapLength failure for " + description + ":"
                                + "\n   exp. swap length: " + swapLength
                                + "\n actual swap length: " + swapLength2
                                + "\n        swap tenor : " + swapTenor
                                + "\n  swap index tenor : "
                                + swapIndex.tenor()
                                + "\n        option date: " + exerciseDate
                                + "\n         start date: " + start
                                + "\n      maturity date: " + end);

                    double npv = swaption.NPV();
                    actVol = swaption.impliedVolatility(npv, termStructure,
                            expVol * 0.98, 1e-6, 100, 10.0e-7, 4.0,
                            ShiftedLognormal, 0.0, Swaption.PriceType.Spot);
                    error = Math.abs(expVol - actVol);
                    double tolerance2 = 0.000001;
                    if (error > tolerance2)
                        fail("recovery of atm vols through BlackSwaptionEngine failed for "
                                + description + ":"
                                + "\noption tenor: " + optionTenor
                                + "\noption time : " + optionTime
                                + "\n  swap tenor: " + swapTenor
                                + "\n swap length: " + swapLength
                                + "\n   exp. vol: " + expVol
                                + "\n actual vol: " + actVol
                                + "\n      error: " + error
                                + "\n  tolerance: " + tolerance2);
                }
            }
        }
    }
}
