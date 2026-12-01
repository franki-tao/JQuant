package instruments;

import jquant.Handle;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.Currencies;
import jquant.indexes.GBPLibor;
import jquant.indexes.IndexManager;
import jquant.indexes.Sofr;
import jquant.indexes.Sonia;
import jquant.indexes.USDLibor;
import jquant.instruments.ConstNotionalCrossCurrencyBasisSwap;
import jquant.patterns.Observer;
import jquant.pricingengines.swap.DiscountingConstNotionalCrossCurrencySwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.DiscountCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/constnotionalcrosscurrencybasisswap.cpp}
 * tests (suite {@code ConstNotionalCrossCurrencyBasisSwapTest}).
 */
public class ConstNotionalCrossCurrencyBasisSwapTest {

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

    /** Official {@code CHECK_XCCY_SWAP_RESULT}: absolute comparison. */
    private void checkXccySwapResult(String what, double calculated,
                                     double expected, double tolerance) {
        if (Math.abs(calculated - expected) > tolerance)
            boostErrors.add("Failed to reproduce " + what + ":"
                    + "\n    expected:   " + num(expected)
                    + "\n    calculated: " + num(calculated)
                    + "\n    error:      " + num(Math.abs(calculated - expected)));
    }

    private static String num(double value) {
        return String.format("%.12g", value);
    }

    private static Handle<Quote> makeQuoteHandle(double value) {
        return new Handle<>(new SimpleQuote(value), true);
    }

    private static Handle<YieldTermStructure> curve(List<Date> dates,
                                                    double[] dfs) {
        return new Handle<>(new DiscountCurve(dates, dfs, new Actual365Fixed()),
                true);
    }

    // ------------------------------------------------------------------
    // Official curves, transcribed verbatim.
    // ------------------------------------------------------------------

    static Handle<YieldTermStructure> USDDiscountCurve() {
        List<Date> dates = new ArrayList<>();
        double[] dfs = new double[27];

        dates.add(new Date(11, Month.SEPTEMBER, 2018));
        dfs[0] = 1;
        dates.add(new Date(14, Month.SEPTEMBER, 2018));
        dfs[1] = 0.99994666951096;
        dates.add(new Date(20, Month.SEPTEMBER, 2018));
        dfs[2] = 0.999627719221066;
        dates.add(new Date(27, Month.SEPTEMBER, 2018));
        dfs[3] = 0.999254084816959;
        dates.add(new Date(4, Month.OCTOBER, 2018));
        dfs[4] = 0.998837020905631;
        dates.add(new Date(15, Month.OCTOBER, 2018));
        dfs[5] = 0.998176132423265;
        dates.add(new Date(13, Month.NOVEMBER, 2018));
        dfs[6] = 0.99644587210048;
        dates.add(new Date(13, Month.DECEMBER, 2018));
        dfs[7] = 0.994644668243218;
        dates.add(new Date(14, Month.JANUARY, 2019));
        dfs[8] = 0.992596634984033;
        dates.add(new Date(13, Month.FEBRUARY, 2019));
        dfs[9] = 0.990636503861861;
        dates.add(new Date(13, Month.MARCH, 2019));
        dfs[10] = 0.988809127958345;
        dates.add(new Date(13, Month.JUNE, 2019));
        dfs[11] = 0.982417991680868;
        dates.add(new Date(13, Month.SEPTEMBER, 2019));
        dfs[12] = 0.975723193871552;
        dates.add(new Date(13, Month.MARCH, 2020));
        dfs[13] = 0.96219213956104;
        dates.add(new Date(14, Month.SEPTEMBER, 2020));
        dfs[14] = 0.948588232418325;
        dates.add(new Date(13, Month.SEPTEMBER, 2021));
        dfs[15] = 0.92279636773464;
        dates.add(new Date(13, Month.SEPTEMBER, 2022));
        dfs[16] = 0.898345201557914;
        dates.add(new Date(13, Month.SEPTEMBER, 2023));
        dfs[17] = 0.874715322269088;
        dates.add(new Date(15, Month.SEPTEMBER, 2025));
        dfs[18] = 0.828658611114833;
        dates.add(new Date(13, Month.SEPTEMBER, 2028));
        dfs[19] = 0.763030152740947;
        dates.add(new Date(13, Month.SEPTEMBER, 2030));
        dfs[20] = 0.722238847877756;
        dates.add(new Date(13, Month.SEPTEMBER, 2033));
        dfs[21] = 0.664460629674362;
        dates.add(new Date(13, Month.SEPTEMBER, 2038));
        dfs[22] = 0.580288693473926;
        dates.add(new Date(14, Month.SEPTEMBER, 2043));
        dfs[23] = 0.510857007600479;
        dates.add(new Date(14, Month.SEPTEMBER, 2048));
        dfs[24] = 0.44941525649436;
        dates.add(new Date(13, Month.SEPTEMBER, 2058));
        dfs[25] = 0.352389176933952;
        dates.add(new Date(13, Month.SEPTEMBER, 2068));
        dfs[26] = 0.28183300653329;

        return curve(dates, dfs);
    }

