package instruments;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.SimpleCashFlow;
import jquant.cashflows.YoYInflationCoupon;
import jquant.cashflows.ZeroInflationCashFlow;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.AUCPI;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.EUHICP;
import jquant.indexes.inflation.EUHICPXT;
import jquant.indexes.inflation.UKHICP;
import jquant.indexes.inflation.UKRPI;
import jquant.indexes.inflation.USCPI;
import jquant.indexes.inflation.YYEUHICP;
import jquant.indexes.inflation.YYUKRPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.instruments.Swap;
import jquant.instruments.YearOnYearInflationSwap;
import jquant.instruments.ZeroCouponInflationSwap;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.Inflation;
import jquant.termstructures.inflation.InflationBootstrapHelper;
import jquant.termstructures.inflation.InflationGlobalBootstrap;
import jquant.termstructures.inflation.InterpolatedYoYInflationCurve;
import jquant.termstructures.inflation.InterpolatedZeroInflationCurve;
import jquant.termstructures.inflation.MultiplicativePriceSeasonality;
import jquant.termstructures.inflation.PiecewiseYoYInflationCurve;
import jquant.termstructures.inflation.PiecewiseZeroInflationCurve;
import jquant.termstructures.inflation.Seasonality;
import jquant.termstructures.inflation.YearOnYearInflationSwapHelper;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.termstructures.inflation.ZeroCouponInflationSwapHelper;
import jquant.termstructures.inflation.ZeroInflationCurve;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;
import jquant.time.TimeUnit;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/inflation.cpp} tests
 * (suite {@code InflationTests}).
 *
 * <p>Official {@code BOOST_ERROR} records a failure but continues the test
 * case; messages are accumulated and the test fails at the end.
 * {@code BOOST_CHECK_EXCEPTION} is mapped to {@link #checkThrows}.
 */
public class InflationTest {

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
                if (v instanceof Set)
                    return new HashSet<>((Set<Observer>) v);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            c = c.getSuperclass();
        }
        return Set.of();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void checkBoostErrors() {
        if (!boostErrors.isEmpty())
            fail(String.join("\n", boostErrors));
    }

    private static void message(String text) {
        System.out.println(text);
    }

    /** Absolute comparison, official {@code QL_CHECK_SMALL} / {@code fabs}. */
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
        // Official BOOST_CHECK_EQUAL uses operator==; -0.0 equals 0.0.
        if (expected != actual)
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(boolean expected, boolean actual, String what) {
        if (expected != actual)
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(int expected, int actual, String what) {
        if (expected != actual)
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(String expected, String actual, String what) {
        if (expected == null ? actual != null : !expected.equals(actual))
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkEqual(Date expected, Date actual, String what) {
        if (!TimeUtils.equals(expected, actual))
            boostErrors.add(what + "\n    calculated: " + actual
                    + "\n    expected:   " + expected);
    }

    private void checkThrows(Runnable action, String expectedMessage, String what) {
        try {
            action.run();
            boostErrors.add(what + "\n    expected exception not thrown");
        } catch (RuntimeException e) {
            if (expectedMessage != null
                    && (e.getMessage() == null
                    || !e.getMessage().contains(expectedMessage)))
                boostErrors.add(what + "\n    wrong exception message: "
                        + e.getMessage() + "\n    expected to contain: "
                        + expectedMessage);
        }
    }

    private void checkNoThrow(Runnable action, String what) {
        try {
            action.run();
        } catch (RuntimeException e) {
            boostErrors.add(what + "\n    unexpected exception: " + e.getMessage());
        }
    }

    private static void setEvaluationDate(Date d) {
        Settings.instance.evaluationDate().equal(d);
    }

    private record Datum(Date date, double rate) {
    }

    private static YieldTermStructure nominalTermStructure() {
        Date evaluationDate = new Date(13, Month.AUGUST, 2007);
        return new FlatForward(evaluationDate, 0.05, new Actual360());
    }

    private static List<InflationBootstrapHelper<ZeroInflationTermStructure>>
    makeZeroHelpers(List<Datum> data,
                    Period observationLag,
                    Calendar calendar,
                    BusinessDayConvention bdc,
                    DayCounter dc,
                    ZeroInflationIndex index,
                    CPI.InterpolationType interpolation) {
        List<InflationBootstrapHelper<ZeroInflationTermStructure>> instruments =
                new ArrayList<>();
        for (Datum datum : data) {
            Handle<Quote> quote = new Handle<>(
                    new SimpleQuote(datum.rate() / 100.0), true);
            instruments.add(new ZeroCouponInflationSwapHelper(
                    quote, observationLag, datum.date(), calendar, bdc, dc,
                    index, interpolation));
        }
        return instruments;
    }

    private static List<InflationBootstrapHelper<YoYInflationTermStructure>>
    makeYoYHelpers(List<Datum> data,
                   Period observationLag,
                   Calendar calendar,
                   BusinessDayConvention bdc,
                   DayCounter dc,
                   YoYInflationIndex index,
                   CPI.InterpolationType interpolation,
                   Handle<YieldTermStructure> nominalTermStructure) {
        List<InflationBootstrapHelper<YoYInflationTermStructure>> instruments =
                new ArrayList<>();
        for (Datum datum : data) {
            Handle<Quote> quote = new Handle<>(
                    new SimpleQuote(datum.rate() / 100.0), true);
            instruments.add(new YearOnYearInflationSwapHelper(
                    quote, observationLag, datum.date(), calendar, bdc, dc,
                    index, interpolation, nominalTermStructure));
        }
        return instruments;
    }

    /** Official {@code checkSeasonality} from inflation.cpp. */
    private void checkSeasonality(Handle<ZeroInflationTermStructure> hz,
                                  ZeroInflationIndex ii) {
        if (hz.currentLink().hasSeasonality())
            boostErrors.add("We require that the initially passed in term "
                    + "structure does not have seasonality");

        double tolerance = 1e-12;

        Date trueBaseDate = Inflation.inflationPeriod(
                hz.currentLink().baseDate(), ii.frequency()).second;
        Date seasonalityBaseDate = new Date(31, Month.JANUARY, trueBaseDate.year());

        // 1) Monthly seasonality with all elements equal to 1 => no seasonality
        List<Double> seasonalityFactors = new ArrayList<>();
        for (int i = 0; i < 12; ++i)
            seasonalityFactors.add(1.0);
        Seasonality unitSeasonality = new MultiplicativePriceSeasonality(
                seasonalityBaseDate, Frequency.MONTHLY, seasonalityFactors);

        // 2) Seasonality with factors != 1.0
        seasonalityFactors.set(0, 1.003245);
        seasonalityFactors.set(1, 1.000000);
        seasonalityFactors.set(2, 0.999715);
        seasonalityFactors.set(3, 1.000495);
        seasonalityFactors.set(4, 1.000929);
        seasonalityFactors.set(5, 0.998687);
        seasonalityFactors.set(6, 0.995949);
        seasonalityFactors.set(7, 0.994682);
        seasonalityFactors.set(8, 0.995949);
        seasonalityFactors.set(9, 1.000519);
        seasonalityFactors.set(10, 1.003705);
        seasonalityFactors.set(11, 1.004186);
        Seasonality nonUnitSeasonality = new MultiplicativePriceSeasonality(
                seasonalityBaseDate, Frequency.MONTHLY, seasonalityFactors);

        // Create dates on which we will check fixings
        List<Date> fixingDates = new ArrayList<>();
        Date anchorDate = new Date(14, Month.JANUARY, 2013);
        for (int i = 0; i < 12; ++i)
            fixingDates.add(anchorDate.add(new Period(i, TimeUnit.MONTHS)));

        // Projected inflation index fixings when there is no seasonality
        List<Double> noSeasonalityFixings = new ArrayList<>();
        for (Date d : fixingDates)
            noSeasonalityFixings.add(ii.fixing(d, true));

        // Set seasonality of all 1's and get the projected index fixings
        hz.currentLink().setSeasonality(unitSeasonality);
        List<Double> unitSeasonalityFixings = new ArrayList<>();
        for (Date d : fixingDates)
            unitSeasonalityFixings.add(ii.fixing(d, true));

        for (int i = 0; i < fixingDates.size(); i++) {
            if (Math.abs(noSeasonalityFixings.get(i)
                    - unitSeasonalityFixings.get(i)) > tolerance)
                boostErrors.add("Seasonality doesn't work correctly when "
                        + "seasonality factors are set = 1"
                        + "\n    no seasonality fixing is: "
                        + noSeasonalityFixings.get(i)
                        + " but unit seasonality fixing is: "
                        + unitSeasonalityFixings.get(i)
                        + " for fixing date " + fixingDates.get(i));
        }

        // Testing seasonality correction when factors are different from 1.
        // I_SA(t) = I_NSA(t) * S(t) / S(t_b)
        int baseCpiMonth = hz.currentLink().baseDate().month().getValue();
        int baseCpiIndex = baseCpiMonth - 1;
        double baseSeasonality = seasonalityFactors.get(baseCpiIndex);

        List<Double> expectedSeasonalityFixings = new ArrayList<>();
        for (int i = 0; i < 12; ++i)
            expectedSeasonalityFixings.add(
                    ii.fixing(fixingDates.get(i), true)
                            * seasonalityFactors.get(i) / baseSeasonality);

        hz.currentLink().setSeasonality(nonUnitSeasonality);
        List<Double> nonUnitSeasonalityFixings = new ArrayList<>();
        for (Date d : fixingDates)
            nonUnitSeasonalityFixings.add(ii.fixing(d, true));

        for (int i = 0; i < fixingDates.size(); i++) {
            if (Math.abs(expectedSeasonalityFixings.get(i)
                    - nonUnitSeasonalityFixings.get(i)) > tolerance)
                boostErrors.add("Seasonality doesn't work correctly for "
                        + "non-unit seasonality factors."
                        + "\n    expected fixing is: "
                        + expectedSeasonalityFixings.get(i)
                        + " but calculated fixing is: "
                        + nonUnitSeasonalityFixings.get(i)
                        + " for fixing date " + fixingDates.get(i));
        }

        // Testing that unsetting seasonality works too
        hz.currentLink().setSeasonality(null);
        List<Double> unsetSeasonalityFixings = new ArrayList<>();
        for (Date d : fixingDates)
            unsetSeasonalityFixings.add(ii.fixing(d, true));

        for (int i = 0; i < fixingDates.size(); i++) {
            if (Math.abs(noSeasonalityFixings.get(i)
                    - unsetSeasonalityFixings.get(i)) > tolerance)
                boostErrors.add("Unsetting seasonality doesn't work correctly."
                        + "\n    no seasonality fixing is: "
                        + noSeasonalityFixings.get(i)
                        + " but after unsetting seasonality fixing is: "
                        + unsetSeasonalityFixings.get(i)
                        + " for fixing date " + fixingDates.get(i));
        }
    }

    private static final List<Datum> ZC_DATA = List.of(
            new Datum(new Date(13, Month.AUGUST, 2008), 2.93),
            new Datum(new Date(13, Month.AUGUST, 2009), 2.95),
            new Datum(new Date(13, Month.AUGUST, 2010), 2.965),
            new Datum(new Date(15, Month.AUGUST, 2011), 2.98),
            new Datum(new Date(13, Month.AUGUST, 2012), 3.0),
            new Datum(new Date(13, Month.AUGUST, 2014), 3.06),
            new Datum(new Date(13, Month.AUGUST, 2017), 3.175),
            new Datum(new Date(13, Month.AUGUST, 2019), 3.243),
            new Datum(new Date(15, Month.AUGUST, 2022), 3.293),
            new Datum(new Date(14, Month.AUGUST, 2027), 3.338),
            new Datum(new Date(13, Month.AUGUST, 2032), 3.348),
            new Datum(new Date(15, Month.AUGUST, 2037), 3.348),
            new Datum(new Date(13, Month.AUGUST, 2047), 3.308),
            new Datum(new Date(13, Month.AUGUST, 2057), 3.228));

    private static final double[] FIX_DATA = {
            189.9, 189.9, 189.6, 190.5, 191.6, 192.0,
            192.2, 192.2, 192.6, 193.1, 193.3, 193.6,
            194.1, 193.4, 194.2, 195.0, 196.5, 197.7,
            198.5, 198.5, 199.2, 200.1, 200.4, 201.1,
            202.7, 201.6, 203.1, 204.4, 205.4, 206.2,
            207.3};

    private static Schedule monthlySchedule(Date from, Date to) {
        return new MakeSchedule().from(from).to(to)
                .withTenor(new Period(1, TimeUnit.MONTHS))
                .withCalendar(new UnitedKingdom())
                .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .toSchedule();
    }

    // ------------------------------------------------------------------
    // zero inflation tests
    // ------------------------------------------------------------------

    @Test
    public void testZeroIndex() {
        message("Testing zero inflation indices...");

        EUHICP euhicp = new EUHICP();
        if (!"EU HICP".equals(euhicp.name())
                || euhicp.frequency() != Frequency.MONTHLY
                || euhicp.revised()
                || !TimeUtils.equals(euhicp.availabilityLag(),
                new Period(1, TimeUnit.MONTHS)))
            boostErrors.add("wrong EU HICP data (" + euhicp.name() + ", "
                    + euhicp.frequency() + ", " + euhicp.revised() + ", "
                    + euhicp.availabilityLag() + ")");

        UKRPI ukrpi = new UKRPI();
        if (!"UK RPI".equals(ukrpi.name())
                || ukrpi.frequency() != Frequency.MONTHLY
                || ukrpi.revised()
                || !TimeUtils.equals(ukrpi.availabilityLag(),
                new Period(1, TimeUnit.MONTHS)))
            boostErrors.add("wrong UK RPI data (" + ukrpi.name() + ", "
                    + ukrpi.frequency() + ", " + ukrpi.revised() + ", "
                    + ukrpi.availabilityLag() + ")");

        UKHICP ukhicp = new UKHICP();
        if (!"UK HICP".equals(ukhicp.name())
                || ukhicp.frequency() != Frequency.MONTHLY
                || ukhicp.revised()
                || !TimeUtils.equals(ukhicp.availabilityLag(),
                new Period(1, TimeUnit.MONTHS)))
            boostErrors.add("wrong UK HICP data (" + ukhicp.name() + ", "
                    + ukhicp.frequency() + ", " + ukhicp.revised() + ", "
                    + ukhicp.availabilityLag() + ")");

        // Retrieval test.
        Calendar calendar = new UnitedKingdom();
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.AUGUST, 2007);
        Schedule rpiSchedule = new MakeSchedule().from(from).to(to)
                .withFrequency(Frequency.MONTHLY).toSchedule();

        UKRPI iir = new UKRPI();
        for (int i = 0; i < FIX_DATA.length; i++)
            iir.addFixing(rpiSchedule.date(i), FIX_DATA[i]);
        // Official testZeroIndex uses one more fixing than the other cases.
        iir.addFixing(rpiSchedule.date(FIX_DATA.length), 206.1);

        checkEqual(to, iir.lastFixingDate(),
                "Wrong last fixing date for UK RPI");

        Date todayMinusLag = evaluationDate.substract(iir.availabilityLag());
        Inflation.InflationPeriod lim = Inflation.inflationPeriod(
                todayMinusLag, iir.frequency());
        todayMinusLag = lim.first;

        double eps = 1.0e-8;

        // -1 because last value not yet available,
        // (no TS so can't forecast).
        for (int i = 0; i < rpiSchedule.size() - 1; i++) {
            Inflation.InflationPeriod period = Inflation.inflationPeriod(
                    rpiSchedule.date(i), iir.frequency());
            for (Date d = period.first; TimeUtils.leq(d, period.second);
                 d = d.add(1)) {
                if (TimeUtils.less(d, Inflation.inflationPeriod(
                        todayMinusLag, iir.frequency()).first)) {
                    if (Math.abs(iir.fixing(d) - FIX_DATA[i]) > eps)
                        boostErrors.add("Fixings not constant within a period: "
                                + iir.fixing(d) + ", should be " + FIX_DATA[i]);
                }
            }
        }

        AUCPI aucpi = new AUCPI(Frequency.QUARTERLY, false);
        aucpi.addFixing(new Date(15, Month.DECEMBER, 2007), 100.0);

        Date expected = new Date(1, Month.OCTOBER, 2007);
        checkEqual(expected, aucpi.lastFixingDate(),
                "Wrong last fixing date for quarterly AU CPI");

        checkBoostErrors();
    }

    @Test
    public void testZeroTermStructure() {
        message("Testing zero inflation term structure...");

        Calendar calendar = new UnitedKingdom();
        BusinessDayConvention bdc = BusinessDayConvention.MODIFIED_FOLLOWING;
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.JULY, 2007);
        Schedule rpiSchedule = new MakeSchedule().from(from).to(to)
                .withFrequency(Frequency.MONTHLY).toSchedule();

        UKRPI ii = new UKRPI();
        for (int i = 0; i < FIX_DATA.length; i++)
            ii.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        Handle<YieldTermStructure> nominalTS =
                new Handle<>(nominalTermStructure(), true);

        Period observationLag = new Period(3, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Frequency frequency = Frequency.MONTHLY;
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                makeZeroHelpers(ZC_DATA, observationLag, calendar, bdc, dc,
                        ii, interpolation);

        ZeroCouponInflationSwapHelper firstHelper =
                (ZeroCouponInflationSwapHelper) helpers.get(0);
        ZeroInflationCashFlow firstCashFlow =
                (ZeroInflationCashFlow) firstHelper.swap().inflationLeg().get(0);
        checkEqual(new Date(13, Month.MAY, 2008),
                firstCashFlow.fixingDate(),
                "wrong first zero-coupon swap fixing date");

        Date baseDate = ii.lastFixingDate();

        PiecewiseZeroInflationCurve pZITS = new PiecewiseZeroInflationCurve(
                evaluationDate, baseDate, frequency, dc, helpers);

        checkBoostErrors();

        // first check that the quoted swaps are repriced correctly
        double eps = 1.0e-7;
        double basisPoint = 1.0e-4;
        DiscountingMultiLegSwapEngine engine =
                new DiscountingMultiLegSwapEngine(nominalTS);

        Handle<ZeroInflationTermStructure> hz = new Handle<>(pZITS, true);
        ii = new UKRPI(hz);

        for (Datum datum : ZC_DATA) {
            ZeroCouponInflationSwap nzcis = new ZeroCouponInflationSwap(
                    Swap.Type.Payer, 1000000.0, evaluationDate, datum.date(),
                    calendar, bdc, dc, datum.rate() / 100.0, ii,
                    observationLag, interpolation);
            nzcis.setPricingEngine(engine);

            checkSmall(nzcis.NPV(), eps,
                    "zero-coupon inflation swap does not reprice to zero"
                            + "\n    NPV:      " + nzcis.NPV()
                            + "\n    maturity: " + nzcis.maturityDate()
                            + "\n    rate:     " + nzcis.fixedRate());

            ZeroCouponInflationSwap nzcisBumped =
                    new ZeroCouponInflationSwap(
                            Swap.Type.Payer, 1000000.0, evaluationDate,
                            datum.date(), calendar, bdc, dc,
                            datum.rate() / 100.0 + basisPoint, ii,
                            observationLag, interpolation);
            nzcisBumped.setPricingEngine(engine);

            double expected = nzcisBumped.legNPV(0) - nzcis.legNPV(0);
            checkSmall(nzcis.fixedLegBPS() - expected, eps,
                    "zero-coupon inflation swap does not have correct fixedLegBPS"
                            + "\n    actual:   " + nzcis.fixedLegBPS()
                            + "\n    expected: " + expected
                            + "\n    maturity: " + nzcis.maturityDate()
                            + "\n    rate:     " + nzcis.fixedRate());
        }

        // now test the forecasting capability of the index.
        from = hz.currentLink().referenceDate();
        to = hz.currentLink().maxDate()
                .substract(new Period(1, TimeUnit.MONTHS));
        Schedule testIndex = new MakeSchedule().from(from).to(to)
                .withTenor(new Period(1, TimeUnit.MONTHS))
                .withCalendar(new UnitedKingdom())
                .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .toSchedule();

        // we are testing UKRPI which is not interpolated
        Date bd = hz.currentLink().baseDate();
        double bf = ii.fixing(bd);
        for (int i = 0; i < testIndex.size(); i++) {
            Date d = testIndex.date(i);
            double z = hz.currentLink().zeroRate(d);
            double t = hz.currentLink().dayCounter().yearFraction(bd,
                    Inflation.inflationPeriod(d, ii.frequency()).first);
            double calc = bf * Math.pow(1 + z, t);
            if (t <= 0)
                calc = ii.fixing(d, false); // still historical
            checkSmall(calc - ii.fixing(d, true), eps,
                    "inflation index does not forecast correctly"
                            + "\n    date:        " + d
                            + "\n    base date:   " + bd
                            + "\n    base fixing: " + bf
                            + "\n    expected:    " + calc
                            + "\n    forecast:    " + ii.fixing(d, true));
        }

        // Add a seasonality correction.  The curve should recalculate and
        // still reprice the swaps.
        Date nextBaseDate = Inflation.inflationPeriod(
                hz.currentLink().baseDate(), ii.frequency()).second;
        Date seasonalityBaseDate = new Date(31, Month.JANUARY,
                nextBaseDate.year());
        List<Double> seasonalityFactors = List.of(
                1.003245, 1.000000, 0.999715, 1.000495, 1.000929, 0.998687,
                0.995949, 0.994682, 0.995949, 1.000519, 1.003705, 1.004186);

        Seasonality nonUnitSeasonality = new MultiplicativePriceSeasonality(
                seasonalityBaseDate, Frequency.MONTHLY, seasonalityFactors);

        pZITS.setSeasonality(nonUnitSeasonality);

        for (Datum datum : ZC_DATA) {
            ZeroCouponInflationSwap nzcis = new ZeroCouponInflationSwap(
                    Swap.Type.Payer, 1000000.0, evaluationDate, datum.date(),
                    calendar, bdc, dc, datum.rate() / 100.0, ii,
                    observationLag, interpolation);
            nzcis.setPricingEngine(engine);

            checkSmall(nzcis.NPV(), eps,
                    "zero-coupon inflation swap does not reprice to zero"
                            + "\n    NPV:      " + nzcis.NPV()
                            + "\n    maturity: " + nzcis.maturityDate()
                            + "\n    rate:     " + datum.rate());
        }

        checkBoostErrors();
    }

    @Test
    public void testZeroTermStructureLazyBaseDate() {
        message("Testing lazy base date of zero-inflation term structure...");

        Calendar calendar = new UnitedKingdom();
        BusinessDayConvention bdc = BusinessDayConvention.MODIFIED_FOLLOWING;
        Period observationLag = new Period(3, TimeUnit.MONTHS);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Frequency frequency = Frequency.MONTHLY;
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        UKRPI ii = new UKRPI();
        List<SimpleQuote> quotes = new ArrayList<>();
        List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                new ArrayList<>();
        for (Datum datum : ZC_DATA) {
            // Don't set quote values yet to simulate the case where market
            // data is not available when the curve object is created.
            SimpleQuote quote = new SimpleQuote();
            quotes.add(quote);
            helpers.add(new ZeroCouponInflationSwapHelper(
                    new Handle<>(quote, true), observationLag, datum.date(),
                    calendar, bdc, dc, ii, interpolation));
        }

        // Create a curve that will use lastFixingDate as the baseDate. The
        // fixings are not set yet, so lastFixingDate is not known at this
        // point. However, we can pass this curve to create further objects,
        // as long as they don't trigger the calculation before the fixings
        // are available.
        PiecewiseZeroInflationCurve curveLazy = new PiecewiseZeroInflationCurve(
                evaluationDate, ii::lastFixingDate, frequency, dc, helpers);

        // set zc swaps quotes
        for (int i = 0; i < ZC_DATA.size(); i++)
            quotes.get(i).setValue(ZC_DATA.get(i).rate() / 100.0);

        // set fixings
        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.JULY, 2007);
        Schedule rpiSchedule = new MakeSchedule().from(from).to(to)
                .withFrequency(Frequency.MONTHLY).toSchedule();
        for (int i = 0; i < FIX_DATA.length; i++)
            ii.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        PiecewiseZeroInflationCurve curve = new PiecewiseZeroInflationCurve(
                evaluationDate, ii.lastFixingDate(), frequency, dc, helpers);

        checkEqual(curve.baseDate(), curveLazy.baseDate(),
                "lazy base date differs from explicit base date");

        List<Map.Entry<Date, Double>> lazyNodes = curveLazy.nodes();
        List<Map.Entry<Date, Double>> nodes = curve.nodes();
        if (lazyNodes.size() != nodes.size())
            boostErrors.add("lazy curve has " + lazyNodes.size()
                    + " nodes, explicit curve has " + nodes.size());
        else {
            for (int i = 0; i < nodes.size(); i++) {
                if (!TimeUtils.equals(nodes.get(i).getKey(),
                        lazyNodes.get(i).getKey())
                        || Double.compare(nodes.get(i).getValue(),
                        lazyNodes.get(i).getValue()) != 0)
                    boostErrors.add("lazy curve node " + i + " differs from "
                            + "explicit curve node");
            }
        }

        checkBoostErrors();
    }

    @Test
    public void testSeasonalityCorrection() {
        message("Testing seasonality correction on zero inflation term structure...");

        Calendar calendar = new UnitedKingdom();
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(13, Month.AUGUST, 2007);
        Schedule rpiSchedule = monthlySchedule(from, to);

        UKRPI ii = new UKRPI();
        for (int i = 0; i < FIX_DATA.length; i++)
            ii.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        List<Date> nodes = List.of(
                new Date(1, Month.JUNE, 2007),
                new Date(1, Month.JUNE, 2008),
                new Date(1, Month.JUNE, 2009),
                new Date(1, Month.JUNE, 2010),
                new Date(1, Month.JUNE, 2011),
                new Date(1, Month.JUNE, 2012),
                new Date(1, Month.JUNE, 2014),
                new Date(1, Month.JUNE, 2017),
                new Date(1, Month.JUNE, 2019),
                new Date(1, Month.JUNE, 2022),
                new Date(1, Month.JUNE, 2027),
                new Date(1, Month.JUNE, 2032),
                new Date(1, Month.JUNE, 2037),
                new Date(1, Month.JUNE, 2047),
                new Date(1, Month.JUNE, 2057));

        List<Double> rates = List.of(
                0.0293, 0.0293, 0.0295, 0.02965, 0.0298, 0.03, 0.0306,
                0.03175, 0.03243, 0.03293, 0.03338, 0.03348, 0.03348,
                0.03308, 0.03228);

        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Frequency frequency = Frequency.MONTHLY;

        InterpolatedZeroInflationCurve zeroCurve =
                new InterpolatedZeroInflationCurve(evaluationDate, nodes, rates,
                        frequency, dc);

        Handle<ZeroInflationTermStructure> hz = new Handle<>(zeroCurve, true);
        ii = new UKRPI(hz);

        checkSeasonality(hz, ii);
        checkBoostErrors();
    }

    @Test
    public void testZeroIndexFutureFixing() {
        message("Testing that zero inflation indices forecast future fixings...");

        EUHICP euhicp = new EUHICP();

        setEvaluationDate(new Date(10, Month.APRIL, 2024));

        euhicp.addFixing(new Date(1, Month.DECEMBER, 2023), 100.0);
        euhicp.addFixing(new Date(1, Month.JANUARY, 2024), 100.1);
        euhicp.addFixing(new Date(1, Month.FEBRUARY, 2024), 100.2);

        double fixing = euhicp.fixing(new Date(1, Month.FEBRUARY, 2024));
        double expected = 100.2;
        if (Math.abs(fixing - expected) > 1e-12)
            boostErrors.add("Failed to retrieve correct fixing: "
                    + "\n    returned: " + fixing
                    + "\n    expected: " + expected);

        checkThrows(() -> euhicp.fixing(new Date(1, Month.MARCH, 2024)),
                "empty Handle", "March fixing should need a forecast curve");

        euhicp.addFixing(new Date(1, Month.MARCH, 2024), 100.3);
        fixing = euhicp.fixing(new Date(1, Month.MARCH, 2024));
        expected = 100.3;
        if (Math.abs(fixing - expected) > 1e-12)
            boostErrors.add("Failed to retrieve correct fixing: "
                    + "\n    returned: " + fixing
                    + "\n    expected: " + expected);

        checkThrows(() -> euhicp.fixing(new Date(1, Month.APRIL, 2024)),
                "empty Handle", "April fixing should need a forecast curve");

        euhicp.addFixing(new Date(1, Month.APRIL, 2024), 100.4);
        checkThrows(() -> euhicp.fixing(new Date(1, Month.APRIL, 2024)),
                "empty Handle", "stored future fixing must still need a forecast curve");

        checkBoostErrors();
    }

    @Test
    public void testInterpolatedZeroTermStructure() {
        message("Testing interpolated zero-rate inflation curve...");

        Date today = new Date(27, Month.JANUARY, 2022);
        setEvaluationDate(today);

        Date baseDate = new Date(1, Month.DECEMBER, 2021);

        List<Date> dates = List.of(
                baseDate,
                today.add(new Period(7, TimeUnit.DAYS)),
                today.add(new Period(14, TimeUnit.DAYS)),
                today.add(new Period(1, TimeUnit.MONTHS)),
                today.add(new Period(2, TimeUnit.MONTHS)),
                today.add(new Period(3, TimeUnit.MONTHS)),
                today.add(new Period(6, TimeUnit.MONTHS)),
                today.add(new Period(1, TimeUnit.YEARS)),
                today.add(new Period(2, TimeUnit.YEARS)),
                today.add(new Period(5, TimeUnit.YEARS)),
                today.add(new Period(10, TimeUnit.YEARS)));
        List<Double> rates = List.of(
                0.01, 0.01, 0.011, 0.012, 0.013, 0.015, 0.018, 0.02,
                0.025, 0.03, 0.03);

        InterpolatedZeroInflationCurve curve =
                new InterpolatedZeroInflationCurve(today, dates, rates,
                        Frequency.MONTHLY, new Actual360());

        List<Map.Entry<Date, Double>> nodes = curve.nodes();

        checkEqual(dates.size(), nodes.size(),
                "different number of nodes and input dates");

        for (int i = 0; i < Math.min(dates.size(), nodes.size()); ++i)
            checkEqual(dates.get(i), nodes.get(i).getKey(),
                    "node " + i + " does not match input date");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // year-on-year index and term structure tests
    // ------------------------------------------------------------------

    @Test
    public void testQuotedYYIndex() {
        message("Testing quoted year-on-year inflation indices...");

        YYUKRPI yyukrpi = new YYUKRPI();
        if (!"UK YY_RPI".equals(yyukrpi.name())
                || yyukrpi.frequency() != Frequency.MONTHLY
                || yyukrpi.revised()
                || yyukrpi.interpolated()
                || yyukrpi.ratio()
                || !TimeUtils.equals(yyukrpi.availabilityLag(),
                new Period(1, TimeUnit.MONTHS)))
            boostErrors.add("wrong year-on-year UK RPI data ("
                    + yyukrpi.name() + ", " + yyukrpi.frequency() + ", "
                    + yyukrpi.revised() + ", " + yyukrpi.interpolated() + ", "
                    + yyukrpi.ratio() + ", " + yyukrpi.availabilityLag() + ")");

        checkBoostErrors();
    }

    @Test
    public void testQuotedYYIndexFutureFixing() {
        message("Testing that quoted year-on-year inflation indices forecast "
                + "future fixings...");

        YYEUHICP quoted = new YYEUHICP();

        setEvaluationDate(new Date(10, Month.APRIL, 2024));

        quoted.addFixing(new Date(1, Month.DECEMBER, 2023), 100.0);
        quoted.addFixing(new Date(1, Month.JANUARY, 2024), 100.1);
        quoted.addFixing(new Date(1, Month.FEBRUARY, 2024), 100.2);

        checkEqual(new Date(1, Month.FEBRUARY, 2024),
                quoted.lastFixingDate(), "wrong last quoted fixing date");

        checkNoThrow(() -> quoted.fixing(new Date(15, Month.JANUARY, 2024)),
                "mid-January fixing should be available");
        checkNoThrow(() -> quoted.fixing(new Date(15, Month.FEBRUARY, 2024)),
                "mid-February fixing should be available");

        quoted.addFixing(new Date(1, Month.MARCH, 2024), 100.3);

        checkEqual(new Date(1, Month.MARCH, 2024),
                quoted.lastFixingDate(), "wrong last quoted fixing date");
        checkNoThrow(() -> quoted.fixing(new Date(15, Month.FEBRUARY, 2024)),
                "mid-February fixing should still be available");

        quoted.addFixing(new Date(1, Month.APRIL, 2024), 100.4);
        checkThrows(() -> quoted.fixing(new Date(1, Month.APRIL, 2024)),
                "empty Handle", "April quoted fixing must not be forecastable");

        checkBoostErrors();
    }

    @Test
    public void testRatioYYIndex() {
        message("Testing ratio year-on-year inflation indices...");

        UKRPI ukrpi = new UKRPI();

        YoYInflationIndex yyukrpir = new YoYInflationIndex(ukrpi, null);
        if (!"UK YYR_RPI".equals(yyukrpir.name())
                || yyukrpir.frequency() != Frequency.MONTHLY
                || yyukrpir.revised()
                || yyukrpir.interpolated()
                || !yyukrpir.ratio()
                || !TimeUtils.equals(yyukrpir.availabilityLag(),
                new Period(1, TimeUnit.MONTHS)))
            boostErrors.add("wrong year-on-year UK RPIr data ("
                    + yyukrpir.name() + ", " + yyukrpir.frequency() + ", "
                    + yyukrpir.revised() + ", " + yyukrpir.interpolated()
                    + ", " + yyukrpir.ratio() + ", "
                    + yyukrpir.availabilityLag() + ")");

        // Retrieval test.
        Calendar calendar = new UnitedKingdom();
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(13, Month.AUGUST, 2007);
        Schedule rpiSchedule = monthlySchedule(from, to);

        for (int i = 0; i < FIX_DATA.length; i++)
            ukrpi.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        YoYInflationIndex iir = new YoYInflationIndex(ukrpi, null);

        Date todayMinusLag = evaluationDate.substract(iir.availabilityLag());
        Inflation.InflationPeriod lim = Inflation.inflationPeriod(
                todayMinusLag, iir.frequency());
        todayMinusLag = lim.second.add(1).substract(
                new Period(2, TimeUnit.MONTHS));

        double eps = 1.0e-8;

        // Interpolation tests
        // (no TS so can't forecast).
        for (int i = 13; i < rpiSchedule.size(); i++) {
            Inflation.InflationPeriod period = Inflation.inflationPeriod(
                    rpiSchedule.date(i), iir.frequency());
            for (Date d = period.first; TimeUtils.leq(d, period.second);
                 d = d.add(1)) {
                if (TimeUtils.less(d, todayMinusLag)) {
                    double expected = FIX_DATA[i] / FIX_DATA[i - 12] - 1.0;
                    double calculated = iir.fixing(d);
                    if (Math.abs(calculated - expected) >= eps)
                        boostErrors.add("Non-interpolated fixings not constant "
                                + "within a period: " + calculated
                                + ", should be " + expected);
                }
            }
        }

        checkBoostErrors();
    }

    @Test
    public void testRatioYYIndexFutureFixing() {
        message("Testing that ratio year-on-year inflation indices forecast "
                + "future fixings...");

        EUHICP euhicp = new EUHICP();
        YoYInflationIndex ratio = new YoYInflationIndex(euhicp, null);

        setEvaluationDate(new Date(10, Month.APRIL, 2024));

        euhicp.addFixing(new Date(1, Month.DECEMBER, 2022), 98.0);
        euhicp.addFixing(new Date(1, Month.JANUARY, 2023), 98.1);
        euhicp.addFixing(new Date(1, Month.FEBRUARY, 2023), 98.2);
        euhicp.addFixing(new Date(1, Month.MARCH, 2023), 98.3);
        euhicp.addFixing(new Date(1, Month.DECEMBER, 2023), 100.0);
        euhicp.addFixing(new Date(1, Month.JANUARY, 2024), 100.1);
        euhicp.addFixing(new Date(1, Month.FEBRUARY, 2024), 100.2);

        checkEqual(new Date(1, Month.FEBRUARY, 2024),
                ratio.lastFixingDate(), "wrong last ratio fixing date");

        checkNoThrow(() -> ratio.fixing(new Date(15, Month.JANUARY, 2024)),
                "mid-January ratio fixing should be available");
        checkNoThrow(() -> ratio.fixing(new Date(15, Month.FEBRUARY, 2024)),
                "mid-February ratio fixing should be available");

        euhicp.addFixing(new Date(1, Month.MARCH, 2024), 100.3);

        checkEqual(new Date(1, Month.MARCH, 2024),
                ratio.lastFixingDate(), "wrong last ratio fixing date");
        checkNoThrow(() -> ratio.fixing(new Date(15, Month.FEBRUARY, 2024)),
                "mid-February ratio fixing should still be available");

        euhicp.addFixing(new Date(1, Month.APRIL, 2024), 100.4);
        checkThrows(() -> ratio.fixing(new Date(1, Month.APRIL, 2024)),
                "empty Handle", "April ratio fixing must not be forecastable");

        checkBoostErrors();
    }

    private static final List<Datum> YY_DATA = List.of(
            new Datum(new Date(13, Month.AUGUST, 2008), 2.95),
            new Datum(new Date(13, Month.AUGUST, 2009), 2.95),
            new Datum(new Date(13, Month.AUGUST, 2010), 2.93),
            new Datum(new Date(15, Month.AUGUST, 2011), 2.955),
            new Datum(new Date(13, Month.AUGUST, 2012), 2.945),
            new Datum(new Date(13, Month.AUGUST, 2013), 2.985),
            new Datum(new Date(13, Month.AUGUST, 2014), 3.01),
            new Datum(new Date(13, Month.AUGUST, 2015), 3.035),
            new Datum(new Date(13, Month.AUGUST, 2016), 3.055),
            new Datum(new Date(13, Month.AUGUST, 2017), 3.075),
            new Datum(new Date(13, Month.AUGUST, 2019), 3.105),
            new Datum(new Date(15, Month.AUGUST, 2022), 3.135),
            new Datum(new Date(13, Month.AUGUST, 2027), 3.155),
            new Datum(new Date(13, Month.AUGUST, 2032), 3.145),
            new Datum(new Date(13, Month.AUGUST, 2037), 3.145));

    @Test
    public void testYYTermStructure() {
        message("Testing year-on-year inflation term structure...");

        Calendar calendar = new UnitedKingdom();
        BusinessDayConvention bdc = BusinessDayConvention.MODIFIED_FOLLOWING;
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.JULY, 2007);
        Schedule rpiSchedule = monthlySchedule(from, to);

        UKRPI rpi = new UKRPI();
        YoYInflationIndex iir = new YoYInflationIndex(rpi, null);
        for (int i = 0; i < FIX_DATA.length; i++)
            rpi.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        YieldTermStructure nominalTS = nominalTermStructure();
        Handle<YieldTermStructure> nominalHandle = new Handle<>(nominalTS, true);

        Period observationLag = new Period(2, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        List<InflationBootstrapHelper<YoYInflationTermStructure>> helpers =
                makeYoYHelpers(YY_DATA, observationLag, calendar, bdc, dc, iir,
                        interpolation, nominalHandle);

        YearOnYearInflationSwapHelper firstHelper =
                (YearOnYearInflationSwapHelper) helpers.get(0);
        YoYInflationCoupon firstCashFlow =
                (YoYInflationCoupon) firstHelper.swap().yoyLeg().get(0);
        checkEqual(new Date(13, Month.JUNE, 2008),
                firstCashFlow.fixingDate(),
                "wrong first year-on-year coupon fixing date");

        Date baseDate = rpi.lastFixingDate();
        double baseYYRate = YY_DATA.get(0).rate() / 100.0;
        PiecewiseYoYInflationCurve pYYTS = new PiecewiseYoYInflationCurve(
                evaluationDate, baseDate, baseYYRate, iir.frequency(), dc,
                helpers);

        // validation: yoy swaps should reprice to zero; yy rates should not
        // equal yySwap rates
        double eps = 0.000001;
        DiscountingMultiLegSwapEngine sppe =
                new DiscountingMultiLegSwapEngine(nominalHandle);

        // make sure that the index has the latest yoy term structure
        Handle<YoYInflationTermStructure> hy = new Handle<>(pYYTS, true);
        iir = new YoYInflationIndex(rpi, hy);

        for (int j = 1; j < YY_DATA.size(); j++) {
            from = nominalTS.referenceDate();
            to = YY_DATA.get(j).date();
            Schedule yoySchedule = new MakeSchedule().from(from).to(to)
                    .withConvention(BusinessDayConvention.UNADJUSTED)
                    .withCalendar(calendar)
                    .withTenor(new Period(1, TimeUnit.YEARS))
                    .backwards()
                    .toSchedule();

            YearOnYearInflationSwap yyS2 = new YearOnYearInflationSwap(
                    Swap.Type.Payer, 1000000.0, yoySchedule,
                    YY_DATA.get(j).rate() / 100.0, dc, yoySchedule, iir,
                    observationLag, interpolation, 0.0, dc, calendar,
                    BusinessDayConvention.FOLLOWING);
            yyS2.setPricingEngine(sppe);

            checkSmall(yyS2.NPV(), eps,
                    "fresh yoy swap NPV!=0 from TS swap quote for pt " + j
                            + ", is " + YY_DATA.get(j).rate() / 100.0
                            + " vs YoY rate "
                            + pYYTS.yoyRate(YY_DATA.get(j).date()
                            .substract(observationLag))
                            + " at quote date "
                            + YY_DATA.get(j).date().substract(observationLag)
                            + ", NPV of a fresh yoy swap is " + yyS2.NPV()
                            + "\n      fair rate " + yyS2.fairRate()
                            + " payment " + yyS2.paymentConvention());
        }

        int jj = 3;
        for (int k = 0; k < 14; k++) {
            from = nominalTS.referenceDate().substract(
                    new Period(k, TimeUnit.MONTHS));
            to = YY_DATA.get(jj).date().substract(
                    new Period(k, TimeUnit.MONTHS));
            Schedule yoySchedule = new MakeSchedule().from(from).to(to)
                    .withConvention(BusinessDayConvention.UNADJUSTED)
                    .withCalendar(calendar)
                    .withTenor(new Period(1, TimeUnit.YEARS))
                    .backwards()
                    .toSchedule();

            YearOnYearInflationSwap yyS3 = new YearOnYearInflationSwap(
                    Swap.Type.Payer, 1000000.0, yoySchedule,
                    YY_DATA.get(jj).rate() / 100.0, dc, yoySchedule, iir,
                    observationLag, interpolation, 0.0, dc, calendar,
                    BusinessDayConvention.FOLLOWING);
            yyS3.setPricingEngine(sppe);

            checkSmall(yyS3.NPV(), 20000.0,
                    "unexpected size of aged YoY swap, aged " + k
                            + " months: YY aged NPV = " + yyS3.NPV()
                            + ", legs " + yyS3.legNPV(0) + " and "
                            + yyS3.legNPV(1));
        }

        checkBoostErrors();
    }

    @Test
    public void testZeroBpsYoYInflationSwapFairRateAndSpread() {
        message("Testing YoY inflation swap fair rate/spread with zero BPS...");

        Calendar calendar = new UnitedKingdom();
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.JULY, 2007);
        Schedule rpiSchedule = monthlySchedule(from, to);

        UKRPI rpi = new UKRPI();
        YoYInflationIndex iir = new YoYInflationIndex(rpi, null);
        for (int i = 0; i < FIX_DATA.length; i++)
            rpi.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        YieldTermStructure nominalTS = nominalTermStructure();
        Handle<YieldTermStructure> hTS = new Handle<>(nominalTS, true);
        DiscountingMultiLegSwapEngine sppe =
                new DiscountingMultiLegSwapEngine(hTS);

        Period observationLag = new Period(2, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        List<Date> yoyDates = List.of(evaluationDate,
                new Date(13, Month.AUGUST, 2012));
        List<Double> yoyRates = List.of(0.03, 0.03);
        InterpolatedYoYInflationCurve yoyTs =
                new InterpolatedYoYInflationCurve(evaluationDate, yoyDates,
                        yoyRates, iir.frequency(), dc);
        yoyTs.enableExtrapolation();

        Handle<YoYInflationTermStructure> hy = new Handle<>(yoyTs, true);
        iir = new YoYInflationIndex(rpi, hy);

        Schedule yoySchedule = new MakeSchedule()
                .from(nominalTS.referenceDate())
                .to(new Date(13, Month.AUGUST, 2012))
                .withConvention(BusinessDayConvention.UNADJUSTED)
                .withCalendar(calendar)
                .withTenor(new Period(1, TimeUnit.YEARS))
                .backwards()
                .toSchedule();

        YearOnYearInflationSwap swap = new YearOnYearInflationSwap(
                Swap.Type.Payer, 0.0, yoySchedule, 0.03, dc, yoySchedule,
                iir, observationLag, interpolation, 0.0, dc, calendar,
                BusinessDayConvention.FOLLOWING);

        swap.setPricingEngine(sppe);

        checkEqual(false, swap.isExpired(), "zero-notional swap is expired");
        checkEqual(0.0, swap.legBPS(0), "fixed leg BPS should be zero");
        checkEqual(0.0, swap.legBPS(1), "yoy leg BPS should be zero");

        checkThrows(swap::fairRate, "result not available",
                "fair rate should not be available");
        checkThrows(swap::fairSpread, "result not available",
                "fair spread should not be available");

        checkBoostErrors();
    }

    @Test
    public void testExpiredYoYInflationSwapFairRateAndSpread() {
        message("Testing YoY inflation swap fair rate/spread for expired swap...");

        Calendar calendar = new UnitedKingdom();
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.JULY, 2007);
        Schedule rpiSchedule = monthlySchedule(from, to);

        UKRPI rpi = new UKRPI();
        YoYInflationIndex iir = new YoYInflationIndex(rpi, null);
        for (int i = 0; i < FIX_DATA.length; i++)
            rpi.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        YieldTermStructure nominalTS = nominalTermStructure();
        Handle<YieldTermStructure> hTS = new Handle<>(nominalTS, true);
        DiscountingMultiLegSwapEngine sppe =
                new DiscountingMultiLegSwapEngine(hTS);

        Period observationLag = new Period(2, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;
        Date maturity = new Date(13, Month.AUGUST, 2012);

        List<Date> yoyDates = List.of(evaluationDate, maturity);
        List<Double> yoyRates = List.of(0.03, 0.03);
        InterpolatedYoYInflationCurve yoyTs =
                new InterpolatedYoYInflationCurve(evaluationDate, yoyDates,
                        yoyRates, iir.frequency(), dc);
        yoyTs.enableExtrapolation();

        Handle<YoYInflationTermStructure> hy = new Handle<>(yoyTs, true);
        iir = new YoYInflationIndex(rpi, hy);

        Schedule yoySchedule = new MakeSchedule()
                .from(nominalTS.referenceDate())
                .to(maturity)
                .withConvention(BusinessDayConvention.UNADJUSTED)
                .withCalendar(calendar)
                .withTenor(new Period(1, TimeUnit.YEARS))
                .backwards()
                .toSchedule();

        YearOnYearInflationSwap swap = new YearOnYearInflationSwap(
                Swap.Type.Payer, 1000000.0, yoySchedule, 0.03, dc, yoySchedule,
                iir, observationLag, interpolation, 0.0, dc, calendar,
                BusinessDayConvention.FOLLOWING);

        swap.setPricingEngine(sppe);

        setEvaluationDate(maturity.add(new Period(1, TimeUnit.YEARS)));

        checkEqual(true, swap.isExpired(), "swap should be expired");
        checkThrows(swap::fairRate, "result not available",
                "expired swap fair rate should not be available");
        checkThrows(swap::fairSpread, "result not available",
                "expired swap fair spread should not be available");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // inflation period and CPI interpolation tests
    // ------------------------------------------------------------------

    @Test
    public void testPeriod() {
        message("Testing inflation period...");

        int[] days = {0, 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};

        for (int year = 1950; year < 2051; ++year) {
            days[2] = Date.isLeap(year) ? 29 : 28;

            for (int i = 1; i <= 12; ++i) {
                Date d = new Date(1, Month.fromValue(i), year);
                Month month = Month.fromValue(i);

                Inflation.InflationPeriod res = Inflation.inflationPeriod(
                        d, Frequency.MONTHLY);
                if (!TimeUtils.equals(res.first, new Date(1, month, year))
                        || !TimeUtils.equals(res.second,
                        new Date(days[i], month, year)))
                    boostErrors.add("wrong Monthly inflation period for Date (1 "
                            + d + "), Start Date ( " + res.first
                            + "), End Date (" + res.second + ")");

                res = Inflation.inflationPeriod(d, Frequency.QUARTERLY);
                if ((i == 1 || i == 2 || i == 3)
                        && (!TimeUtils.equals(res.first,
                        new Date(1, Month.JANUARY, year))
                        || !TimeUtils.equals(res.second,
                        new Date(31, Month.MARCH, year))))
                    boostErrors.add("wrong Quarterly inflation period for Date (1 "
                            + d + ")");
                else if ((i == 4 || i == 5 || i == 6)
                        && (!TimeUtils.equals(res.first,
                        new Date(1, Month.APRIL, year))
                        || !TimeUtils.equals(res.second,
                        new Date(30, Month.JUNE, year))))
                    boostErrors.add("wrong Quarterly inflation period for Date (1 "
                            + d + ")");
                else if ((i == 7 || i == 8 || i == 9)
                        && (!TimeUtils.equals(res.first,
                        new Date(1, Month.JULY, year))
                        || !TimeUtils.equals(res.second,
                        new Date(30, Month.SEPTEMBER, year))))
                    boostErrors.add("wrong Quarterly inflation period for Date (1 "
                            + d + ")");
                else if ((i == 10 || i == 11 || i == 12)
                        && (!TimeUtils.equals(res.first,
                        new Date(1, Month.OCTOBER, year))
                        || !TimeUtils.equals(res.second,
                        new Date(31, Month.DECEMBER, year))))
                    boostErrors.add("wrong Quarterly inflation period for Date (1 "
                            + d + ")");

                res = Inflation.inflationPeriod(d, Frequency.SEMIANNUAL);
                if ((i > 0 && i < 7)
                        && (!TimeUtils.equals(res.first,
                        new Date(1, Month.JANUARY, year))
                        || !TimeUtils.equals(res.second,
                        new Date(30, Month.JUNE, year))))
                    boostErrors.add("wrong Semiannual inflation period for Date (1 "
                            + d + ")");
                else if ((i > 6 && i < 13)
                        && (!TimeUtils.equals(res.first,
                        new Date(1, Month.JULY, year))
                        || !TimeUtils.equals(res.second,
                        new Date(31, Month.DECEMBER, year))))
                    boostErrors.add("wrong Semiannual inflation period for Date (1 "
                            + d + ")");

                res = Inflation.inflationPeriod(d, Frequency.ANNUAL);
                if (!TimeUtils.equals(res.first,
                        new Date(1, Month.JANUARY, year))
                        || !TimeUtils.equals(res.second,
                        new Date(31, Month.DECEMBER, year)))
                    boostErrors.add("wrong Annual inflation period for Date (1 "
                            + d + ")");
            }
        }

        checkBoostErrors();
    }

    @Test
    public void testCpiFlatInterpolation() {
        message("Testing CPI flat interpolation for inflation fixings...");

        setEvaluationDate(new Date(10, Month.FEBRUARY, 2022));

        UKRPI testIndex = new UKRPI();
        testIndex.addFixing(new Date(1, Month.NOVEMBER, 2020), 293.5);
        testIndex.addFixing(new Date(1, Month.DECEMBER, 2020), 295.4);
        testIndex.addFixing(new Date(1, Month.JANUARY, 2021), 294.6);
        testIndex.addFixing(new Date(1, Month.FEBRUARY, 2021), 296.0);
        testIndex.addFixing(new Date(1, Month.MARCH, 2021), 296.9);

        double calculated = CPI.laggedFixing(testIndex,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        double expected = 293.5;
        checkClose(calculated, expected, 1e-8, "flat interpolation 1");

        calculated = CPI.laggedFixing(testIndex,
                new Date(12, Month.MAY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        expected = 296.0;
        checkClose(calculated, expected, 1e-8, "flat interpolation 2");

        calculated = CPI.laggedFixing(testIndex,
                new Date(25, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        expected = 296.9;
        checkClose(calculated, expected, 1e-8, "flat interpolation 3");

        checkBoostErrors();
    }

    @Test
    public void testCpiLinearInterpolation() {
        message("Testing CPI linear interpolation for inflation fixings...");

        setEvaluationDate(new Date(10, Month.FEBRUARY, 2022));

        UKRPI testIndex = new UKRPI();
        testIndex.addFixing(new Date(1, Month.NOVEMBER, 2020), 293.5);
        testIndex.addFixing(new Date(1, Month.DECEMBER, 2020), 295.4);
        testIndex.addFixing(new Date(1, Month.JANUARY, 2021), 294.6);
        testIndex.addFixing(new Date(1, Month.FEBRUARY, 2021), 296.0);
        testIndex.addFixing(new Date(1, Month.MARCH, 2021), 296.9);

        double calculated = CPI.laggedFixing(testIndex,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        double expected = 293.5 * (19 / 28.0) + 295.4 * (9 / 28.0);
        checkClose(calculated, expected, 1e-8, "linear interpolation 1");

        calculated = CPI.laggedFixing(testIndex,
                new Date(12, Month.MAY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        expected = 296.0 * (20 / 31.0) + 296.9 * (11 / 31.0);
        checkClose(calculated, expected, 1e-8, "linear interpolation 2");

        assertThrows(RuntimeException.class, () -> CPI.laggedFixing(testIndex,
                new Date(25, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear));

        calculated = CPI.laggedFixing(testIndex,
                new Date(1, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        expected = 296.9;
        checkClose(calculated, expected, 1e-8, "linear interpolation at period start");

        checkBoostErrors();
    }

    @Test
    public void testCpiAsIndexInterpolation() {
        message("Testing CPI as-index interpolation for inflation fixings...");

        Date today = new Date(10, Month.FEBRUARY, 2022);
        setEvaluationDate(today);

        // AsIndex requires a term structure, even for fixings in the past
        List<Date> dates = List.of(
                today.substract(new Period(3, TimeUnit.MONTHS)),
                today.add(new Period(5, TimeUnit.YEARS)));
        List<Double> rates = List.of(0.02, 0.02);
        Handle<ZeroInflationTermStructure> mockCurve = new Handle<>(
                new ZeroInflationCurve(today, dates, rates, Frequency.MONTHLY,
                        new Actual360()), true);
        UKRPI testIndex = new UKRPI(mockCurve);

        testIndex.addFixing(new Date(1, Month.NOVEMBER, 2020), 293.5);
        testIndex.addFixing(new Date(1, Month.DECEMBER, 2020), 295.4);
        testIndex.addFixing(new Date(1, Month.JANUARY, 2021), 294.6);
        testIndex.addFixing(new Date(1, Month.FEBRUARY, 2021), 296.0);
        testIndex.addFixing(new Date(1, Month.MARCH, 2021), 296.9);

        double calculated = CPI.laggedFixing(testIndex,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.AsIndex);
        double expected = 293.5;
        checkClose(calculated, expected, 1e-8, "as-index interpolation 1");

        calculated = CPI.laggedFixing(testIndex,
                new Date(12, Month.MAY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.AsIndex);
        expected = 296.0;
        checkClose(calculated, expected, 1e-8, "as-index interpolation 2");

        calculated = CPI.laggedFixing(testIndex,
                new Date(25, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.AsIndex);
        expected = 296.9;
        checkClose(calculated, expected, 1e-8, "as-index interpolation 3");

        checkBoostErrors();
    }

    @Test
    public void testCpiYoYQuotedFlatInterpolation() {
        message("Testing CPI flat interpolation for year-on-year quoted rates...");

        setEvaluationDate(new Date(10, Month.FEBRUARY, 2022));

        YYUKRPI testIndex = new YYUKRPI();
        testIndex.addFixing(new Date(1, Month.NOVEMBER, 2020), 0.02935);
        testIndex.addFixing(new Date(1, Month.DECEMBER, 2020), 0.02954);
        testIndex.addFixing(new Date(1, Month.JANUARY, 2021), 0.02946);
        testIndex.addFixing(new Date(1, Month.FEBRUARY, 2021), 0.02960);
        testIndex.addFixing(new Date(1, Month.MARCH, 2021), 0.02969);

        double calculated = CPI.laggedYoYRate(testIndex,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        double expected = 0.02935;
        checkClose(calculated, expected, 1e-8, "quoted flat YoY 1");

        calculated = CPI.laggedYoYRate(testIndex,
                new Date(25, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        expected = 0.02969;
        checkClose(calculated, expected, 1e-8, "quoted flat YoY 2");

        checkBoostErrors();
    }

    @Test
    public void testCpiYoYQuotedLinearInterpolation() {
        message("Testing CPI linear interpolation for year-on-year quoted rates...");

        setEvaluationDate(new Date(10, Month.FEBRUARY, 2022));

        YYUKRPI testIndex = new YYUKRPI();
        testIndex.addFixing(new Date(1, Month.NOVEMBER, 2020), 0.02935);
        testIndex.addFixing(new Date(1, Month.DECEMBER, 2020), 0.02954);
        testIndex.addFixing(new Date(1, Month.JANUARY, 2021), 0.02946);
        testIndex.addFixing(new Date(1, Month.FEBRUARY, 2021), 0.02960);
        testIndex.addFixing(new Date(1, Month.MARCH, 2021), 0.02969);

        double calculated = CPI.laggedYoYRate(testIndex,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        double expected = 0.02935 * (19 / 28.0) + 0.02954 * (9 / 28.0);
        checkClose(calculated, expected, 1e-8, "quoted linear YoY 1");

        calculated = CPI.laggedYoYRate(testIndex,
                new Date(12, Month.MAY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        expected = 0.02960 * (20 / 31.0) + 0.02969 * (11 / 31.0);
        checkClose(calculated, expected, 1e-8, "quoted linear YoY 2");

        checkThrows(() -> CPI.laggedYoYRate(testIndex,
                        new Date(25, Month.JUNE, 2021),
                        new Period(3, TimeUnit.MONTHS),
                        CPI.InterpolationType.Linear),
                "Missing UK YY_RPI fixing",
                "linear YoY should need April's fixing");

        calculated = CPI.laggedYoYRate(testIndex,
                new Date(1, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        expected = 0.02969;
        checkClose(calculated, expected, 1e-8, "quoted linear YoY period start");

        checkBoostErrors();
    }

    @Test
    public void testCpiYoYRatioFlatInterpolation() {
        message("Testing CPI flat interpolation for year-on-year ratios...");

        setEvaluationDate(new Date(10, Month.FEBRUARY, 2022));

        UKRPI underlying = new UKRPI();
        YoYInflationIndex testIndex1 = new YoYInflationIndex(underlying, null);

        underlying.addFixing(new Date(1, Month.NOVEMBER, 2019), 291.0);
        underlying.addFixing(new Date(1, Month.DECEMBER, 2019), 291.9);
        underlying.addFixing(new Date(1, Month.JANUARY, 2020), 290.6);
        underlying.addFixing(new Date(1, Month.FEBRUARY, 2020), 292.0);
        underlying.addFixing(new Date(1, Month.MARCH, 2020), 292.6);

        underlying.addFixing(new Date(1, Month.NOVEMBER, 2020), 293.5);
        underlying.addFixing(new Date(1, Month.DECEMBER, 2020), 295.4);
        underlying.addFixing(new Date(1, Month.JANUARY, 2021), 294.6);
        underlying.addFixing(new Date(1, Month.FEBRUARY, 2021), 296.0);
        underlying.addFixing(new Date(1, Month.MARCH, 2021), 296.9);

        double calculated = CPI.laggedYoYRate(testIndex1,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        double expected = 293.5 / 291.0 - 1;
        checkClose(calculated, expected, 1e-8, "ratio flat YoY 1");

        calculated = CPI.laggedYoYRate(testIndex1,
                new Date(25, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Flat);
        expected = 296.9 / 292.6 - 1;
        checkClose(calculated, expected, 1e-8, "ratio flat YoY 2");

        checkBoostErrors();
    }

    @Test
    public void testCpiYoYRatioLinearInterpolation() {
        message("Testing CPI linear interpolation for year-on-year ratios...");

        setEvaluationDate(new Date(10, Month.FEBRUARY, 2022));

        UKRPI underlying = new UKRPI();
        YoYInflationIndex testIndex1 = new YoYInflationIndex(underlying, null);

        underlying.addFixing(new Date(1, Month.NOVEMBER, 2019), 291.0);
        underlying.addFixing(new Date(1, Month.DECEMBER, 2019), 291.9);
        underlying.addFixing(new Date(1, Month.JANUARY, 2020), 290.6);
        underlying.addFixing(new Date(1, Month.FEBRUARY, 2020), 292.0);
        underlying.addFixing(new Date(1, Month.MARCH, 2020), 292.6);

        underlying.addFixing(new Date(1, Month.NOVEMBER, 2020), 293.5);
        underlying.addFixing(new Date(1, Month.DECEMBER, 2020), 295.4);
        underlying.addFixing(new Date(1, Month.JANUARY, 2021), 294.6);
        underlying.addFixing(new Date(1, Month.FEBRUARY, 2021), 296.0);
        underlying.addFixing(new Date(1, Month.MARCH, 2021), 296.9);

        double calculated = CPI.laggedYoYRate(testIndex1,
                new Date(10, Month.FEBRUARY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        // interpolate, then take ratio
        double expected = (293.5 * (19 / 28.0) + 295.4 * (9 / 28.0))
                / (291.0 * (20 / 29.0) + 291.9 * (9 / 29.0)) - 1;
        checkClose(calculated, expected, 1e-8, "ratio linear YoY 1");

        calculated = CPI.laggedYoYRate(testIndex1,
                new Date(12, Month.MAY, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        expected = (296.0 * (20 / 31.0) + 296.9 * (11 / 31.0))
                / (292.0 * (20 / 31.0) + 292.6 * (11 / 31.0)) - 1;
        checkClose(calculated, expected, 1e-8, "ratio linear YoY 2");

        checkThrows(() -> CPI.laggedYoYRate(testIndex1,
                        new Date(25, Month.JUNE, 2021),
                        new Period(3, TimeUnit.MONTHS),
                        CPI.InterpolationType.Linear),
                "Missing UK RPI fixing",
                "linear ratio YoY should need April's fixing");

        calculated = CPI.laggedYoYRate(testIndex1,
                new Date(1, Month.JUNE, 2021),
                new Period(3, TimeUnit.MONTHS), CPI.InterpolationType.Linear);
        expected = 296.9 / 292.6 - 1;
        checkClose(calculated, expected, 1e-8, "ratio linear YoY period start");

        checkBoostErrors();
    }

    @Test
    public void testNotifications() {
        message("Testing notifications from zero-inflation cash flow...");

        Date today = Settings.instance.evaluationDate().Date().copy();
        double nominal = 10000.0;

        List<Date> dates = List.of(
                today.substract(new Period(3, TimeUnit.MONTHS)),
                today.add(new Period(5, TimeUnit.YEARS)));
        List<Double> rates = List.of(0.02, 0.02);

        RelinkableHandle<ZeroInflationTermStructure> inflationHandle =
                new RelinkableHandle<>();
        inflationHandle.linkTo(new ZeroInflationCurve(today, dates, rates,
                Frequency.MONTHLY, new Actual360()), true);

        UKRPI index = new UKRPI(inflationHandle);
        index.addFixing(Inflation.inflationPeriod(
                today.substract(new Period(3, TimeUnit.MONTHS)),
                index.frequency()).first, 100.0);
        ZeroInflationCashFlow cashflow = new ZeroInflationCashFlow(nominal,
                index, CPI.InterpolationType.Flat, today,
                today.add(new Period(1, TimeUnit.YEARS)),
                new Period(3, TimeUnit.MONTHS),
                today.add(new Period(1, TimeUnit.YEARS)));
        cashflow.amount();

        Flag flag = new Flag();
        flag.registerWith(cashflow);
        flag.lower();

        inflationHandle.linkTo(new ZeroInflationCurve(today, dates, rates,
                Frequency.MONTHLY, new Actual360()), true);

        if (!flag.isUp())
            fail("cash flow did not notify observer of curve change");

        checkBoostErrors();
    }

    @Test
    public void testExtrapolationRegression() {
        message("Testing inflation term structure regression when extrapolating...");

        Calendar calendar = new UnitedKingdom();
        BusinessDayConvention bdc = BusinessDayConvention.MODIFIED_FOLLOWING;
        Date evaluationDate = calendar.adjust(
                new Date(13, Month.AUGUST, 2007));
        setEvaluationDate(evaluationDate);

        Date from = new Date(1, Month.JANUARY, 2005);
        Date to = new Date(1, Month.JULY, 2007);
        Schedule rpiSchedule = new MakeSchedule().from(from).to(to)
                .withFrequency(Frequency.MONTHLY).toSchedule();

        UKRPI rpi = new UKRPI();
        for (int i = 0; i < FIX_DATA.length; i++)
            rpi.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

        Handle<YieldTermStructure> nominalTS =
                new Handle<>(nominalTermStructure(), true);

        Period observationLag = new Period(3, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Frequency frequency = Frequency.MONTHLY;
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                makeZeroHelpers(ZC_DATA, observationLag, calendar, bdc, dc,
                        rpi, interpolation);

        Date baseDate = rpi.lastFixingDate();

        PiecewiseZeroInflationCurve pZITS = new PiecewiseZeroInflationCurve(
                evaluationDate, baseDate, frequency, dc, helpers);
        pZITS.enableExtrapolation();

        checkNoThrow(() -> pZITS.zeroRate(10.0),
                "zero rate extrapolation failed");

        YoYInflationIndex yoy = new YoYInflationIndex(rpi, null);

        observationLag = new Period(2, TimeUnit.MONTHS);

        List<InflationBootstrapHelper<YoYInflationTermStructure>> yoyHelpers =
                makeYoYHelpers(YY_DATA, observationLag, calendar, bdc, dc, yoy,
                        interpolation, nominalTS);

        double baseYYRate = YY_DATA.get(0).rate() / 100.0;
        PiecewiseYoYInflationCurve pYYTS = new PiecewiseYoYInflationCurve(
                evaluationDate, baseDate, baseYYRate, yoy.frequency(), dc,
                yoyHelpers);
        pYYTS.enableExtrapolation();

        checkNoThrow(() -> pYYTS.yoyRate(10.0),
                "yoy rate extrapolation failed");

        checkBoostErrors();
    }

    // ------------------------------------------------------------------
    // month-start bootstrap regression tests
    // ------------------------------------------------------------------

    private record SwapData(Period tenor, double rate) {
    }

    private static void addFixings(ZeroInflationIndex index,
                                   List<Map.Entry<Date, Double>> fixings) {
        for (Map.Entry<Date, Double> fixing : fixings)
            index.addFixing(fixing.getKey(), fixing.getValue());
    }

    private static List<InflationBootstrapHelper<ZeroInflationTermStructure>>
    makeZeroHelpersFromStartDate(List<SwapData> swapData,
                                 Period observationLag,
                                 Date startDate,
                                 Calendar calendar,
                                 BusinessDayConvention bdc,
                                 DayCounter dc,
                                 ZeroInflationIndex index,
                                 CPI.InterpolationType interpolation) {
        List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                new ArrayList<>();
        for (SwapData s : swapData) {
            Date endDate = startDate.add(s.tenor());
            helpers.add(new ZeroCouponInflationSwapHelper(
                    new Handle<>(new SimpleQuote(s.rate()), true),
                    observationLag, startDate, endDate, calendar, bdc, dc,
                    index, interpolation));
        }
        return helpers;
    }

    @Test
    public void testUsCpiLinearBootstrapAtMonthStart() {
        message("Testing US CPI bootstrap with CPI::Linear across evaluation dates...");

        List<SwapData> swapData = List.of(
                new SwapData(new Period(3, TimeUnit.MONTHS), 0.0285),
                new SwapData(new Period(4, TimeUnit.MONTHS), 0.0268),
                new SwapData(new Period(5, TimeUnit.MONTHS), 0.0252),
                new SwapData(new Period(6, TimeUnit.MONTHS), 0.0241),
                new SwapData(new Period(7, TimeUnit.MONTHS), 0.0237),
                new SwapData(new Period(8, TimeUnit.MONTHS), 0.0232),
                new SwapData(new Period(9, TimeUnit.MONTHS), 0.0229),
                new SwapData(new Period(10, TimeUnit.MONTHS), 0.0225),
                new SwapData(new Period(11, TimeUnit.MONTHS), 0.0223),
                new SwapData(new Period(1, TimeUnit.YEARS), 0.0221),
                new SwapData(new Period(18, TimeUnit.MONTHS), 0.0230),
                new SwapData(new Period(2, TimeUnit.YEARS), 0.0238),
                new SwapData(new Period(5, TimeUnit.YEARS), 0.0245),
                new SwapData(new Period(10, TimeUnit.YEARS), 0.0252),
                new SwapData(new Period(30, TimeUnit.YEARS), 0.0260));

        Calendar calendar = new UnitedStates(UnitedStates.Market.GovernmentBond);
        Period observationLag = new Period(3, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Date baseDate = new Date(1, Month.NOVEMBER, 2025);

        List<Map.Entry<Date, Double>> fixings = List.of(
                Map.entry(new Date(1, Month.JANUARY, 2025), 309.685),
                Map.entry(new Date(1, Month.FEBRUARY, 2025), 310.326),
                Map.entry(new Date(1, Month.MARCH, 2025), 311.054),
                Map.entry(new Date(1, Month.APRIL, 2025), 311.538),
                Map.entry(new Date(1, Month.MAY, 2025), 311.862),
                Map.entry(new Date(1, Month.JUNE, 2025), 312.104),
                Map.entry(new Date(1, Month.JULY, 2025), 312.332),
                Map.entry(new Date(1, Month.AUGUST, 2025), 312.558),
                Map.entry(new Date(1, Month.SEPTEMBER, 2025), 312.816),
                Map.entry(new Date(1, Month.OCTOBER, 2025), 313.025),
                Map.entry(new Date(1, Month.NOVEMBER, 2025), 313.314),
                Map.entry(new Date(1, Month.DECEMBER, 2025), 313.580));

        int failureCount = 0;

        for (Date evalDate = new Date(1, Month.FEBRUARY, 2026);
             TimeUtils.leq(evalDate, new Date(28, Month.FEBRUARY, 2026));
             evalDate = evalDate.add(1)) {
            setEvaluationDate(evalDate);

            USCPI index = new USCPI();
            addFixings(index, fixings);

            Date startDate = calendar.advance(evalDate,
                    new Period(2, TimeUnit.DAYS));
            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    makeZeroHelpersFromStartDate(swapData, observationLag,
                            startDate, calendar,
                            BusinessDayConvention.MODIFIED_FOLLOWING, dc,
                            index, CPI.InterpolationType.Linear);

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers);
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                failureCount++;
            }

            index.clearFixings();
        }

        checkEqual(0, failureCount,
                "US CPI linear bootstrap failed on some evaluation dates");
        checkBoostErrors();
    }

    @Test
    public void testEuHicpFlatBootstrapAtMonthStart() {
        message("Testing EU HICP bootstrap with CPI::Flat across evaluation dates...");

        List<SwapData> swapData = List.of(
                new SwapData(new Period(1, TimeUnit.YEARS), 0.0182),
                new SwapData(new Period(2, TimeUnit.YEARS), 0.0178),
                new SwapData(new Period(3, TimeUnit.YEARS), 0.0185),
                new SwapData(new Period(4, TimeUnit.YEARS), 0.0188),
                new SwapData(new Period(5, TimeUnit.YEARS), 0.0190),
                new SwapData(new Period(7, TimeUnit.YEARS), 0.0195),
                new SwapData(new Period(10, TimeUnit.YEARS), 0.0201),
                new SwapData(new Period(15, TimeUnit.YEARS), 0.0210),
                new SwapData(new Period(20, TimeUnit.YEARS), 0.0218),
                new SwapData(new Period(30, TimeUnit.YEARS), 0.0229));

        Calendar calendar = new Target();
        Period observationLag = new Period(3, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Date baseDate = new Date(1, Month.DECEMBER, 2025);

        List<Map.Entry<Date, Double>> fixings = List.of(
                Map.entry(new Date(1, Month.JANUARY, 2025), 126.42),
                Map.entry(new Date(1, Month.FEBRUARY, 2025), 126.81),
                Map.entry(new Date(1, Month.MARCH, 2025), 127.19),
                Map.entry(new Date(1, Month.APRIL, 2025), 127.51),
                Map.entry(new Date(1, Month.MAY, 2025), 127.62),
                Map.entry(new Date(1, Month.JUNE, 2025), 127.85),
                Map.entry(new Date(1, Month.JULY, 2025), 127.23),
                Map.entry(new Date(1, Month.AUGUST, 2025), 127.58),
                Map.entry(new Date(1, Month.SEPTEMBER, 2025), 128.07),
                Map.entry(new Date(1, Month.OCTOBER, 2025), 128.41),
                Map.entry(new Date(1, Month.NOVEMBER, 2025), 128.62),
                Map.entry(new Date(1, Month.DECEMBER, 2025), 128.89));

        int failureCount = 0;
        int globalFailureCount = 0;

        for (Date evalDate = new Date(1, Month.FEBRUARY, 2026);
             TimeUtils.leq(evalDate, new Date(28, Month.FEBRUARY, 2026));
             evalDate = evalDate.add(1)) {
            setEvaluationDate(evalDate);

            EUHICPXT index = new EUHICPXT();
            addFixings(index, fixings);

            Date startDate = calendar.advance(evalDate,
                    new Period(2, TimeUnit.DAYS));
            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    makeZeroHelpersFromStartDate(swapData, observationLag,
                            startDate, calendar,
                            BusinessDayConvention.MODIFIED_FOLLOWING, dc,
                            index, CPI.InterpolationType.Flat);

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers);
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                failureCount++;
            }

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers,
                                new InflationGlobalBootstrap());
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                globalFailureCount++;
            }

            index.clearFixings();
        }

        checkEqual(0, failureCount, "EU HICP iterative bootstrap failures");
        checkEqual(0, globalFailureCount, "EU HICP global bootstrap failures");
        checkBoostErrors();
    }

    @Test
    public void testUkRpiFlatBootstrapAtMonthStart() {
        message("Testing UK RPI bootstrap with CPI::Flat across evaluation dates...");

        List<SwapData> swapData = List.of(
                new SwapData(new Period(1, TimeUnit.YEARS), 0.0335),
                new SwapData(new Period(2, TimeUnit.YEARS), 0.0328),
                new SwapData(new Period(3, TimeUnit.YEARS), 0.0322),
                new SwapData(new Period(5, TimeUnit.YEARS), 0.0318),
                new SwapData(new Period(7, TimeUnit.YEARS), 0.0316),
                new SwapData(new Period(10, TimeUnit.YEARS), 0.0315),
                new SwapData(new Period(15, TimeUnit.YEARS), 0.0320),
                new SwapData(new Period(20, TimeUnit.YEARS), 0.0325),
                new SwapData(new Period(30, TimeUnit.YEARS), 0.0330),
                new SwapData(new Period(50, TimeUnit.YEARS), 0.0332));

        Calendar calendar = new UnitedKingdom();
        Period observationLag = new Period(2, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Date baseDate = new Date(1, Month.DECEMBER, 2025);

        List<Map.Entry<Date, Double>> fixings = List.of(
                Map.entry(new Date(1, Month.JANUARY, 2025), 378.2),
                Map.entry(new Date(1, Month.FEBRUARY, 2025), 379.1),
                Map.entry(new Date(1, Month.MARCH, 2025), 380.3),
                Map.entry(new Date(1, Month.APRIL, 2025), 381.5),
                Map.entry(new Date(1, Month.MAY, 2025), 382.0),
                Map.entry(new Date(1, Month.JUNE, 2025), 382.4),
                Map.entry(new Date(1, Month.JULY, 2025), 381.8),
                Map.entry(new Date(1, Month.AUGUST, 2025), 382.1),
                Map.entry(new Date(1, Month.SEPTEMBER, 2025), 383.0),
                Map.entry(new Date(1, Month.OCTOBER, 2025), 383.5),
                Map.entry(new Date(1, Month.NOVEMBER, 2025), 383.9),
                Map.entry(new Date(1, Month.DECEMBER, 2025), 384.2));

        int failureCount = 0;
        int globalFailureCount = 0;

        for (Date evalDate = new Date(1, Month.FEBRUARY, 2026);
             TimeUtils.leq(evalDate, new Date(28, Month.FEBRUARY, 2026));
             evalDate = evalDate.add(1)) {
            setEvaluationDate(evalDate);

            UKRPI index = new UKRPI();
            addFixings(index, fixings);

            // UK RPI: T+0 settlement
            Date startDate = evalDate;
            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    makeZeroHelpersFromStartDate(swapData, observationLag,
                            startDate, calendar,
                            BusinessDayConvention.MODIFIED_FOLLOWING, dc,
                            index, CPI.InterpolationType.Flat);

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers);
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                failureCount++;
            }

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers,
                                new InflationGlobalBootstrap());
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                globalFailureCount++;
            }

            index.clearFixings();
        }

        checkEqual(0, failureCount, "UK RPI iterative bootstrap failures");
        checkEqual(0, globalFailureCount, "UK RPI global bootstrap failures");
        checkBoostErrors();
    }

    @Test
    public void testUsCpiLinearGlobalBootstrapAtMonthStart() {
        message("Testing US CPI bootstrap with GlobalBootstrap across evaluation dates...");

        List<SwapData> swapData = List.of(
                new SwapData(new Period(3, TimeUnit.MONTHS), 0.0285),
                new SwapData(new Period(4, TimeUnit.MONTHS), 0.0268),
                new SwapData(new Period(5, TimeUnit.MONTHS), 0.0252),
                new SwapData(new Period(6, TimeUnit.MONTHS), 0.0241),
                new SwapData(new Period(7, TimeUnit.MONTHS), 0.0237),
                new SwapData(new Period(8, TimeUnit.MONTHS), 0.0232),
                new SwapData(new Period(9, TimeUnit.MONTHS), 0.0229),
                new SwapData(new Period(10, TimeUnit.MONTHS), 0.0225),
                new SwapData(new Period(11, TimeUnit.MONTHS), 0.0223),
                new SwapData(new Period(1, TimeUnit.YEARS), 0.0221),
                new SwapData(new Period(18, TimeUnit.MONTHS), 0.0230),
                new SwapData(new Period(2, TimeUnit.YEARS), 0.0238),
                new SwapData(new Period(5, TimeUnit.YEARS), 0.0245),
                new SwapData(new Period(10, TimeUnit.YEARS), 0.0252),
                new SwapData(new Period(30, TimeUnit.YEARS), 0.0260));

        Calendar calendar = new UnitedStates(UnitedStates.Market.GovernmentBond);
        Period observationLag = new Period(3, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Date baseDate = new Date(1, Month.NOVEMBER, 2025);

        List<Map.Entry<Date, Double>> fixings = List.of(
                Map.entry(new Date(1, Month.JANUARY, 2025), 309.685),
                Map.entry(new Date(1, Month.FEBRUARY, 2025), 310.326),
                Map.entry(new Date(1, Month.MARCH, 2025), 311.054),
                Map.entry(new Date(1, Month.APRIL, 2025), 311.538),
                Map.entry(new Date(1, Month.MAY, 2025), 311.862),
                Map.entry(new Date(1, Month.JUNE, 2025), 312.104),
                Map.entry(new Date(1, Month.JULY, 2025), 312.332),
                Map.entry(new Date(1, Month.AUGUST, 2025), 312.558),
                Map.entry(new Date(1, Month.SEPTEMBER, 2025), 312.816),
                Map.entry(new Date(1, Month.OCTOBER, 2025), 313.025),
                Map.entry(new Date(1, Month.NOVEMBER, 2025), 313.314),
                Map.entry(new Date(1, Month.DECEMBER, 2025), 313.580));

        int failureCount = 0;

        for (Date evalDate = new Date(1, Month.FEBRUARY, 2026);
             TimeUtils.leq(evalDate, new Date(28, Month.FEBRUARY, 2026));
             evalDate = evalDate.add(1)) {
            setEvaluationDate(evalDate);

            USCPI index = new USCPI();
            addFixings(index, fixings);

            Date startDate = calendar.advance(evalDate,
                    new Period(2, TimeUnit.DAYS));
            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    makeZeroHelpersFromStartDate(swapData, observationLag,
                            startDate, calendar,
                            BusinessDayConvention.MODIFIED_FOLLOWING, dc,
                            index, CPI.InterpolationType.Linear);

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers,
                                new InflationGlobalBootstrap());
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                failureCount++;
            }

            index.clearFixings();
        }

        checkEqual(0, failureCount,
                "US CPI global bootstrap failed on some evaluation dates");
        checkBoostErrors();
    }

    @Test
    public void testPillarCollisionWithDifferentMonthLengths() {
        message("Testing CPI::Linear pillar assignment across months of different length...");

        List<SwapData> swapData = List.of(
                new SwapData(new Period(3, TimeUnit.MONTHS), 0.0285),
                new SwapData(new Period(4, TimeUnit.MONTHS), 0.0268),
                new SwapData(new Period(5, TimeUnit.MONTHS), 0.0252),
                new SwapData(new Period(6, TimeUnit.MONTHS), 0.0241),
                new SwapData(new Period(7, TimeUnit.MONTHS), 0.0237),
                new SwapData(new Period(8, TimeUnit.MONTHS), 0.0232),
                new SwapData(new Period(9, TimeUnit.MONTHS), 0.0229),
                new SwapData(new Period(10, TimeUnit.MONTHS), 0.0225),
                new SwapData(new Period(11, TimeUnit.MONTHS), 0.0223),
                new SwapData(new Period(1, TimeUnit.YEARS), 0.0221),
                new SwapData(new Period(13, TimeUnit.MONTHS), 0.0220),
                new SwapData(new Period(18, TimeUnit.MONTHS), 0.0230),
                new SwapData(new Period(2, TimeUnit.YEARS), 0.0238),
                new SwapData(new Period(5, TimeUnit.YEARS), 0.0245),
                new SwapData(new Period(10, TimeUnit.YEARS), 0.0252),
                new SwapData(new Period(30, TimeUnit.YEARS), 0.0260));

        Calendar calendar = new NullCalendar();
        Period observationLag = new Period(3, TimeUnit.MONTHS);
        DayCounter dc = new Thirty360(Thirty360.Convention.BondBasis);
        Date baseDate = new Date(1, Month.NOVEMBER, 2025);

        List<Map.Entry<Date, Double>> fixings = List.of(
                Map.entry(new Date(1, Month.JANUARY, 2025), 309.685),
                Map.entry(new Date(1, Month.FEBRUARY, 2025), 310.326),
                Map.entry(new Date(1, Month.MARCH, 2025), 311.054),
                Map.entry(new Date(1, Month.APRIL, 2025), 311.538),
                Map.entry(new Date(1, Month.MAY, 2025), 311.862),
                Map.entry(new Date(1, Month.JUNE, 2025), 312.104),
                Map.entry(new Date(1, Month.JULY, 2025), 312.332),
                Map.entry(new Date(1, Month.AUGUST, 2025), 312.558),
                Map.entry(new Date(1, Month.SEPTEMBER, 2025), 312.816),
                Map.entry(new Date(1, Month.OCTOBER, 2025), 313.025),
                Map.entry(new Date(1, Month.NOVEMBER, 2025), 313.314),
                Map.entry(new Date(1, Month.DECEMBER, 2025), 313.580),
                Map.entry(new Date(1, Month.JANUARY, 2026), 314.012),
                Map.entry(new Date(1, Month.FEBRUARY, 2026), 314.382),
                Map.entry(new Date(1, Month.MARCH, 2026), 314.715));

        int failureCount = 0;

        // Loop February and March with T+0 settlement
        for (Date evalDate = new Date(1, Month.FEBRUARY, 2026);
             TimeUtils.leq(evalDate, new Date(31, Month.MARCH, 2026));
             evalDate = evalDate.add(1)) {
            setEvaluationDate(evalDate);

            USCPI index = new USCPI();
            addFixings(index, fixings);

            Date startDate = evalDate; // T+0 settlement
            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    makeZeroHelpersFromStartDate(swapData, observationLag,
                            startDate, calendar,
                            BusinessDayConvention.UNADJUSTED, dc, index,
                            CPI.InterpolationType.Linear);

            try {
                PiecewiseZeroInflationCurve curve =
                        new PiecewiseZeroInflationCurve(evalDate, baseDate,
                                Frequency.MONTHLY, dc, helpers);
                curve.zeroRate(evalDate.add(new Period(1, TimeUnit.YEARS)));
            } catch (RuntimeException e) {
                failureCount++;
            }

            index.clearFixings();
        }

        checkEqual(0, failureCount,
                "CPI::Linear pillar assignment failed across month lengths");
        checkBoostErrors();
    }

    // ------------------------------------------------------------------

    private static final class Flag implements Observer {
        private boolean up_ = false;
        private final Set<Observable> observables_ = new HashSet<>();

        void raise() {
            up_ = true;
        }

        void lower() {
            up_ = false;
        }

        boolean isUp() {
            return up_;
        }

        @Override
        public void registerWith(Observable observable) {
            observable.registerObserver(this);
            observables_.add(observable);
        }

        @Override
        public void unregisterWithAll() {
            for (Observable observable : observables_)
                observable.unregisterObserver(this);
            observables_.clear();
        }

        @Override
        public void unregisterWith(Observable o) {
            o.unregisterObserver(this);
            observables_.remove(o);
        }

        @Override
        public void update() {
            raise();
        }
    }
}
