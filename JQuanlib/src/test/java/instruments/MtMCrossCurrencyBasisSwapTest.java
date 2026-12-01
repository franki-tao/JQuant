package instruments;

import jquant.CashFlow;
import jquant.ExchangeRate;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.Coupon;
import jquant.cashflows.FloatingRateCoupon;
import jquant.cashflows.IborLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.SimpleCashFlow;
import jquant.cashflows.StubIndexSelection;
import jquant.currencies.ExchangeRateManager;
import jquant.experimental.fx.DiscountingFxResetPricer;
import jquant.experimental.fx.DiscountingMtMCrossCurrencyBasisSwapEngine;
import jquant.experimental.fx.FxReset;
import jquant.experimental.fx.FxResetCashFlows;
import jquant.experimental.fx.FxResetConvention;
import jquant.experimental.fx.FxResetCoupon;
import jquant.experimental.fx.FxResetNotionalExchange;
import jquant.experimental.fx.MtMCrossCurrencyBasisSwap;
import jquant.experimental.termstructures.MtMCrossCurrencyBasisSwapRateHelper;
import jquant.instruments.ConstNotionalCrossCurrencyBasisSwap;
import jquant.pricingengines.swap.DiscountingConstNotionalCrossCurrencySwapEngine;
import jquant.indexes.Currencies;
import jquant.indexes.Estr;
import jquant.indexes.Euribor;
import jquant.indexes.Euribor3M;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.JPYLibor;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Sofr;
import jquant.indexes.USDLibor;
import jquant.math.interpolations.impl.LogLinear;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.MakeSchedule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/mtmcrosscurrencybasisswap.cpp} tests
 * (suite {@code MtMCrossCurrencyBasisSwapTest}).
 *
 * <p>All official cases are ported in this class (added incrementally).
 */
public class MtMCrossCurrencyBasisSwapTest {

    private SavedSettings savedSettings;
    private Set<Observer> evalObserversAtStart;