    static Handle<YieldTermStructure> USDProjectionCurve() {
        List<Date> dates = new ArrayList<>();
        double[] dfs = new double[25];

        dates.add(new Date(11, Month.SEPTEMBER, 2018));
        dfs[0] = 1;
        dates.add(new Date(13, Month.DECEMBER, 2018));
        dfs[1] = 0.994134145990132;
        dates.add(new Date(19, Month.DECEMBER, 2018));
        dfs[2] = 0.993695776146116;
        dates.add(new Date(20, Month.MARCH, 2019));
        dfs[3] = 0.987047992958673;
        dates.add(new Date(19, Month.JUNE, 2019));
        dfs[4] = 0.980016364694049;
        dates.add(new Date(18, Month.SEPTEMBER, 2019));
        dfs[5] = 0.972708376777628;
        dates.add(new Date(18, Month.DECEMBER, 2019));
        dfs[6] = 0.965277162951128;
        dates.add(new Date(18, Month.MARCH, 2020));
        dfs[7] = 0.957799302363697;
        dates.add(new Date(14, Month.SEPTEMBER, 2020));
        dfs[8] = 0.943264331984248;
        dates.add(new Date(13, Month.SEPTEMBER, 2021));
        dfs[9] = 0.914816470778467;
        dates.add(new Date(13, Month.SEPTEMBER, 2022));
        dfs[10] = 0.88764714641623;
        dates.add(new Date(13, Month.SEPTEMBER, 2023));
        dfs[11] = 0.861475671008934;
        dates.add(new Date(13, Month.SEPTEMBER, 2024));
        dfs[12] = 0.835944798717806;
        dates.add(new Date(15, Month.SEPTEMBER, 2025));
        dfs[13] = 0.810833947617338;
        dates.add(new Date(14, Month.SEPTEMBER, 2026));
        dfs[14] = 0.78631849267276;
        dates.add(new Date(13, Month.SEPTEMBER, 2027));
        dfs[15] = 0.762267648509673;
        dates.add(new Date(13, Month.SEPTEMBER, 2028));
        dfs[16] = 0.738613627359076;
        dates.add(new Date(13, Month.SEPTEMBER, 2029));
        dfs[17] = 0.715502378943932;
        dates.add(new Date(13, Month.SEPTEMBER, 2030));
        dfs[18] = 0.693380472578176;
        dates.add(new Date(13, Month.SEPTEMBER, 2033));
        dfs[19] = 0.631097994110912;
        dates.add(new Date(13, Month.SEPTEMBER, 2038));
        dfs[20] = 0.540797634630251;
        dates.add(new Date(14, Month.SEPTEMBER, 2043));
        dfs[21] = 0.465599237331079;
        dates.add(new Date(14, Month.SEPTEMBER, 2048));
        dfs[22] = 0.402119473746341;
        dates.add(new Date(13, Month.SEPTEMBER, 2058));
        dfs[23] = 0.303129773289934;
        dates.add(new Date(13, Month.SEPTEMBER, 2068));
        dfs[24] = 0.23210070222569;

        return curve(dates, dfs);
    }

