package cashflows;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.EquityCashFlow;
import jquant.cashflows.EquityQuantoCashFlowPricer;
import jquant.indexes.Currencies;
import jquant.indexes.EquityIndex;
import jquant.indexes.IndexManager;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.equityfx.BlackConstantVol;
import jquant.termstructures.volatility.equityfx.BlackVolTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static jquant.Compounding.Continuous;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official BOOST ports of {@code test-suite/equitycashflow.cpp}
 * (suite {@code EquityCashFlowTests}):
 * <ul>
 *   <li>{@link #testSimpleEquityCashFlow()};</li>
 *   <li>{@link #testQuantoCorrection()};</li>
 *   <li>{@link #testErrorWhenBaseDateAfterFixingDate()};</li>
 *   <li>{@link #testErrorWhenQuantoCurveHandleIsEmpty()};</li>
 *   <li>{@link #testErrorWhenEquityVolHandleIsEmpty()};</li>
 *   <li>{@link #testErrorWhenFXVolHandleIsEmpty()};</li>
 *   <li>{@link #testErrorWhenCorrelationHandleIsEmpty()};</li>
 *   <li>{@link #testErrorWhenInconsistentMarketDataReferenceDate()}.</li>
 * </ul>
 *
 * <p>Official dates, notionals, flat rates/volatilities and the
 * {@code 1.0e-6} absolute tolerance are transcribed unchanged. Error messages
 * are checked by the official substrings.
 *
 * <p>Quirk kept: {@code testQuantoCorrection} runs the three official
 * scenarios (with dividend, without dividend, and without dividend after
 * {@code bumpMarketData}), and both strike and index start are read from the
 * original index even in the without-dividend scenarios, exactly as official.
 */
public class EquityCashFlowTest {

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

    private static YieldTermStructure flatRate(Date referenceDate, double rate,
                                               DayCounter dayCounter) {
        return new FlatForward(referenceDate, rate, dayCounter);
    }

    private static BlackVolTermStructure flatVol(double volatility,
                                                 DayCounter dayCounter) {
        return new BlackConstantVol(0, new NullCalendar(), volatility,
                dayCounter);
    }

    private static final class CommonVars {

        Date today;
        Calendar calendar;
        DayCounter dayCount;

        double notional;

        EquityIndex equityIndex;

        final RelinkableHandle<YieldTermStructure> localCcyInterestHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<YieldTermStructure> dividendHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<YieldTermStructure> quantoCcyInterestHandle =
                new RelinkableHandle<>();

        final RelinkableHandle<BlackVolTermStructure> equityVolHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<BlackVolTermStructure> fxVolHandle =
                new RelinkableHandle<>();

        final RelinkableHandle<Quote> spotHandle = new RelinkableHandle<>();
        final RelinkableHandle<Quote> correlationHandle =
                new RelinkableHandle<>();

        CommonVars() {
            calendar = new Target();
            dayCount = new Actual365Fixed();
            notional = 1.0e7;

            today = calendar.adjust(new Date(27, Month.JANUARY, 2023));
            Settings.instance.evaluationDate().equal(today);

            equityIndex = new EquityIndex("eqIndex", calendar, Currencies.eur(),
                    localCcyInterestHandle, dividendHandle, spotHandle);
            equityIndex.addFixing(new Date(5, Month.JANUARY, 2023), 9010.0,
                    false);
            equityIndex.addFixing(today, 8690.0, false);

            localCcyInterestHandle.linkTo(flatRate(0.0375, dayCount), true);
            dividendHandle.linkTo(flatRate(0.005, dayCount), true);
            quantoCcyInterestHandle.linkTo(flatRate(0.001, dayCount), true);

            equityVolHandle.linkTo(flatVol(0.4, dayCount), true);
            fxVolHandle.linkTo(flatVol(0.2, dayCount), true);

            spotHandle.linkTo(new SimpleQuote(8700.0), true);
            correlationHandle.linkTo(new SimpleQuote(0.4), true);
        }

        EquityCashFlow createEquityQuantoCashFlow(EquityIndex index,
                                                  Date start, Date end,
                                                  boolean useQuantoPricer) {
            EquityCashFlow cf = new EquityCashFlow(notional, index, start, end,
                    end);
            if (useQuantoPricer) {
                EquityQuantoCashFlowPricer pricer =
                        new EquityQuantoCashFlowPricer(
                                quantoCcyInterestHandle, equityVolHandle,
                                fxVolHandle, correlationHandle);
                cf.setPricer(pricer);
            }
            return cf;
        }

        EquityCashFlow createEquityQuantoCashFlow(EquityIndex index,
                                                  boolean useQuantoPricer) {
            Date start = new Date(5, Month.JANUARY, 2023);
            Date end = new Date(5, Month.APRIL, 2023);
            return createEquityQuantoCashFlow(index, start, end,
                    useQuantoPricer);
        }

        EquityCashFlow createEquityQuantoCashFlow(boolean useQuantoPricer) {
            return createEquityQuantoCashFlow(equityIndex, useQuantoPricer);
        }
    }

    private static void bumpMarketData(CommonVars vars) {
        vars.localCcyInterestHandle.linkTo(
                flatRate(0.04, vars.dayCount), true);
        vars.dividendHandle.linkTo(flatRate(0.01, vars.dayCount), true);
        vars.quantoCcyInterestHandle.linkTo(
                flatRate(0.03, vars.dayCount), true);

        vars.equityVolHandle.linkTo(flatVol(0.45, vars.dayCount), true);
        vars.fxVolHandle.linkTo(flatVol(0.25, vars.dayCount), true);

        vars.spotHandle.linkTo(new SimpleQuote(8710.0), true);
    }

    private static void checkQuantoCorrection(boolean includeDividend,
                                              boolean bumpData) {
        final double tolerance = 1.0e-6;

        CommonVars vars = new CommonVars();
        EquityIndex equityIndex = includeDividend
                ? vars.equityIndex
                : vars.equityIndex.clone(vars.localCcyInterestHandle,
                        new Handle<>(null, false), vars.spotHandle);

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(equityIndex, true);

        if (bumpData)
            bumpMarketData(vars);

        double strike = vars.equityIndex.fixing(cf.fixingDate(), false);
        double indexStart = vars.equityIndex.fixing(cf.baseDate(), false);

        double time = vars.localCcyInterestHandle.currentLink()
                .timeFromReference(cf.fixingDate());
        double rf = vars.localCcyInterestHandle.currentLink()
                .zeroRate(time, Continuous, Frequency.ANNUAL, false).rate();
        double q = includeDividend
                ? vars.dividendHandle.currentLink()
                        .zeroRate(time, Continuous, Frequency.ANNUAL, false)
                        .rate()
                : 0.0;
        double eqVol = vars.equityVolHandle.currentLink()
                .blackVol(cf.fixingDate(), strike);
        double fxVol = vars.fxVolHandle.currentLink()
                .blackVol(cf.fixingDate(), 1.0);
        double rho = vars.correlationHandle.currentLink().value();
        double spot = vars.spotHandle.currentLink().value();

        double quantoForward = spot
                * Math.exp((rf - q - rho * eqVol * fxVol) * time);
        double expectedAmount = (quantoForward / indexStart - 1.0)
                * vars.notional;

        double actualAmount = cf.amount();

        assertEquals(expectedAmount, actualAmount, tolerance,
                "could not replicate equity quanto correction"
                        + "\n    index start:    " + indexStart
                        + "\n    index end:    " + quantoForward
                        + "\n    local rate:    " + rf
                        + "\n    equity volatility:    " + eqVol
                        + "\n    FX volatility:    " + fxVol
                        + "\n    correlation:    " + rho
                        + "\n    spot:    " + spot);
    }

    private static void checkRaisedError(EquityCashFlow cf, String message) {
        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, cf::amount);
        assertTrue(error.getMessage().contains(message),
                "unexpected error message: " + error.getMessage());
    }

    @Test
    public void testSimpleEquityCashFlow() {
        final double tolerance = 1.0e-6;

        CommonVars vars = new CommonVars();

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(false);

        double indexStart = vars.equityIndex.fixing(cf.baseDate(), false);
        double indexEnd = vars.equityIndex.fixing(cf.fixingDate(), false);

        double expectedAmount = (indexEnd / indexStart - 1.0) * vars.notional;
        double actualAmount = cf.amount();

        assertEquals(expectedAmount, actualAmount, tolerance,
                "could not replicate simple equity quanto cash flow");
    }

    @Test
    public void testQuantoCorrection() {
        checkQuantoCorrection(true, false);
        checkQuantoCorrection(false, false);

        // Checks whether observers are being notified
        // about changes in market data handles.
        checkQuantoCorrection(false, true);
    }

    @Test
    public void testErrorWhenBaseDateAfterFixingDate() {
        CommonVars vars = new CommonVars();

        Date end = new Date(5, Month.JANUARY, 2023);
        Date start = new Date(5, Month.APRIL, 2023);

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(
                vars.equityIndex, start, end, true);

        checkRaisedError(cf, "Fixing date cannot fall before base date.");
    }

    @Test
    public void testErrorWhenQuantoCurveHandleIsEmpty() {
        CommonVars vars = new CommonVars();

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(true);

        vars.quantoCcyInterestHandle.linkTo(null, false);
        checkRaisedError(cf,
                "Quanto currency term structure handle cannot be empty.");
    }

    @Test
    public void testErrorWhenEquityVolHandleIsEmpty() {
        CommonVars vars = new CommonVars();

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(true);

        vars.equityVolHandle.linkTo(null, false);
        checkRaisedError(cf,
                "Equity volatility term structure handle cannot be empty.");
    }

    @Test
    public void testErrorWhenFXVolHandleIsEmpty() {
        CommonVars vars = new CommonVars();

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(true);

        vars.fxVolHandle.linkTo(null, false);
        checkRaisedError(cf,
                "FX volatility term structure handle cannot be empty.");
    }

    @Test
    public void testErrorWhenCorrelationHandleIsEmpty() {
        CommonVars vars = new CommonVars();

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(true);

        vars.correlationHandle.linkTo(null, false);
        checkRaisedError(cf, "Correlation handle cannot be empty.");
    }

    @Test
    public void testErrorWhenInconsistentMarketDataReferenceDate() {
        CommonVars vars = new CommonVars();

        EquityCashFlow cf = vars.createEquityQuantoCashFlow(true);

        vars.quantoCcyInterestHandle.linkTo(
                flatRate(new Date(26, Month.JANUARY, 2023), 0.02,
                        vars.dayCount), true);

        checkRaisedError(cf,
                "Quanto currency term structure, equity and FX volatility "
                        + "need to have the same reference date.");
    }
}
