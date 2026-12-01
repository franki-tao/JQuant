package instruments;

import jquant.Currency;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.Currencies;
import jquant.indexes.IndexManager;
import jquant.instruments.FxForward;
import jquant.patterns.Observer;
import jquant.pricingengines.forward.DiscountingFxForwardEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/fxforward.cpp} tests
 * (suite {@code FxForwardTests}).
 *
 * <p>Official {@code BOOST_CHECK}/{@code QL_CHECK_CLOSE} accumulate failures;
 * all checks are collected and the test fails once at the end.
 * {@code QL_CHECK_CLOSE} is percentage-relative, {@code QL_CHECK_SMALL} is
 * absolute.
 */
public class FxForwardTest {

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

    /** Official {@code flatRate(date, rate, dayCounter)}. */
    private static YieldTermStructure flatRate(Date date,
                                               double rate,
                                               jquant.time.DayCounter dayCounter) {
        return new FlatForward(date, rate, dayCounter);
    }

    private void check(boolean condition, String what) {
        if (!condition)
            boostErrors.add(what);
    }

    /** Official {@code QL_CHECK_SMALL}: absolute comparison. */
    private void checkSmall(double value, double tolerance, String what) {
        if (Math.abs(value) > tolerance)
            boostErrors.add(what + "\n    calculated: " + value
                    + "\n    tolerance:  " + tolerance);
    }

    /** Official {@code QL_CHECK_CLOSE}: percentage-relative comparison. */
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

    private void checkEqual(Date expected, Date actual, String what) {
        if (!TimeUtils.equals(expected, actual))
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkCurrency(Currency expected, Currency actual, String what) {
        if (!expected.equals(actual))
            boostErrors.add(what + "\n    calculated: " + actual.name()
                    + "\n    expected:   " + expected.name());
    }

    /** Official {@code CommonVars}. */
    private static class CommonVars {
        final Date today;
        final Date maturityDate;
        final Currency usd;
        final Currency sgd;
        final RelinkableHandle<YieldTermStructure> usdCurveHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<YieldTermStructure> sgdCurveHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<Quote> spotFxHandle = new RelinkableHandle<>();
        final double tolerance;

        CommonVars() {
            today = new Date(15, Month.MARCH, 2024);
            Settings.instance.evaluationDate().equal(today);
            maturityDate = today.add(new Period(6, TimeUnit.MONTHS));

            usd = Currencies.usd();
            sgd = Currencies.sgd();

            // USD discount rate: 5%
            usdCurveHandle.linkTo(flatRate(today, 0.05, new Actual365Fixed()), true);
            // SGD discount rate: 3.5%
            sgdCurveHandle.linkTo(flatRate(today, 0.035, new Actual365Fixed()), true);

            // Spot FX rate: 1.35 SGD/USD (1 USD = 1.35 SGD)
            spotFxHandle.linkTo(new SimpleQuote(1.35), true);

            tolerance = 1.0e-6;
        }
    }

    @Test
    public void testFxForwardConstruction() {
        message("Testing FX-forward construction...");

        CommonVars vars = new CommonVars();

        // Test constructor with two nominals
        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        FxForward fwd1 = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true); // pay USD, receive SGD

        checkEqual(usdNominal, fwd1.sourceNominal(), "source nominal");
        checkEqual(sgdNominal, fwd1.targetNominal(), "target nominal");
        checkCurrency(vars.usd, fwd1.sourceCurrency(), "source currency");
        checkCurrency(vars.sgd, fwd1.targetCurrency(), "target currency");
        checkEqual(vars.maturityDate, fwd1.maturityDate(), "maturity date");
        checkEqual(true, fwd1.paySourceCurrency(), "pay source currency");
        checkEqual(false, fwd1.isExpired(), "is expired");

        checkBoostErrors();
    }

    @Test
    public void testFxForwardConstructionWithRate() {
        message("Testing FX-forward construction with rate...");

        CommonVars vars = new CommonVars();

        double nominal = 1000000.0;
        double forwardRate = 1.36; // SGD/USD forward rate

        FxForward fwd = new FxForward(nominal, vars.usd, vars.sgd, forwardRate,
                vars.maturityDate, true); // sell USD

        checkEqual(nominal, fwd.sourceNominal(), "source nominal");
        // 0.0001% tolerance
        checkClose(fwd.targetNominal(), nominal * forwardRate, 1.0e-4,
                "target nominal");
        checkCurrency(vars.usd, fwd.sourceCurrency(), "source currency");
        checkCurrency(vars.sgd, fwd.targetCurrency(), "target currency");

        checkBoostErrors();
    }