    static Handle<YieldTermStructure> GBPDiscountCurve() {
        List<Date> dates = new ArrayList<>();
        double[] dfs = new double[27];

        dates.add(new Date(11, Month.SEPTEMBER, 2018));
        dfs[0] = 1;
        dates.add(new Date(14, Month.SEPTEMBER, 2018));
        dfs[1] = 0.99994666951096;
        dates.add(new Date(20, Month.SEPTEMBER, 2018));
        dfs[2] = 0.999627719221066;
        dates.add(new Date(27, Month.SEPTEMBER, 2018));
        dfs[3] = 0.999254084816959;
        dates.add(new Date(4, Month.OCTOBER, 2018));
        dfs[4] = 0.998837020905631;
        dates.add(new Date(15, Month.OCTOBER, 2018));
        dfs[5] = 0.998176132423265;
        dates.add(new Date(13, Month.NOVEMBER, 2018));
        dfs[6] = 0.99644587210048;
        dates.add(new Date(13, Month.DECEMBER, 2018));
        dfs[7] = 0.994644668243218;
        dates.add(new Date(14, Month.JANUARY, 2019));
        dfs[8] = 0.992596634984033;
        dates.add(new Date(13, Month.FEBRUARY, 2019));
        dfs[9] = 0.990636503861861;
        dates.add(new Date(13, Month.MARCH, 2019));
        dfs[10] = 0.988809127958345;
        dates.add(new Date(13, Month.JUNE, 2019));
        dfs[11] = 0.982417991680868;
        dates.add(new Date(13, Month.SEPTEMBER, 2019));
        dfs[12] = 0.975723193871552;
        dates.add(new Date(13, Month.MARCH, 2020));
        dfs[13] = 0.96219213956104;
        dates.add(new Date(14, Month.SEPTEMBER, 2020));
        dfs[14] = 0.948588232418325;
        dates.add(new Date(13, Month.SEPTEMBER, 2021));
        dfs[15] = 0.92279636773464;
        dates.add(new Date(13, Month.SEPTEMBER, 2022));
        dfs[16] = 0.898345201557914;
        dates.add(new Date(13, Month.SEPTEMBER, 2023));
        dfs[17] = 0.874715322269088;
        dates.add(new Date(15, Month.SEPTEMBER, 2025));
        dfs[18] = 0.828658611114833;
        dates.add(new Date(13, Month.SEPTEMBER, 2028));
        dfs[19] = 0.763030152740947;
        dates.add(new Date(13, Month.SEPTEMBER, 2030));
        dfs[20] = 0.722238847877756;
        dates.add(new Date(13, Month.SEPTEMBER, 2033));
        dfs[21] = 0.664460629674362;
        dates.add(new Date(13, Month.SEPTEMBER, 2038));
        dfs[22] = 0.580288693473926;
        dates.add(new Date(14, Month.SEPTEMBER, 2043));
        dfs[23] = 0.510857007600479;
        dates.add(new Date(14, Month.SEPTEMBER, 2048));
        dfs[24] = 0.44941525649436;
        dates.add(new Date(13, Month.SEPTEMBER, 2058));
        dfs[25] = 0.352389176933952;
        dates.add(new Date(13, Month.SEPTEMBER, 2068));
        dfs[26] = 0.28183300653329;

        return curve(dates, dfs);
    }