    private final List<String> boostErrors = new ArrayList<>();

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
        evalObserversAtStart = snapshotEvalDateObservers();
        boostErrors.clear();
    }

    @AfterEach
    void restoreSettings() {
        final Set<Observer> added = snapshotEvalDateObservers();
        if (evalObserversAtStart != null)
            added.removeAll(evalObserversAtStart);
        for (Observer o : added) {
            try {
                o.unregisterWithAll();
            } catch (RuntimeException ignored) {
                // Teardown must not hide the test result.
            }
        }
        // Official TopLevelFixture clears index histories and exchange
        // rates before SavedSettings restores the evaluation date.
        IndexManager.Instance.clearHistories();
        ExchangeRateManager.instance().clear();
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

    private static Handle<Quote> makeQuoteHandle(double value) {
        return new Handle<>(new SimpleQuote(value), true);
    }

    private static Handle<YieldTermStructure> flatCurve(Date ref, double r) {
        return new Handle<>(new FlatForward(ref, r, new Actual360()), true);
    }

    private static boolean officialCalendarEquals(Calendar a, Calendar b) {
        // Official Calendar::operator==: both empty, or both non-empty with
        // equal names.
        if (a == null || b == null)
            return a == b;
        if (a.empty() || b.empty())
            return a.empty() == b.empty();
        return a.name().equals(b.name());
    }

    /** Official {@code BOOST_CHECK_CLOSE}: the tolerance is a percentage. */
    private void checkClose(String what, double calculated, double expected,
                            double tolerance) {
        if (Math.abs(calculated - expected)
                > Math.abs(expected) * tolerance / 100.0)
            boostErrors.add("checkClose failed for " + what + ":"
                    + "\n    calculated: " + String.format("%.12g", calculated)
                    + "\n    expected:   " + String.format("%.12g", expected)
                    + "\n    tolerance:  " + String.format("%.12g", tolerance)
                    + "%");
    }

    /** Official {@code QL_CHECK_SMALL}: absolute smallness. */
    private void checkSmall(String what, double value, double tolerance) {
        if (Math.abs(value) > tolerance)
            boostErrors.add("checkSmall failed for " + what + ":"
                    + "\n    value:     " + String.format("%.12g", value)
                    + "\n    tolerance: " + String.format("%.12g", tolerance));
    }

    private static void assertSameDate(Date expected, Date actual) {
        assertEquals(expected.serialNumber(), actual.serialNumber());
    }

    private static MtMCrossCurrencyBasisSwap makeCase1Swap(
            double eurSpread, double usdNominal, double eurNominal,
            Schedule sch, IborIndex usdIndex, IborIndex eurIndex,
            DiscountingMtMCrossCurrencyBasisSwapEngine engine) {
        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                eurNominal, Currencies.eur(), sch, eurIndex, eurSpread, 1.0,
                /*isFxBaseCurrencyLegResettable=*/false);
        swap.setPricingEngine(engine);
        return swap;
    }

    @Test
    public void testFairFxQuoteSpreadRepricesToZero() {
        message("Testing that a MtM cross-currency basis swap reprices to zero "
                + "at its fair spread...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        // USD is the domestic (NPV) currency, EUR the foreign one.
        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);

        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        Date start = cal.advance(today, 2, TimeUnit.DAYS);
        Date end = start.add(new Period(5, TimeUnit.YEARS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());

        double usdNominal = 10000000.0;
        double spotFx = 1.10; // USD per EUR
        double eurNominal = usdNominal / spotFx;

        Handle<Quote> fxSpot = makeQuoteHandle(spotFx);
        DiscountingMtMCrossCurrencyBasisSwapEngine engine =
                new DiscountingMtMCrossCurrencyBasisSwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        fxSpot);

        // Base USD (constant notional), quote EUR (resettable leg).
        MtMCrossCurrencyBasisSwap swap = makeCase1Swap(0.0, usdNominal,
                eurNominal, sch, usdIndex, eurIndex, engine);
        assertTrue(swap.resettingLegIndex() == 1,
                "quote (EUR) leg should be resettable");

        double fair = swap.fairFxQuoteSpread();
        assertFalse(Double.isNaN(fair), "fair FX-quote spread not available");

        // Re-pricing at the fair spread must give a (numerically) zero NPV.
        double npvAtFair = makeCase1Swap(fair, usdNominal, eurNominal, sch,
                usdIndex, eurIndex, engine).NPV();
        double tol = 1.0e-2;
        if (Math.abs(npvAtFair) > tol)
            boostErrors.add("MtM swap NPV at fair FX-quote spread is not zero:"
                    + "\n    fair spread: " + String.format("%.12g", fair)
                    + "\n    NPV:         " + String.format("%.12g", npvAtFair));

        checkBoostErrors();
    }

    @Test
    public void testRepricesToParOffHelperBootstrappedCurve() {
        message("Testing that the MtM xccy basis swap reprices to par off a "
                + "curve bootstrapped from MtM xccy rate helpers, for all flag "
                + "combinations...");

        int fixingDays = 2;
        Calendar cal = new Target();
        BusinessDayConvention conv = BusinessDayConvention.FOLLOWING;
        DayCounter dc = new Actual365Fixed();
        boolean endOfMonth = false;
        int fxResetFixingDays = 2;

        Date today = cal.adjust(new Date(6, Month.SEPTEMBER, 2013));
        Settings.instance.evaluationDate().equal(today);
        Date settlementDt = cal.advance(today, fixingDays, TimeUnit.DAYS);

        // EUR is the FX base currency, USD the quote currency; the index
        // forecast curves double as the collateral (discount) curve of their
        // currency.
        Handle<YieldTermStructure> eurForecast = new Handle<>(
                new FlatForward(today, 0.007, dc), true);
        Handle<YieldTermStructure> usdForecast = new Handle<>(
                new FlatForward(today, 0.015, dc), true);
        IborIndex eurIndex = new Euribor3M(eurForecast);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS),
                usdForecast);

        // (tenor, basis in bp): a representative subset of the
        // Moreni-Pallavicini quotes.
        List<Object[]> basisData = List.of(
                new Object[]{new Period(1, TimeUnit.YEARS), -14.5},
                new Object[]{new Period(2, TimeUnit.YEARS), -20.5},
                new Object[]{new Period(5, TimeUnit.YEARS), -26.5},
                new Object[]{new Period(10, TimeUnit.YEARS), -26.25},
                new Object[]{new Period(30, TimeUnit.YEARS), -20.50});

        double bp = 1.0e-4;
        double tolerance = 1.0e-8;

        for (boolean isFxBaseCurrencyCollateralCurrency : new boolean[]{false, true})
            for (boolean isBasisOnFxBaseCurrencyLeg : new boolean[]{false, true})
                for (boolean isFxBaseCurrencyLegResettable : new boolean[]{false, true}) {

                    Handle<YieldTermStructure> collateral =
                            isFxBaseCurrencyCollateralCurrency ? eurForecast : usdForecast;

                    List<MtMCrossCurrencyBasisSwapRateHelper> mtmHelpers =
                            new ArrayList<>();
                    for (Object[] q : basisData)
                        mtmHelpers.add(new MtMCrossCurrencyBasisSwapRateHelper(
                                makeQuoteHandle((Double) q[1] * bp),
                                (Period) q[0], fixingDays, cal, conv, endOfMonth,
                                eurIndex, usdIndex, collateral,
                                isFxBaseCurrencyCollateralCurrency,
                                isBasisOnFxBaseCurrencyLeg,
                                isFxBaseCurrencyLegResettable,
                                Optional.empty(), 0, Optional.empty(),
                                fxResetFixingDays, cal, Optional.empty(),
                                new StubIndexSelection(),
                                new StubIndexSelection()));

                    List<RateHelper> helpers = new ArrayList<>(mtmHelpers);
                    PiecewiseYieldCurve bootstrapped = new PiecewiseYieldCurve(
                            today, helpers, dc, BootstrapTraits.Discount,
                            new LogLinear());
                    bootstrapped.enableExtrapolation();
                    Handle<YieldTermStructure> resetting =
                            new Handle<>(bootstrapped, true);

                    // The collateral currency keeps its own curve; the other
                    // currency is discounted on the bootstrapped curve.
                    Handle<YieldTermStructure> eurDiscount =
                            isFxBaseCurrencyCollateralCurrency
                                    ? eurForecast : resetting;
                    Handle<YieldTermStructure> usdDiscount =
                            isFxBaseCurrencyCollateralCurrency
                                    ? resetting : usdForecast;

                    // Unit notionals and spot = 1, matching the helper's par
                    // convention.
                    DiscountingMtMCrossCurrencyBasisSwapEngine engine =
                            new DiscountingMtMCrossCurrencyBasisSwapEngine(
                                    Currencies.usd(), usdDiscount,
                                    Currencies.eur(), eurDiscount,
                                    makeQuoteHandle(1.0));

                    for (Object[] q : basisData) {
                        Period tenor = (Period) q[0];
                        double basis = (Double) q[1] * bp;
                        double baseLegBasis =
                                isBasisOnFxBaseCurrencyLeg ? basis : 0.0;
                        double quoteLegBasis =
                                isBasisOnFxBaseCurrencyLeg ? 0.0 : basis;

                        Schedule eurSch = new MakeSchedule()
                                .from(settlementDt)
                                .to(settlementDt.add(tenor))
                                .withTenor(eurIndex.tenor())
                                .withCalendar(cal)
                                .withConvention(conv)
                                .endOfMonth(endOfMonth)
                                .backwards()
                                .toSchedule();
                        Schedule usdSch = new MakeSchedule()
                                .from(settlementDt)
                                .to(settlementDt.add(tenor))
                                .withTenor(usdIndex.tenor())
                                .withCalendar(cal)
                                .withConvention(conv)
                                .endOfMonth(endOfMonth)
                                .backwards()
                                .toSchedule();

                        MtMCrossCurrencyBasisSwap swap =
                                new MtMCrossCurrencyBasisSwap(
                                        MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                                        1.0, Currencies.eur(), eurSch, eurIndex,
                                        baseLegBasis, 1.0,
                                        1.0, Currencies.usd(), usdSch, usdIndex,
                                        quoteLegBasis, 1.0,
                                        isFxBaseCurrencyLegResettable,
                                        fxResetFixingDays, cal,
                                        0, 0,
                                        BusinessDayConvention.FOLLOWING,
                                        BusinessDayConvention.FOLLOWING,
                                        false, null, false, 0,
                                        RateAveraging.Compound,
                                        false, null, false, 0,
                                        RateAveraging.Compound,
                                        false, Optional.empty(),
                                        new StubIndexSelection(),
                                        new StubIndexSelection());
                        swap.setPricingEngine(engine);

                        double npv = swap.NPV();
                        if (Math.abs(npv) > tolerance)
                            boostErrors.add(
                                    "MtM xccy basis swap does not reprice to "
                                            + "par off the bootstrapped curve\n"
                                            + "    NPV:     " + String.format("%.5g", npv) + "\n"
                                            + "    tenor:   " + tenor + "\n"
                                            + "    basis:   " + String.format("%.5g", (Double) q[1]) + "\n"
                                            + "    collateral in base ccy:  "
                                            + isFxBaseCurrencyCollateralCurrency + "\n"
                                            + "    basis on base ccy leg:   "
                                            + isBasisOnFxBaseCurrencyLeg + "\n"
                                            + "    base ccy leg resettable: "
                                            + isFxBaseCurrencyLegResettable + "\n");
                    }

                    // The helpers expose their underlying par swaps, priced on
                    // the helpers' internal handles: after bootstrapping, the
                    // fair spread of the basis leg must reproduce the helper
                    // quote.
                    for (int i = 0; i < basisData.size(); ++i) {
                        MtMCrossCurrencyBasisSwapRateHelper helper =
                                mtmHelpers.get(i);
                        assertNotNull(helper.swap());
                        assertEquals(fxResetFixingDays,
                                helper.fxResetFixingDays());
                        assertTrue(officialCalendarEquals(
                                        helper.fxResetFixingCalendar(), cal));
                        MtMCrossCurrencyBasisSwap underlying = helper.swap();
                        underlying.deepUpdate();
                        boolean foundFxResetCoupon = false;
                        for (CashFlow cf : underlying.resettingLeg()) {
                            if (cf instanceof FxResetCoupon coupon) {
                                foundFxResetCoupon = true;
                                Date expectedFixing = cal.advance(
                                        coupon.fxResetValueDate(),
                                        -fxResetFixingDays, TimeUnit.DAYS);
                                assertEquals(expectedFixing.serialNumber(),
                                        coupon.fxResetDate().serialNumber());
                                break;
                            }
                        }
                        assertTrue(foundFxResetCoupon);
                        double fair = isBasisOnFxBaseCurrencyLeg
                                ? underlying.fairFxBaseSpread()
                                : underlying.fairFxQuoteSpread();
                        double expected = (Double) basisData.get(i)[1] * bp;
                        if (Math.abs(fair - expected) > tolerance)
                            boostErrors.add(
                                    "the exposed helper swap does not "
                                            + "reproduce the helper quote\n"
                                            + "    fair basis: "
                                            + String.format("%.5g", fair / bp) + " bp\n"
                                            + "    quote:      "
                                            + String.format("%.5g", (Double) basisData.get(i)[1])
                                            + " bp\n"
                                            + "    collateral in base ccy:  "
                                            + isFxBaseCurrencyCollateralCurrency + "\n"
                                            + "    basis on base ccy leg:   "
                                            + isBasisOnFxBaseCurrencyLeg + "\n"
                                            + "    base ccy leg resettable: "
                                            + isFxBaseCurrencyLegResettable + "\n");
                    }
                }

        checkBoostErrors();
    }

    @Test
    public void testFxResetObservationDatesAndProjection() {
        message("Testing FX-reset fixing dates and value-date projection...");

        Date today = new Date(1, Month.JULY, 2024);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.05);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);

        Date start = new Date(8, Month.JULY, 2024);
        Schedule sch = new Schedule(start,
                start.add(new Period(6, TimeUnit.MONTHS)),
                new Period(3, TimeUnit.MONTHS), new Target(),
                BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        Calendar fxCalendar = new JointCalendar(new Target(),
                new UnitedStates(UnitedStates.Market.Settlement),
                JointCalendar.Rule.JoinHolidays);
        FxResetConvention fxResetConvention = new FxResetConvention(2, fxCalendar);

        double eurNominal = 10000000.0;
        double spotFx = 1.10;
        SimpleQuote spotQuote = new SimpleQuote(spotFx);
        Handle<Quote> spotFxHandle = new Handle<>(spotQuote, true);
        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                eurNominal, Currencies.eur(), sch, eurIndex, 0.0, 1.0,
                eurNominal * spotFx, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                /*isFxBaseCurrencyLegResettable=*/false,
                fxResetConvention.fixingDays(),
                fxResetConvention.fixingCalendar(),
                0, 0, BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING, false, null, false, 0,
                RateAveraging.Compound, false, null, false, 0,
                RateAveraging.Compound, false, Optional.empty(),
                new StubIndexSelection(), new StubIndexSelection());
        assertTrue(!swap.fxResetFixingCalendar().empty());
        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                spotFxHandle));
        double automaticallyDatedNpv = swap.NPV();

        FxResetCoupon firstCoupon = null;
        FxResetNotionalExchange firstExchange = null;
        for (CashFlow cf : swap.resettingLeg()) {
            if (firstExchange == null
                    && cf instanceof FxResetNotionalExchange exchange)
                firstExchange = exchange;
            if (cf instanceof FxResetCoupon coupon) {
                firstCoupon = coupon;
                break;
            }
        }
        assertNotNull(firstCoupon);
        assertNotNull(firstExchange);
        assertSameDate(new Date(3, Month.JULY, 2024),
                firstCoupon.fxResetDate());
        assertSameDate(start, firstCoupon.fxResetValueDate());
        Date spotFxSettleDate = fxResetConvention.valueDate(today);
        assertSameDate(new Date(3, Month.JULY, 2024), spotFxSettleDate);
        assertSameDate(start,
                fxResetConvention.valueDate(firstCoupon.fxResetDate()));
        assertFalse(firstExchange.previousReset().isPresent());
        assertTrue(firstExchange.currentReset().isPresent());
        assertSameDate(firstCoupon.fxResetDate(),
                firstExchange.currentReset().get().fixingDate());
        assertSameDate(firstCoupon.fxResetValueDate(),
                firstExchange.currentReset().get().valueDate());
        assertNull(firstCoupon.fxResetPricer());
        assertNull(firstExchange.fxResetPricer());

        DiscountingFxResetPricer fxResetPricer =
                new DiscountingFxResetPricer(
                        Currencies.eur(), Currencies.usd(), eurCurve, usdCurve,
                        spotFxHandle, true, spotFxSettleDate);

        double expectedForward = spotFx
                * usdCurve.currentLink().discount(spotFxSettleDate)
                / eurCurve.currentLink().discount(spotFxSettleDate)
                * eurCurve.currentLink().discount(start)
                / usdCurve.currentLink().discount(start);
        List<Double> fxResetRates = swap.fxResetRates();
        List<Double> fxResetNotionals = swap.fxResetNotionals();
        assertEquals(fxResetRates.size(), fxResetNotionals.size());

        int resetNo = 0;
        for (CashFlow cf : swap.resettingLeg()) {
            if (cf instanceof FxResetCoupon coupon) {
                assertTrue(resetNo < fxResetRates.size());
                double expectedRate = fxResetPricer.fxRate(coupon.fxReset());
                checkClose("fxResetRates[" + resetNo + "]",
                        fxResetRates.get(resetNo), expectedRate, 1.0e-10);
                checkClose("fxResetNotionals[" + resetNo + "]",
                        fxResetNotionals.get(resetNo),
                        eurNominal * expectedRate, 1.0e-10);
                ++resetNo;
            }
        }
        assertEquals(fxResetRates.size(), resetNo);
        checkClose("fxResetRates.front()", fxResetRates.get(0),
                expectedForward, 1.0e-10);

        spotQuote.setValue(1.20);
        List<Double> bumpedFxResetRates = swap.fxResetRates();
        List<Double> bumpedFxResetNotionals = swap.fxResetNotionals();
        checkClose("bumpedFxResetRates.front()",
                bumpedFxResetRates.get(0),
                fxResetRates.get(0) * 1.20 / spotFx, 1.0e-10);
        checkClose("bumpedFxResetNotionals.front()",
                bumpedFxResetNotionals.get(0),
                fxResetNotionals.get(0) * 1.20 / spotFx, 1.0e-10);
        spotQuote.setValue(spotFx);

        FxResetCashFlows.setFxResetPricer(swap.resettingLeg(), fxResetPricer);
        checkClose("firstCoupon.nominal()", firstCoupon.nominal(),
                eurNominal * expectedForward, 1.0e-10);

        // Omitting the engine's explicit spot settlement date must derive the
        // same date from the swap's reset convention.
        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                makeQuoteHandle(spotFx), Optional.empty(), new Date(),
                new Date(), spotFxSettleDate));
        checkSmall("swap.NPV() vs automaticallyDatedNpv",
                swap.NPV() - automaticallyDatedNpv,
                1.0e-10 * eurNominal);

        // The equivalent reference-date FX quote must give the same result
        // when an explicit reference-date settlement overrides the convention.
        double referenceDateFx = spotFx
                * usdCurve.currentLink().discount(spotFxSettleDate)
                / eurCurve.currentLink().discount(spotFxSettleDate);
        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                makeQuoteHandle(referenceDateFx), Optional.empty(), new Date(),
                new Date(), today));
        checkSmall("swap.NPV() vs automaticallyDatedNpv",
                swap.NPV() - automaticallyDatedNpv,
                1.0e-10 * eurNominal);

        checkBoostErrors();
    }

    @Test
    public void testResetFixingStateUsesEvaluationDate() {
        message("Testing that FX-reset fixing state is determined from the "
                + "evaluation date...");

        Date today = new Date(1, Month.JULY, 2024);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new Target();
        Date spotDate = calendar.advance(today, 2, TimeUnit.DAYS);
        Handle<YieldTermStructure> eurCurve = flatCurve(spotDate, 0.01);
        Handle<YieldTermStructure> usdCurve = flatCurve(spotDate, 0.05);
        double spotFx = 1.10;
        DiscountingFxResetPricer pricer = new DiscountingFxResetPricer(
                Currencies.eur(), Currencies.usd(), eurCurve, usdCurve,
                makeQuoteHandle(spotFx), true, spotDate);
        FxReset reset = new FxReset(today, spotDate);

        // Although today's fixing precedes the curves' spot-date reference, it
        // is forecast when no fixing has been published yet.
        checkClose("pricer.fxRate(reset)", pricer.fxRate(reset), spotFx,
                1.0e-12);

        double publishedFixing = 1.25;
        ExchangeRateManager.instance().add(new ExchangeRate(
                        Currencies.eur(), Currencies.usd(), publishedFixing),
                today, today);
        checkClose("pricer.fxRate(reset)", pricer.fxRate(reset),
                publishedFixing, 1.0e-12);

        ExchangeRateManager.instance().clear();
        Settings.instance.setEnforcesTodaysHistoricFixings(true);
        assertThrows(IllegalArgumentException.class,
                () -> pricer.fxRate(reset));

        checkBoostErrors();
    }

    @Test
    public void testFxResetCouponUpdates() {
        message("Testing FX-reset coupon notifications and deep updates...");

        Date today = new Date(1, Month.JULY, 2024);
        Settings.instance.evaluationDate().equal(today);

        RelinkableHandle<YieldTermStructure> forecastCurve =
                new RelinkableHandle<>();
        forecastCurve.linkTo(flatCurve(today, 0.01).currentLink(), true);
        IborIndex index = new Euribor(new Period(3, TimeUnit.MONTHS),
                forecastCurve);
        Calendar calendar = new Target();
        Date start = calendar.advance(today, 2, TimeUnit.DAYS);
        Schedule schedule = new Schedule(start,
                start.add(new Period(3, TimeUnit.MONTHS)),
                new Period(3, TimeUnit.MONTHS), calendar,
                BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        List<CashFlow> leg = new IborLeg(schedule, index)
                .withNotionals(1.0).leg();
        FloatingRateCoupon underlying;
        if (leg.get(0) instanceof FloatingRateCoupon coupon)
            underlying = coupon;
        else
            underlying = null;
        assertNotNull(underlying);

        FxResetCoupon coupon = new FxResetCoupon(underlying, 1000000.0,
                new FxReset(start, start));
        SimpleQuote spotQuote = new SimpleQuote(1.10);
        DiscountingFxResetPricer fxResetPricer =
                new DiscountingFxResetPricer(
                        Currencies.usd(), Currencies.eur(), forecastCurve,
                        forecastCurve, new Handle<>(spotQuote, true), false,
                        null);
        coupon.setFxResetPricer(fxResetPricer);
        coupon.forwardFirstNotificationOnly();

        // Make the wrapper calculated, then verify that both pricer and
        // underlying coupon changes are forwarded even in
        // first-notification-only mode.
        coupon.amount();
        Flag flag = new Flag();
        flag.registerWith(coupon);
        spotQuote.setValue(1.11);
        assertTrue(flag.isUp());

        flag.lower();
        coupon.amount();
        forecastCurve.linkTo(flatCurve(today, 0.02).currentLink(), true);
        assertTrue(flag.isUp());

        coupon.rate();
        underlying.rate();
        assertTrue(coupon.isCalculated());
        assertTrue(underlying.isCalculated());
        coupon.deepUpdate();
        assertFalse(coupon.isCalculated());
        assertFalse(underlying.isCalculated());
    }

    @Test
    public void testKnownFxResetBeforeAccrualStart() {
        message("Testing that an FX reset fixed before accrual start uses "
                + "its fixing...");

        Date today = new Date(5, Month.JULY, 2024);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.05);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);

        Date start = new Date(8, Month.JULY, 2024);
        Schedule sch = new Schedule(start,
                start.add(new Period(6, TimeUnit.MONTHS)),
                new Period(3, TimeUnit.MONTHS), new Target(),
                BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        Calendar fxCalendar = new JointCalendar(new Target(),
                new UnitedStates(UnitedStates.Market.Settlement),
                JointCalendar.Rule.JoinHolidays);
        FxResetConvention fxResetConvention = new FxResetConvention(2, fxCalendar);
        Date fxFixingDate = new Date(3, Month.JULY, 2024);
        double fixedFx = 1.25;
        ExchangeRateManager.instance().add(new ExchangeRate(
                        Currencies.eur(), Currencies.usd(), fixedFx),
                fxFixingDate, fxFixingDate);

        Date eurFixingDate = eurIndex.fixingDate(start);
        if (eurFixingDate.serialNumber() < today.serialNumber())
            eurIndex.addFixing(eurFixingDate, 0.01, false);
        Date usdFixingDate = usdIndex.fixingDate(start);
        if (usdFixingDate.serialNumber() < today.serialNumber())
            usdIndex.addFixing(usdFixingDate, 0.05, false);

        double eurNominal = 10000000.0;
        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                eurNominal, Currencies.eur(), sch, eurIndex, 0.0, 1.0,
                eurNominal * 1.10, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                /*isFxBaseCurrencyLegResettable=*/false,
                fxResetConvention.fixingDays(),
                fxResetConvention.fixingCalendar(),
                0, 0, BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING, false, null, false, 0,
                RateAveraging.Compound, false, null, false, 0,
                RateAveraging.Compound, false, Optional.empty(),
                new StubIndexSelection(), new StubIndexSelection());
        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                makeQuoteHandle(1.10)));
        assertDoesNotThrow(swap::NPV);

        FxResetCoupon firstCoupon = null;
        for (CashFlow cf : swap.resettingLeg()) {
            if (cf instanceof FxResetCoupon coupon) {
                firstCoupon = coupon;
                break;
            }
        }
        assertNotNull(firstCoupon);
        assertSameDate(fxFixingDate, firstCoupon.fxResetDate());
        assertSameDate(start, firstCoupon.fxResetValueDate());
        FxResetCashFlows.setFxResetPricer(swap.resettingLeg(),
                new DiscountingFxResetPricer(
                        Currencies.eur(), Currencies.usd(), eurCurve, usdCurve,
                        makeQuoteHandle(1.10), true, null));
        checkClose("firstCoupon.nominal()", firstCoupon.nominal(),
                eurNominal * fixedFx, 1.0e-10);

        checkBoostErrors();
    }

    @Test
    public void testResettableLegCashFlowsMatchLegResults() {
        message("Testing that enumerating the resettable leg's cash flows "
                + "reproduces the leg NPV and the FX-reset notionals...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        Date start = cal.advance(today, 2, TimeUnit.DAYS);
        Date end = start.add(new Period(5, TimeUnit.YEARS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());

        double usdNominal = 10000000.0;
        double spotFx = 1.10; // USD per EUR

        // Base USD (constant notional), quote EUR (resettable leg).
        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / spotFx, Currencies.eur(), sch, eurIndex, 10.0e-4,
                1.0, /*isFxBaseCurrencyLegResettable=*/false);
        assertTrue(swap.fxResetFixingCalendar().empty());
        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                makeQuoteHandle(spotFx)));

        int resettingLegNo = swap.resettingLegIndex();
        double legNpv = swap.inCcyLegNPV(resettingLegNo); // triggers calculation
        FxResetCashFlows.setFxResetPricer(swap.leg(resettingLegNo),
                new DiscountingFxResetPricer(
                        Currencies.usd(), Currencies.eur(), usdCurve, eurCurve,
                        makeQuoteHandle(spotFx), false, null));

        // With the same pricer assigned explicitly, enumerating and
        // discounting the live leg's cash flows must reproduce the engine's
        // in-currency leg NPV.
        double npv = 0.0;
        int couponCount = 0;
        int exchangeCount = 0;
        for (CashFlow cf : swap.leg(resettingLegNo)) {
            npv += cf.amount() * eurCurve.currentLink().discount(cf.date());
            if (cf instanceof FxResetCoupon coupon) {
                ++couponCount;
                // The nominal is the constant-leg notional converted at the
                // forward FX rate (EUR per USD) of the period's reset date.
                Date reset = coupon.fxResetDate();
                double expected = usdNominal * (1.0 / spotFx)
                        * usdCurve.currentLink().discount(reset)
                        / eurCurve.currentLink().discount(reset);
                checkClose("coupon.nominal()", coupon.nominal(), expected,
                        1.0e-8);
            } else if (cf instanceof FxResetNotionalExchange) {
                ++exchangeCount;
            } else {
                boostErrors.add(
                        "unexpected cash-flow type on the resettable leg");
            }
        }

        assertEquals(couponCount + 1, exchangeCount);
        checkSmall("npv - legNpv", npv - legNpv, 1.0e-8 * usdNominal);

        checkBoostErrors();
    }

    @Test
    public void testSameDayResetUsesSpot() {
        message("Testing that a reset on the curve reference date uses spot "
                + "FX...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        Schedule sch = new Schedule(today,
                today.add(new Period(3, TimeUnit.MONTHS)),
                new Period(3, TimeUnit.MONTHS), cal,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        double usdNominal = 10000000.0;
        double spotFx = 1.10;
        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / spotFx, Currencies.eur(), sch, eurIndex, 0.0, 1.0,
                /*isFxBaseCurrencyLegResettable=*/false);

        for (int legNo = 0; legNo < 2; ++legNo)
            for (CashFlow cf : swap.leg(legNo))
                if (cf instanceof FloatingRateCoupon coupon) {
                    Date fixingDate = coupon.fixingDate();
                    if (fixingDate.serialNumber() < today.serialNumber())
                        coupon.index().addFixing(fixingDate,
                                legNo == 0 ? 0.02 : 0.01, true);
                }

        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                makeQuoteHandle(spotFx)));
        assertDoesNotThrow(swap::NPV);
    }

    @Test
    public void testFxSettlementAndNpvDateConsistency() {
        message("Testing FX-settlement carry, NPV-date conversion, and scalar "
                + "discount...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.03);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        Date start = cal.advance(today, 2, TimeUnit.DAYS);
        Date end = start.add(new Period(2, TimeUnit.YEARS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        double usdNominal = 10000000.0;
        double referenceSpot = 1.10;

        MtMCrossCurrencyBasisSwap referenceSwap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / referenceSpot, Currencies.eur(), sch, eurIndex,
                15.0e-4, 1.0, /*isFxBaseCurrencyLegResettable=*/false);
        referenceSwap.setPricingEngine(
                new DiscountingMtMCrossCurrencyBasisSwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        makeQuoteHandle(referenceSpot)));
        double referenceNpv = referenceSwap.NPV();

        Date fxSettlementDate = cal.advance(today, 6, TimeUnit.MONTHS);
        double settlementFx = referenceSpot
                * eurCurve.currentLink().discount(fxSettlementDate)
                / usdCurve.currentLink().discount(fxSettlementDate);
        MtMCrossCurrencyBasisSwap settlementSwap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / referenceSpot, Currencies.eur(), sch, eurIndex,
                15.0e-4, 1.0, /*isFxBaseCurrencyLegResettable=*/false);
        settlementSwap.setPricingEngine(
                new DiscountingMtMCrossCurrencyBasisSwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        makeQuoteHandle(settlementFx), Optional.empty(),
                        new Date(), new Date(), fxSettlementDate));

        double tolerance = 1.0e-10 * usdNominal;
        checkSmall("settlementSwap.NPV() - referenceNpv",
                settlementSwap.NPV() - referenceNpv, tolerance);

        Date npvDate = cal.advance(today, 9, TimeUnit.MONTHS);
        MtMCrossCurrencyBasisSwap forwardNpvSwap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / referenceSpot, Currencies.eur(), sch, eurIndex,
                15.0e-4, 1.0, /*isFxBaseCurrencyLegResettable=*/false);
        forwardNpvSwap.setPricingEngine(
                new DiscountingMtMCrossCurrencyBasisSwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        makeQuoteHandle(referenceSpot), Optional.empty(),
                        new Date(), npvDate, new Date()));
        double domesticNpvDateDiscount = usdCurve.currentLink().discount(npvDate);
        checkSmall("forwardNpvSwap.NPV()*domesticNpvDateDiscount - referenceNpv",
                forwardNpvSwap.NPV() * domesticNpvDateDiscount - referenceNpv,
                tolerance);
        checkClose("forwardNpvSwap.npvDateDiscount()",
                forwardNpvSwap.npvDateDiscount(), domesticNpvDateDiscount,
                1.0e-10);

        checkBoostErrors();
    }

    @Test
    public void testSeasonedResetPeriodNeedsExchangeRate() {
        message("Testing that an already-started MtM reset period requires a "
                + "stored exchange rate...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        Schedule sch = new Schedule(new Date(11, Month.AUGUST, 2018),
                new Date(11, Month.FEBRUARY, 2019),
                new Period(3, TimeUnit.MONTHS), cal,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        double usdNominal = 10000000.0;
        double spotFx = 1.10;
        double eurNominal = usdNominal / spotFx;

        DiscountingMtMCrossCurrencyBasisSwapEngine engine =
                new DiscountingMtMCrossCurrencyBasisSwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        makeQuoteHandle(spotFx));

        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                eurNominal, Currencies.eur(), sch, eurIndex, 0.0, 1.0,
                /*isFxBaseCurrencyLegResettable=*/true);
        swap.setPricingEngine(engine);

        assertThrows(IllegalArgumentException.class, swap::NPV);
    }

    @Test
    public void testSeasonedTriangulatedResetMatchesConstantNotional() {
        message("Testing that an in-progress MtM reset obtained by "
                + "triangulation prices identically to the equivalent "
                + "constant-notional swap built from the realised reset "
                + "notional...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        // A single 3M period that started a month ago: the only period is in
        // progress, so its reset notional is fully determined by the realised
        // FX fixing and the swap is economically a constant-notional swap with
        // that EUR notional.
        Date start = cal.advance(today, -1, TimeUnit.MONTHS);
        Date end = start.add(new Period(3, TimeUnit.MONTHS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        double usdNominal = 10000000.0;
        double spotFx = 1.10; // USD per EUR
        double eurBasis = 25 * 1.0e-4; // basis on the resettable EUR leg
        double realisedFx = 0.92; // realised EUR per USD at the past reset

        MtMCrossCurrencyBasisSwap mtm = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / spotFx, Currencies.eur(), sch, eurIndex, eurBasis,
                1.0, /*isFxBaseCurrencyLegResettable=*/false);

        // Seed the realised rate fixings (both legs) and the realised FX reset.
        for (int legNo = 0; legNo < 2; ++legNo)
            for (CashFlow cf : mtm.leg(legNo))
                if (cf instanceof FloatingRateCoupon frc) {
                    Date fd = frc.fixingDate();
                    if (fd.serialNumber() <= today.serialNumber())
                        frc.index().addFixing(fd,
                                legNo == 0 ? 0.021 : 0.012, true);
                }
        for (CashFlow cf : mtm.resettingLeg())
            if (cf instanceof Coupon cpn) {
                Date reset = cpn.accrualStartDate();
                if (reset.serialNumber() <= today.serialNumber()) {
                    double usdGbp = 0.80;
                    ExchangeRateManager.instance().add(new ExchangeRate(
                                    Currencies.usd(), Currencies.gbp(), usdGbp),
                            reset, reset);
                    ExchangeRateManager.instance().add(new ExchangeRate(
                                    Currencies.gbp(), Currencies.eur(),
                                    realisedFx / usdGbp),
                            reset, reset);
                }
            }

        Handle<Quote> spot = makeQuoteHandle(spotFx);
        mtm.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve, spot));

        // Reference: constant-notional swap whose EUR notional is the realised
        // reset notional (usdNominal * realisedFx).
        double realisedEurNotional = usdNominal * realisedFx;
        ConstNotionalCrossCurrencyBasisSwap ref =
                new ConstNotionalCrossCurrencyBasisSwap(
                        usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                        realisedEurNotional, Currencies.eur(), sch, eurIndex,
                        eurBasis, 1.0);
        ref.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        spot));

        double tol = 1.0e-6 * usdNominal;
        double diff = Math.abs(mtm.NPV() - ref.NPV());
        if (diff > tol)
            boostErrors.add(
                    "seasoned MtM reset does not match the equivalent "
                            + "constant-notional swap\n"
                            + "    MtM NPV:        "
                            + String.format("%.12g", mtm.NPV()) + "\n"
                            + "    const-not. NPV: "
                            + String.format("%.12g", ref.NPV()) + "\n"
                            + "    difference:     "
                            + String.format("%.12g", diff) + "\n");

        checkBoostErrors();
    }

    @Test
    public void testSeasonedEurUsdMarketExchangeRate() {
        message("Testing a seasoned EURUSD MtM swap (exchange rate stored as "
                + "USD per EUR, the market convention) reprices to the "
                + "equivalent constant-notional swap...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);

        Calendar cal = new Target();
        // a single in-progress 3M period (started a month ago)
        Date start = cal.advance(today, -1, TimeUnit.MONTHS);
        Date end = start.add(new Period(3, TimeUnit.MONTHS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        double eurNotional = 10000000.0;
        double basis = 20 * 1.0e-4; // on the EUR (base, constant) leg
        double marketFx = 1.10; // EURUSD market convention: USD per EUR

        // base = EUR (constant), quote = USD (resettable); reset notional =
        // EUR notional * USD per EUR.
        double realizedUsdNotional = eurNotional * marketFx;
        MtMCrossCurrencyBasisSwap mtm = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                eurNotional, Currencies.eur(), sch, eurIndex, basis, 1.0,
                realizedUsdNotional, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                /*isFxBaseCurrencyLegResettable=*/false);

        for (int legNo = 0; legNo < 2; ++legNo)
            for (CashFlow cf : mtm.leg(legNo))
                if (cf instanceof FloatingRateCoupon frc) {
                    Date fd = frc.fixingDate();
                    if (fd.serialNumber() <= today.serialNumber())
                        frc.index().addFixing(fd,
                                legNo == 0 ? 0.011 : 0.021, true);
                }
        for (CashFlow cf : mtm.resettingLeg())
            if (cf instanceof Coupon cpn) {
                Date reset = cpn.accrualStartDate();
                if (reset.serialNumber() <= today.serialNumber())
                    ExchangeRateManager.instance().add(new ExchangeRate(
                                    Currencies.eur(), Currencies.usd(),
                                    marketFx),
                            reset, reset);
            }

        // USD per EUR = domestic(USD) per foreign(EUR).
        Handle<Quote> spot = makeQuoteHandle(marketFx);
        mtm.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve, spot));

        ConstNotionalCrossCurrencyBasisSwap ref =
                new ConstNotionalCrossCurrencyBasisSwap(
                        eurNotional, Currencies.eur(), sch, eurIndex, basis, 1.0,
                        realizedUsdNotional, Currencies.usd(), sch, usdIndex,
                        0.0, 1.0);
        ref.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        spot));

        double tol = 1.0e-6 * realizedUsdNotional;
        double diff = Math.abs(mtm.NPV() - ref.NPV());
        if (diff > tol)
            boostErrors.add(
                    "seasoned EURUSD MtM does not match the constant-notional "
                            + "reference\n"
                            + "    MtM NPV: "
                            + String.format("%.12g", mtm.NPV()) + "\n"
                            + "    ref NPV: "
                            + String.format("%.12g", ref.NPV()) + "\n"
                            + "    diff:    "
                            + String.format("%.12g", diff) + "\n");

        checkBoostErrors();
    }

    @Test
    public void testSeasonedUsdJpyMarketExchangeRate() {
        message("Testing a seasoned USDJPY MtM swap (exchange rate stored as "
                + "JPY per USD, the market convention) reprices to the "
                + "equivalent constant-notional swap...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> jpyCurve = flatCurve(today, 0.001);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex jpyIndex = new JPYLibor(new Period(3, TimeUnit.MONTHS), jpyCurve);

        Calendar cal = new Target();
        Date start = cal.advance(today, -1, TimeUnit.MONTHS);
        Date end = start.add(new Period(3, TimeUnit.MONTHS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        double jpyNotional = 1500000000.0;
        double basis = 15 * 1.0e-4; // on the JPY (quote, constant) leg
        double marketFx = 150.0; // USDJPY market convention: JPY per USD

        // base = USD (resettable), quote = JPY (constant); reset notional =
        // JPY notional * USD per JPY.
        double realizedUsdNotional = jpyNotional / marketFx;
        MtMCrossCurrencyBasisSwap mtm = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                realizedUsdNotional, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                jpyNotional, Currencies.jpy(), sch, jpyIndex, basis, 1.0,
                /*isFxBaseCurrencyLegResettable=*/true);

        for (int legNo = 0; legNo < 2; ++legNo)
            for (CashFlow cf : mtm.leg(legNo))
                if (cf instanceof FloatingRateCoupon frc) {
                    Date fd = frc.fixingDate();
                    if (fd.serialNumber() <= today.serialNumber())
                        frc.index().addFixing(fd,
                                legNo == 0 ? 0.021 : 0.0005, true);
                }
        for (CashFlow cf : mtm.resettingLeg())
            if (cf instanceof Coupon cpn) {
                Date reset = cpn.accrualStartDate();
                if (reset.serialNumber() <= today.serialNumber())
                    ExchangeRateManager.instance().add(new ExchangeRate(
                                    Currencies.usd(), Currencies.jpy(),
                                    marketFx),
                            reset, reset);
            }

        // JPY per USD = domestic(JPY) per foreign(USD).
        Handle<Quote> spot = makeQuoteHandle(marketFx);
        mtm.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.jpy(), jpyCurve, Currencies.usd(), usdCurve, spot));

        ConstNotionalCrossCurrencyBasisSwap ref =
                new ConstNotionalCrossCurrencyBasisSwap(
                        realizedUsdNotional, Currencies.usd(), sch, usdIndex,
                        0.0, 1.0, jpyNotional, Currencies.jpy(), sch, jpyIndex,
                        basis, 1.0);
        ref.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.jpy(), jpyCurve, Currencies.usd(), usdCurve,
                        spot));

        double tol = 1.0e-6 * jpyNotional;
        double diff = Math.abs(mtm.NPV() - ref.NPV());
        if (diff > tol)
            boostErrors.add(
                    "seasoned USDJPY MtM does not match the constant-notional "
                            + "reference\n"
                            + "    MtM NPV: "
                            + String.format("%.12g", mtm.NPV()) + "\n"
                            + "    ref NPV: "
                            + String.format("%.12g", ref.NPV()) + "\n"
                            + "    diff:    "
                            + String.format("%.12g", diff) + "\n");

        checkBoostErrors();
    }

    @Test
    public void testSeasonedOvernightLegsMatchConstantNotional() {
        message("Testing that a seasoned MtM swap on overnight indices "
                + "reprices to the equivalent constant-notional swap and "
                + "accrues like its underlying overnight coupon...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        OvernightIndex usdIndex = new Sofr(usdCurve);
        OvernightIndex eurIndex = new Estr(eurCurve);

        Calendar cal = new Target();
        // a single in-progress 3M period (started a month ago)
        Date start = cal.advance(today, -1, TimeUnit.MONTHS);
        Date end = start.add(new Period(3, TimeUnit.MONTHS));
        Schedule sch = new Schedule(start, end, new Period(3, TimeUnit.MONTHS),
                cal, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        double usdNominal = 10000000.0;
        double spotFx = 1.10; // USD per EUR
        double eurBasis = 25 * 1.0e-4; // basis on the resettable EUR leg
        double realisedFx = 0.92; // realised EUR per USD at the past reset

        // Seed the realised overnight fixings up to today.
        for (OvernightIndex index : new OvernightIndex[]{usdIndex, eurIndex}) {
            double fixing = index == usdIndex ? 0.021 : 0.012;
            for (Date d = start; d.serialNumber() < today.serialNumber();
                 d = d.add(1))
                if (index.fixingCalendar().isBusinessDay(d))
                    index.addFixing(d, fixing, true);
        }
        ExchangeRateManager.instance().add(new ExchangeRate(
                        Currencies.usd(), Currencies.eur(), realisedFx),
                start, start);

        Handle<Quote> spot = makeQuoteHandle(spotFx);
        MtMCrossCurrencyBasisSwap mtm = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / spotFx, Currencies.eur(), sch, eurIndex, eurBasis,
                1.0, /*isFxBaseCurrencyLegResettable=*/false);
        mtm.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve, spot));

        double realisedEurNotional = usdNominal * realisedFx;
        ConstNotionalCrossCurrencyBasisSwap ref =
                new ConstNotionalCrossCurrencyBasisSwap(
                        usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                        realisedEurNotional, Currencies.eur(), sch, eurIndex,
                        eurBasis, 1.0);
        ref.setPricingEngine(
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                        spot));

        double tol = 1.0e-6 * usdNominal;
        checkSmall("mtm.NPV() - ref.NPV()", mtm.NPV() - ref.NPV(), tol);

        // The FX-resetting coupon must accrue like the reference
        // constant-notional coupon built on the realised reset notional: only
        // the overnight fixings realised so far compound into the accrued
        // amount.
        FxResetCoupon mtmCoupon = null;
        for (CashFlow cf : mtm.resettingLeg())
            if (cf instanceof FxResetCoupon coupon)
                mtmCoupon = coupon;
        Coupon refCoupon = null;
        for (CashFlow cf : ref.leg(1))
            if (cf instanceof Coupon coupon)
                refCoupon = coupon;
        assertTrue(mtmCoupon != null && refCoupon != null);
        FxResetCashFlows.setFxResetPricer(mtm.resettingLeg(),
                new DiscountingFxResetPricer(
                        Currencies.usd(), Currencies.eur(), usdCurve, eurCurve,
                        spot, false, null));
        checkClose("mtmCoupon.nominal()", mtmCoupon.nominal(),
                refCoupon.nominal(), 1.0e-8);
        checkClose("mtmCoupon.accruedAmount(today)",
                mtmCoupon.accruedAmount(today),
                refCoupon.accruedAmount(today), 1.0e-8);
        checkClose("mtmCoupon.amount()", mtmCoupon.amount(),
                refCoupon.amount(), 1.0e-8);

        checkBoostErrors();
    }

    @Test
    public void testResetExchangePaymentDates() {
        message("Testing initial, interim and final reset-exchange payment "
                + "dates...");

        Date today = new Date(11, Month.SEPTEMBER, 2018);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCurve = flatCurve(today, 0.02);
        Handle<YieldTermStructure> eurCurve = flatCurve(today, 0.01);
        IborIndex usdIndex = new USDLibor(new Period(3, TimeUnit.MONTHS), usdCurve);
        IborIndex eurIndex = new Euribor(new Period(3, TimeUnit.MONTHS), eurCurve);

        Calendar cal = new Target();
        // Unadjusted schedule with period-end dates falling on weekends: the
        // coupons are lagged, while principal exchanges remain on the
        // effective and maturity dates adjusted with the explicit payment
        // convention.
        Date start = new Date(15, Month.SEPTEMBER, 2018); // a Saturday
        Schedule sch = new Schedule(start,
                start.add(new Period(1, TimeUnit.YEARS)),
                new Period(3, TimeUnit.MONTHS), cal,
                BusinessDayConvention.UNADJUSTED,
                BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        double usdNominal = 10000000.0;
        double spotFx = 1.10;
        MtMCrossCurrencyBasisSwap swap = new MtMCrossCurrencyBasisSwap(
                MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                usdNominal, Currencies.usd(), sch, usdIndex, 0.0, 1.0,
                usdNominal / spotFx, Currencies.eur(), sch, eurIndex, 0.0, 1.0,
                /*isFxBaseCurrencyLegResettable=*/false,
                /*fxResetFixingDays=*/0, /*fxResetFixingCalendar=*/new Calendar() {
                },
                /*fxBasePaymentLag=*/2, /*fxQuotePaymentLag=*/2,
                /*fxBasePaymentConvention=*/BusinessDayConvention.PRECEDING,
                /*fxQuotePaymentConvention=*/BusinessDayConvention.PRECEDING,
                false, null, false, 0, RateAveraging.Compound,
                false, null, false, 0, RateAveraging.Compound,
                false, Optional.empty(), new StubIndexSelection(),
                new StubIndexSelection());
        swap.setPricingEngine(new DiscountingMtMCrossCurrencyBasisSwapEngine(
                Currencies.usd(), usdCurve, Currencies.eur(), eurCurve,
                makeQuoteHandle(spotFx)));
        assertDoesNotThrow(swap::NPV);

        List<FxResetNotionalExchange> exchanges = new ArrayList<>();
        List<Coupon> coupons = new ArrayList<>();
        for (CashFlow cf : swap.leg(swap.resettingLegIndex())) {
            if (cf instanceof FxResetNotionalExchange exchange)
                exchanges.add(exchange);
            else if (cf instanceof Coupon coupon)
                coupons.add(coupon);
        }

        assertEquals(coupons.size() + 1, exchanges.size());
        assertSameDate(cal.adjust(start, BusinessDayConvention.PRECEDING),
                exchanges.get(0).date());
        assertSameDate(cal.adjust(start.add(new Period(1, TimeUnit.YEARS)),
                        BusinessDayConvention.PRECEDING),
                exchanges.get(exchanges.size() - 1).date());

        for (int i = 1; i + 1 < exchanges.size(); ++i) {
            assertTrue(exchanges.get(i).currentReset().isPresent());
            assertSameDate(exchanges.get(i).currentReset().get().valueDate(),
                    exchanges.get(i).date());
        }

        List<CashFlow> constantLeg = swap.leg(swap.constantLegIndex());
        List<SimpleCashFlow> constantNotionalExchanges = new ArrayList<>();
        for (CashFlow cf : constantLeg)
            if (cf instanceof SimpleCashFlow exchange)
                constantNotionalExchanges.add(exchange);
        assertEquals(2, constantNotionalExchanges.size());
        // Both legs exchange notionals on the same business dates, even when
        // the unadjusted schedule dates fall on a weekend.
        assertSameDate(constantNotionalExchanges.get(0).date(),
                exchanges.get(0).date());
        assertSameDate(constantNotionalExchanges.get(1).date(),
                exchanges.get(exchanges.size() - 1).date());
        assertNotEquals(coupons.get(coupons.size() - 1).date().serialNumber(),
                exchanges.get(exchanges.size() - 1).date().serialNumber());

        checkBoostErrors();
    }

    /** Test-local port of the official {@code Flag} observer utility. */
    private static final class Flag implements Observer {
        private boolean up_ = false;
        private final Set<Observable> observables_ = new HashSet<>();

        public void raise() {
            up_ = true;
        }

        public void lower() {
            up_ = false;
        }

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