    @Test
    public void testContractedForwardRate() {
        message("Testing FX-forward contracted rate...");

        CommonVars vars = new CommonVars();

        // Test with explicit nominals
        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;
        double expectedRate = sgdNominal / usdNominal; // 1.35

        FxForward fwd1 = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true);

        checkClose(fwd1.forwardRate(), expectedRate, 1.0e-10,
                "contracted rate");

        // Test with rate constructor
        double inputRate = 1.36;
        FxForward fwd2 = new FxForward(usdNominal, vars.usd, vars.sgd,
                inputRate, vars.maturityDate, true);

        checkClose(fwd2.forwardRate(), inputRate, 1.0e-10, "input rate");

        // Verify contracted rate differs from fair forward rate
        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);
        fwd1.setPricingEngine(engine);

        double fairRate = fwd1.fairForwardRate();
        double contractedRate = fwd1.forwardRate();

        // These should generally be different unless the contract is at fair value
        check(contractedRate != fairRate, "contracted rate equals fair rate");

        checkBoostErrors();
    }

    @Test
    public void testFxForwardExpiry() {
        message("Testing FX-forward expiry...");

        CommonVars vars = new CommonVars();

        // Create a forward that has already expired
        Date pastDate = vars.today.substract(1);

        FxForward expiredFwd = new FxForward(1000000.0, vars.usd, 1350000.0,
                vars.sgd, pastDate, true);

        checkEqual(true, expiredFwd.isExpired(), "is expired");

        checkBoostErrors();
    }

    @Test
    public void testDiscountingFxForwardEngine() {
        message("Testing discounting FX-forward engine...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true); // pay USD, receive SGD

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        fwd.setPricingEngine(engine);

        // Check that NPV is computed
        double npv = fwd.NPV();
        check(!Double.isNaN(npv), "NPV not computed");

        // Check that fair forward rate is computed
        double fairRate = fwd.fairForwardRate();
        check(fairRate > 0.0, "fair forward rate not positive");

        checkBoostErrors();
    }

    @Test
    public void testFairForwardRate() {
        message("Testing fair forward rate calculation...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true);

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        fwd.setPricingEngine(engine);

        // Fair forward rate = Spot * (DFsource / DFtarget)
        // The engine calculates discount factors from settlement date to maturity
        // With USD as source currency (domestic) and SGD as target currency (foreign):
        // F = S * (DF_USD / DF_SGD)
        Date settlementDate = fwd.settlementDate();
        double spotFx = vars.spotFxHandle.currentLink().value();
        double dfUsd = vars.usdCurveHandle.currentLink().discount(vars.maturityDate)
                / vars.usdCurveHandle.currentLink().discount(settlementDate);
        double dfSgd = vars.sgdCurveHandle.currentLink().discount(vars.maturityDate)
                / vars.sgdCurveHandle.currentLink().discount(settlementDate);
        double expectedFairRate = spotFx * dfUsd / dfSgd;

        double calculatedFairRate = fwd.fairForwardRate();

        // 0.0001% tolerance
        checkClose(calculatedFairRate, expectedFairRate, 1.0e-4,
                "fair forward rate");

        FxForward atmFwd = new FxForward(usdNominal, vars.usd, vars.sgd,
                calculatedFairRate, vars.maturityDate, true);
        atmFwd.setPricingEngine(engine);

        checkSmall(atmFwd.NPV(), 1.0e-4, "ATM NPV");

        checkBoostErrors();
    }

    @Test
    public void testAtTheMoney() {
        message("Testing that an FX forward at-the-money has zero NPV...");

        CommonVars vars = new CommonVars();

        // For an ATM forward, we need NPV = 0
        // The engine calculates discount factors from settlement date to maturity:
        //   dfSource = DF(maturity) / DF(settlement)
        //   dfTarget = DF(maturity) / DF(settlement)
        // NPV = -sourceNominal * dfSource + targetNominal * dfTarget / spotFx = 0
        // Solving: targetNominal = sourceNominal * dfSource * spotFx / dfTarget

        double spotFx = vars.spotFxHandle.currentLink().value();

        // We need to use a forward with default settlement (2 days) to compute the correct DFs
        double usdNominal = 1000000.0;

        // Create a temporary forward to get the settlement date
        FxForward tempFwd = new FxForward(usdNominal, vars.usd, usdNominal,
                vars.sgd, vars.maturityDate, true);
        Date settlementDate = tempFwd.settlementDate();

        // Calculate discount factors from settlement to maturity (as the engine does)
        double dfUsd = vars.usdCurveHandle.currentLink().discount(vars.maturityDate)
                / vars.usdCurveHandle.currentLink().discount(settlementDate);
        double dfSgd = vars.sgdCurveHandle.currentLink().discount(vars.maturityDate)
                / vars.sgdCurveHandle.currentLink().discount(settlementDate);

        // Create a forward at the ATM strike
        // ATM condition: targetNominal = sourceNominal * dfSource * spotFx / dfTarget
        double sgdNominal = usdNominal * dfUsd * spotFx / dfSgd;

        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true);

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        fwd.setPricingEngine(engine);

        // At-the-money forward should have NPV close to zero
        double npv = fwd.NPV();

        checkSmall(npv, 1.0e-4, "ATM NPV"); // NPV should be essentially zero

        checkBoostErrors();
    }

    @Test
    public void testPositionDirection() {
        message("Testing FX-forward position direction...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        // Long USD (pay SGD, receive USD) - paySourceCurrency = false
        FxForward longUsd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, false);

        // Short USD (pay USD, receive SGD) - paySourceCurrency = true
        FxForward shortUsd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true);

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        longUsd.setPricingEngine(engine);
        shortUsd.setPricingEngine(engine);

        double npvLong = longUsd.NPV();
        double npvShort = shortUsd.NPV();

        // Long and short positions should have opposite NPVs
        // 0.0001% tolerance
        checkClose(npvLong, -npvShort, 1.0e-4, "opposite NPVs");

        checkBoostErrors();
    }

    @Test
    public void testIRCurveSensitivity() {
        message("Testing FX-forward sensitivity to IR curves...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true);

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        fwd.setPricingEngine(engine);

        double npvBase = fwd.NPV();

        // Shift USD curve up by 10bp
        vars.usdCurveHandle.linkTo(flatRate(vars.today, 0.051,
                new Actual365Fixed()), true);
        double npvUsdUp = fwd.NPV();

        // Reset USD curve and shift SGD curve up by 10bp
        vars.usdCurveHandle.linkTo(flatRate(vars.today, 0.05,
                new Actual365Fixed()), true);
        vars.sgdCurveHandle.linkTo(flatRate(vars.today, 0.036,
                new Actual365Fixed()), true);
        double npvSgdUp = fwd.NPV();

        // When paying USD (source) and receiving SGD (target):
        // - Higher USD rates -> lower DF for USD leg -> less negative PV for paying USD -> NPV
        // increases
        // - Higher SGD rates -> lower DF for SGD leg -> less positive PV for receiving SGD -> NPV
        // decreases
        check(npvUsdUp > npvBase, "NPV did not increase after USD rate up");
        check(npvSgdUp < npvBase, "NPV did not decrease after SGD rate up");

        checkBoostErrors();
    }

    @Test
    public void testSpotFxSensitivity() {
        message("Testing FX-forward sensitivity to spot FX...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate,
                true); // pay USD, receive SGD

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        fwd.setPricingEngine(engine);

        double npvBase = fwd.NPV();

        // Increase spot FX (spot = SGD/USD, so higher spot means USD strengthens / SGD weakens)
        vars.spotFxHandle.linkTo(new SimpleQuote(1.40), true);
        double npvSpotUp = fwd.NPV();

        // Decrease spot FX (USD weakens / SGD strengthens)
        vars.spotFxHandle.linkTo(new SimpleQuote(1.30), true);
        double npvSpotDown = fwd.NPV();

        // Spot FX convention: spotFx = SGD/USD (1 USD = spotFx SGD)
        // When paying USD (source) and receiving SGD (target):
        // - Target leg PV in source currency terms = SGD_PV / spotFx
        // - If spot goes UP (USD strengthens), SGD is worth LESS in USD terms, NPV DECREASES
        // - If spot goes DOWN (USD weakens), SGD is worth MORE in USD terms, NPV INCREASES
        check(npvSpotUp < npvBase, "NPV did not decrease after spot up");
        check(npvSpotDown > npvBase, "NPV did not increase after spot down");

        checkBoostErrors();
    }

    @Test
    public void testAdditionalResults() {
        message("Testing FX-forward additional results...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true);

        DiscountingFxForwardEngine engine = new DiscountingFxForwardEngine(
                vars.usdCurveHandle, vars.sgdCurveHandle, vars.spotFxHandle);

        fwd.setPricingEngine(engine);

        // Trigger calculation
        fwd.NPV();

        // Check additional results are available
        Map<String, Object> additionalResults = fwd.additionalResults();

        check(additionalResults.containsKey("spotFx"),
                "spotFx additional result missing");
        check(additionalResults.containsKey("sourceCurrencyDiscountFactor"),
                "sourceCurrencyDiscountFactor additional result missing");
        check(additionalResults.containsKey("targetCurrencyDiscountFactor"),
                "targetCurrencyDiscountFactor additional result missing");

        double spotFx = (Double) additionalResults.get("spotFx");
        double dfSource =
                (Double) additionalResults.get("sourceCurrencyDiscountFactor");
        double dfTarget =
                (Double) additionalResults.get("targetCurrencyDiscountFactor");

        // 0.0001% tolerance
        checkClose(spotFx, 1.35, 1.0e-4, "spot FX");
        check(dfSource > 0.0 && dfSource < 1.0, "source discount factor out of range");
        check(dfTarget > 0.0 && dfTarget < 1.0, "target discount factor out of range");

        checkBoostErrors();
    }

    @Test
    public void testSettlementDays() {
        message("Testing FX-forward settlement days...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        // Test different settlement conventions
        // Overnight (O/N): 0 days
        FxForward overnightFwd = new FxForward(usdNominal, vars.usd,
                sgdNominal, vars.sgd, vars.maturityDate, true, 0);
        checkEqual(0, overnightFwd.settlementDays(), "O/N settlement days");
        checkEqual(vars.today, overnightFwd.settlementDate(), "O/N settlement date");

        // TomNext (T/N): 1 day
        FxForward tomNextFwd = new FxForward(usdNominal, vars.usd,
                sgdNominal, vars.sgd, vars.maturityDate, true, 1);
        checkEqual(1, tomNextFwd.settlementDays(), "T/N settlement days");
        checkEqual(vars.today.add(1), tomNextFwd.settlementDate(),
                "T/N settlement date");

        // Spot (S/N): 2 days (default)
        FxForward spotFwd = new FxForward(usdNominal, vars.usd,
                sgdNominal, vars.sgd, vars.maturityDate, true); // default is 2
        checkEqual(2, spotFwd.settlementDays(), "Spot settlement days");
        checkEqual(vars.today.add(2), spotFwd.settlementDate(),
                "Spot settlement date");

        checkBoostErrors();
    }

    @Test
    public void testSettlementDaysWithCalendar() {
        message("Testing FX-forward settlement days with calendar...");

        CommonVars vars = new CommonVars();

        double usdNominal = 1000000.0;
        double sgdNominal = 1350000.0;

        // Use a calendar that skips weekends
        Calendar cal = new Target();

        // Find a Friday to test weekend skipping
        Date friday = new Date(15, Month.MARCH, 2024); // March 15, 2024 is a Friday
        Settings.instance.evaluationDate().equal(friday);

        // With 2 settlement days on a Friday, settlement should be Tuesday (skipping weekend)
        FxForward fwd = new FxForward(usdNominal, vars.usd, sgdNominal,
                vars.sgd, vars.maturityDate, true, 2, cal);

        Date expectedSettlementDate = cal.advance(friday, 2, TimeUnit.DAYS);
        checkEqual(expectedSettlementDate, fwd.settlementDate(),
                "settlement date with calendar");

        // Restore evaluation date
        Settings.instance.evaluationDate().equal(vars.today);

        checkBoostErrors();
    }
}