    static Handle<YieldTermStructure> GBPProjectionCurve() {
        List<Date> dates = new ArrayList<>();
        double[] dfs = new double[25];

        dates.add(new Date(11, Month.SEPTEMBER, 2018));
        dfs[0] = 1;
        dates.add(new Date(13, Month.DECEMBER, 2018));
        dfs[1] = 0.994134145990132;
        dates.add(new Date(19, Month.DECEMBER, 2018));
        dfs[2] = 0.993695776146116;
        dates.add(new Date(20, Month.MARCH, 2019));
        dfs[3] = 0.987047992958673;
        dates.add(new Date(19, Month.JUNE, 2019));
        dfs[4] = 0.980016364694049;
        dates.add(new Date(18, Month.SEPTEMBER, 2019));
        dfs[5] = 0.972708376777628;
        dates.add(new Date(18, Month.DECEMBER, 2019));
        dfs[6] = 0.965277162951128;
        dates.add(new Date(18, Month.MARCH, 2020));
        dfs[7] = 0.957799302363697;
        dates.add(new Date(14, Month.SEPTEMBER, 2020));
        dfs[8] = 0.943264331984248;
        dates.add(new Date(13, Month.SEPTEMBER, 2021));
        dfs[9] = 0.914816470778467;
        dates.add(new Date(13, Month.SEPTEMBER, 2022));
        dfs[10] = 0.88764714641623;
        dates.add(new Date(13, Month.SEPTEMBER, 2023));
        dfs[11] = 0.861475671008934;
        dates.add(new Date(13, Month.SEPTEMBER, 2024));
        dfs[12] = 0.835944798717806;
        dates.add(new Date(15, Month.SEPTEMBER, 2025));
        dfs[13] = 0.810833947617338;
        dates.add(new Date(14, Month.SEPTEMBER, 2026));
        dfs[14] = 0.78631849267276;
        dates.add(new Date(13, Month.SEPTEMBER, 2027));
        dfs[15] = 0.762267648509673;
        dates.add(new Date(13, Month.SEPTEMBER, 2028));
        dfs[16] = 0.738613627359076;
        dates.add(new Date(13, Month.SEPTEMBER, 2029));
        dfs[17] = 0.715502378943932;
        dates.add(new Date(13, Month.SEPTEMBER, 2030));
        dfs[18] = 0.693380472578176;
        dates.add(new Date(13, Month.SEPTEMBER, 2033));
        dfs[19] = 0.631097994110912;
        dates.add(new Date(13, Month.SEPTEMBER, 2038));
        dfs[20] = 0.540797634630251;
        dates.add(new Date(14, Month.SEPTEMBER, 2043));
        dfs[21] = 0.465599237331079;
        dates.add(new Date(14, Month.SEPTEMBER, 2048));
        dfs[22] = 0.402119473746341;
        dates.add(new Date(13, Month.SEPTEMBER, 2058));
        dfs[23] = 0.303129773289934;
        dates.add(new Date(13, Month.SEPTEMBER, 2068));
        dfs[24] = 0.23210070222569;

        return curve(dates, dfs);
    }

    // ------------------------------------------------------------------
    // Official helper functions.
    // ------------------------------------------------------------------

    private static ConstNotionalCrossCurrencyBasisSwap makeBasisXCCY(
            double spotFx, double GBPSpread) {
        // USD nominal
        double GBPNominal = 10000000.0;

        // Dates and calendars
        JointCalendar payCalendar = new JointCalendar(
                new UnitedStates(UnitedStates.Market.Settlement),
                new UnitedKingdom());
        Date referenceDate = Settings.instance.evaluationDate().Date();
        referenceDate = payCalendar.adjust(referenceDate);
        Date start = payCalendar.advance(referenceDate, 2, TimeUnit.DAYS);
        Date end = start.add(new Period(5, TimeUnit.YEARS));
        Schedule schedule = new Schedule(start, end,
                new Period(3, TimeUnit.MONTHS), payCalendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());

        // Indices
        USDLibor USDindex = new USDLibor(new Period(3, TimeUnit.MONTHS),
                USDProjectionCurve());
        GBPLibor GBPindex = new GBPLibor(new Period(3, TimeUnit.MONTHS),
                GBPProjectionCurve());

        // Create swap
        return new ConstNotionalCrossCurrencyBasisSwap(
                GBPNominal, Currencies.gbp(), schedule, GBPindex, GBPSpread,
                1.0, GBPNominal * spotFx, Currencies.usd(), schedule,
                USDindex, 0.0, 1.0);
    }

    private static ConstNotionalCrossCurrencyBasisSwap makeONBasisXCCY(
            double spotFx, double GBPSpread) {
        // USD nominal
        double GBPNominal = 10000000.0;

        // Dates and calendars
        JointCalendar payCalendar = new JointCalendar(
                new UnitedStates(UnitedStates.Market.Settlement),
                new UnitedKingdom());
        Date referenceDate = Settings.instance.evaluationDate().Date();
        referenceDate = payCalendar.adjust(referenceDate);
        Date start = payCalendar.advance(referenceDate, 2, TimeUnit.DAYS);
        Date end = start.add(new Period(5, TimeUnit.YEARS));
        Schedule schedule = new Schedule(start, end,
                new Period(3, TimeUnit.MONTHS), payCalendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());

        // Indices
        Sofr sofrIndex = new Sofr(USDProjectionCurve());
        Sonia soniaIndex = new Sonia(GBPProjectionCurve());

        // Create swap
        return new ConstNotionalCrossCurrencyBasisSwap(
                GBPNominal, Currencies.gbp(), schedule, soniaIndex, GBPSpread,
                1.0, GBPNominal * spotFx, Currencies.usd(), schedule,
                sofrIndex, 0.0, 1.0,
                0, // payPaymentLag
                0, // recPaymentLag
                false, // payCompoundSpread
                0, // payLookbackDays
                false, // payObservationShift
                3, // payLockoutDays
                RateAveraging.Compound, // payAveragingMethod
                false, // recCompoundSpread
                0, // recLookbackDays
                false, // recObservationShift
                2, // recLockoutDays
                RateAveraging.Compound, // recAveragingMethod
                false, // telescopicValueDates
                null, false, new StubIndexSelection(),
                new StubIndexSelection());
    }

    @Test
    public void testBasisXCCYSwapPricing() {
        message("Test cross-currency basis-swap pricing against known results...");

        SavedSettings backup = new SavedSettings();
        try {
            Settings.instance.evaluationDate()
                    .equal(new Date(11, Month.SEPTEMBER, 2018));

            // Create swap
            double spotFx = 1;
            double spread = 0;
            ConstNotionalCrossCurrencyBasisSwap xccy =
                    makeBasisXCCY(spotFx, spread);

            // Attach pricing engine
            Handle<Quote> fxSpotQuote = makeQuoteHandle(spotFx);
            DiscountingConstNotionalCrossCurrencySwapEngine engine =
                    new DiscountingConstNotionalCrossCurrencySwapEngine(
                            Currencies.usd(), USDDiscountCurve(),
                            Currencies.gbp(), GBPDiscountCurve(), fxSpotQuote);

            xccy.setPricingEngine(engine);

            // Check values
            double tol = 0.01;
            double expectedNPV = 0.0;

            checkXccySwapResult("NPV", xccy.NPV(), expectedNPV, tol);

            double expBps = -4670.170509677384; // cached value
            checkXccySwapResult("Leg 0 BPS", xccy.legBPS(0), expBps, tol);

            checkBoostErrors();
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testBasisONXCCYSwapPricing() {
        message("Test cross-currency overnight-index basis-swap pricing against known results...");

        SavedSettings backup = new SavedSettings();
        try {
            Settings.instance.evaluationDate()
                    .equal(new Date(11, Month.SEPTEMBER, 2018));

            // Create swap
            double spotFx = 1;
            double spread = 0;
            ConstNotionalCrossCurrencyBasisSwap xccy =
                    makeONBasisXCCY(spotFx, spread);

            // Attach pricing engine
            Handle<Quote> fxSpotQuote = makeQuoteHandle(spotFx);
            DiscountingConstNotionalCrossCurrencySwapEngine engine =
                    new DiscountingConstNotionalCrossCurrencySwapEngine(
                            Currencies.usd(), USDDiscountCurve(),
                            Currencies.gbp(), GBPDiscountCurve(), fxSpotQuote);

            xccy.setPricingEngine(engine);

            // Check values
            double tol = 0.01;
            double expectedNPV = 0.26367734931409;

            checkXccySwapResult("NPV", xccy.NPV(), expectedNPV, tol);

            double expBps = -4670.170509677384; // cached value
            checkXccySwapResult("Leg 0 BPS", xccy.legBPS(0), expBps, tol);

            checkBoostErrors();
        } finally {
            backup.restore();
        }
    }
}
