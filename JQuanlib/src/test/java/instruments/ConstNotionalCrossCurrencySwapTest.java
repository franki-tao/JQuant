package instruments;

import jquant.CashFlow;
import jquant.Currency;
import jquant.Handle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.IborCoupon;
import jquant.cashflows.IborLeg;
import jquant.cashflows.SimpleCashFlow;
import jquant.indexes.Currencies;
import jquant.indexes.GBPLibor;
import jquant.indexes.IndexManager;
import jquant.indexes.USDLibor;
import jquant.instruments.ConstNotionalCrossCurrencySwap;
import jquant.patterns.Observer;
import jquant.pricingengines.swap.DiscountingConstNotionalCrossCurrencySwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.DiscountCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.Switzerland;
import jquant.time.calendars.Turkey;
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
 * Official QuantLib {@code test-suite/constnotionalcrosscurrencyswap.cpp}
 * tests (suite {@code ConstNotionalCrossCurrencySwapTests}).
 *
 * <p>Official {@code CHECK_XCCY_SWAP_RESULT} is an absolute comparison and
 * accumulates errors via {@code BOOST_ERROR}.
 */
public class ConstNotionalCrossCurrencySwapTest {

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

    /** Official {@code makeQuoteHandle}. */
    private static Handle<jquant.Quote> makeQuoteHandle(double value) {
        return new Handle<>(new SimpleQuote(value), true);
    }

    private static Handle<YieldTermStructure> curve(List<Date> dates,
                                                    double[] dfs) {
        return new Handle<>(new DiscountCurve(dates, dfs, new Actual365Fixed()),
                true);
    }

    /** Data for the tests. */
    private static class CommonVars {
        final Date today;
        final Date startDate;
        final Date endDate;
        final Calendar payCalendar;
        final DateGenerationRule rule;
        final BusinessDayConvention convention;
        final boolean endOfMonth;
        final jquant.time.DayCounter dc;

        CommonVars(Calendar c, BusinessDayConvention conv,
                   DateGenerationRule r) {
            payCalendar = c;
            today = new Date(11, Month.SEPTEMBER, 2018);
            Settings.instance.evaluationDate().equal(today);
            startDate = payCalendar.advance(today,
                    new Period(2, TimeUnit.DAYS));
            endDate = payCalendar.advance(today,
                    new Period(5, TimeUnit.YEARS));
            rule = r;
            convention = conv;
            endOfMonth = false;
            dc = new Actual365Fixed();
        }
    }

    // ------------------------------------------------------------------
    // Official discount/projection curves, transcribed verbatim.
    // ------------------------------------------------------------------

    static Handle<YieldTermStructure> CHFDiscountCurve() {
        List<Date> dates = new ArrayList<>();
        double[] dfs = new double[27];

        dates.add(new Date(11, Month.SEPTEMBER, 2018));
        dfs[0] = 1.0;
        dates.add(new Date(14, Month.SEPTEMBER, 2018));
        dfs[1] = 0.99998;
        dates.add(new Date(20, Month.SEPTEMBER, 2018));
        dfs[2] = 0.99975;
        dates.add(new Date(27, Month.SEPTEMBER, 2018));
        dfs[3] = 0.99945;
        dates.add(new Date(4, Month.OCTOBER, 2018));
        dfs[4] = 0.99910;
        dates.add(new Date(15, Month.OCTOBER, 2018));
        dfs[5] = 0.99855;
        dates.add(new Date(13, Month.NOVEMBER, 2018));
        dfs[6] = 0.99700;
        dates.add(new Date(13, Month.DECEMBER, 2018));
        dfs[7] = 0.99540;
        dates.add(new Date(14, Month.JANUARY, 2019));
        dfs[8] = 0.99360;
        dates.add(new Date(13, Month.FEBRUARY, 2019));
        dfs[9] = 0.99190;
        dates.add(new Date(13, Month.MARCH, 2019));
        dfs[10] = 0.99030;
        dates.add(new Date(13, Month.JUNE, 2019));
        dfs[11] = 0.98430;
        dates.add(new Date(13, Month.SEPTEMBER, 2019));
        dfs[12] = 0.97800;
        dates.add(new Date(13, Month.MARCH, 2020));
        dfs[13] = 0.96500;
        dates.add(new Date(14, Month.SEPTEMBER, 2020));
        dfs[14] = 0.95200;
        dates.add(new Date(13, Month.SEPTEMBER, 2021));
        dfs[15] = 0.92700;
        dates.add(new Date(13, Month.SEPTEMBER, 2022));
        dfs[16] = 0.90300;
        dates.add(new Date(13, Month.SEPTEMBER, 2023));
        dfs[17] = 0.88000;
        dates.add(new Date(15, Month.SEPTEMBER, 2025));
        dfs[18] = 0.83600;
        dates.add(new Date(13, Month.SEPTEMBER, 2028));
        dfs[19] = 0.77300;
        dates.add(new Date(13, Month.SEPTEMBER, 2030));
        dfs[20] = 0.73400;
        dates.add(new Date(13, Month.SEPTEMBER, 2033));
        dfs[21] = 0.67800;
        dates.add(new Date(13, Month.SEPTEMBER, 2038));
        dfs[22] = 0.59600;
        dates.add(new Date(14, Month.SEPTEMBER, 2043));
        dfs[23] = 0.52800;
        dates.add(new Date(14, Month.SEPTEMBER, 2048));
        dfs[24] = 0.46800;
        dates.add(new Date(13, Month.SEPTEMBER, 2058));
        dfs[25] = 0.36700;
        dates.add(new Date(13, Month.SEPTEMBER, 2068));
        dfs[26] = 0.29700;

        return curve(dates, dfs);
    }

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

    static Handle<YieldTermStructure> TRYDiscountCurve() {
        List<Date> dates = new ArrayList<>();
        double[] dfs = new double[18];

        dates.add(new Date(11, Month.SEPTEMBER, 2018));
        dfs[0] = 1;
        dates.add(new Date(15, Month.OCTOBER, 2018));
        dfs[1] = 0.979316826759248;
        dates.add(new Date(13, Month.NOVEMBER, 2018));
        dfs[2] = 0.959997676372812;
        dates.add(new Date(13, Month.DECEMBER, 2018));
        dfs[3] = 0.939987819768341;
        dates.add(new Date(14, Month.JANUARY, 2019));
        dfs[4] = 0.917879348095857;
        dates.add(new Date(13, Month.FEBRUARY, 2019));
        dfs[5] = 0.897309447005875;
        dates.add(new Date(13, Month.MARCH, 2019));
        dfs[6] = 0.878377243062539;
        dates.add(new Date(13, Month.SEPTEMBER, 2019));
        dfs[7] = 0.76374502801031;
        dates.add(new Date(14, Month.SEPTEMBER, 2020));
        dfs[8] = 0.595566112318217;
        dates.add(new Date(13, Month.SEPTEMBER, 2021));
        dfs[9] = 0.483132147134316;
        dates.add(new Date(13, Month.SEPTEMBER, 2022));
        dfs[10] = 0.402466076327945;
        dates.add(new Date(13, Month.SEPTEMBER, 2023));
        dfs[11] = 0.345531820837392;
        dates.add(new Date(13, Month.SEPTEMBER, 2024));
        dfs[12] = 0.298070398810781;
        dates.add(new Date(13, Month.SEPTEMBER, 2025));
        dfs[13] = 0.264039803303106;
        dates.add(new Date(13, Month.SEPTEMBER, 2026));
        dfs[14] = 0.237813130821584;
        dates.add(new Date(13, Month.SEPTEMBER, 2027));
        dfs[15] = 0.216456097559999;
        dates.add(new Date(13, Month.SEPTEMBER, 2028));
        dfs[16] = 0.200289181912326;
        dates.add(new Date(13, Month.SEPTEMBER, 2033));
        dfs[17] = 0.122659501286113;

        return curve(dates, dfs);
    }

    // ------------------------------------------------------------------
    // Official helper functions.
    // ------------------------------------------------------------------

    private static ConstNotionalCrossCurrencySwap makeFixFixXCCYSwap(
            double leg1Nominal, double spotFx) {
        Calendar payCalendar = new JointCalendar(
                new UnitedStates(UnitedStates.Market.Settlement),
                new Switzerland());

        CommonVars vars = new CommonVars(payCalendar,
                BusinessDayConvention.FOLLOWING, DateGenerationRule.FORWARD);

        Schedule schedule = new Schedule(
                vars.startDate, vars.endDate, new Period(3, TimeUnit.MONTHS),
                payCalendar, vars.convention, vars.convention, vars.rule,
                vars.endOfMonth, new Date(), new Date());

        double usdRate = 0.0575;
        double chfRate = 0.0201;

        // USD Leg
        List<CashFlow> usdLeg = new FixedRateLeg(schedule)
                .withNotionals(leg1Nominal)
                .withCouponRates(usdRate, vars.dc)
                .withPaymentAdjustment(vars.convention)
                .withPaymentCalendar(vars.payCalendar)
                .leg();
        Date aDate = payCalendar.adjust(schedule.dates().get(0),
                vars.convention);
        CashFlow initialCapitalFlow = new SimpleCashFlow(-leg1Nominal, aDate);
        CashFlow finalCapitalFlow = new SimpleCashFlow(leg1Nominal,
                usdLeg.get(usdLeg.size() - 1).date());
        usdLeg.add(0, initialCapitalFlow);
        usdLeg.add(finalCapitalFlow);

        // CHF Leg
        List<CashFlow> chfLeg = new FixedRateLeg(schedule)
                .withNotionals(leg1Nominal * spotFx)
                .withCouponRates(chfRate, vars.dc)
                .withPaymentAdjustment(vars.convention)
                .withPaymentCalendar(vars.payCalendar)
                .leg();
        CashFlow initialCHFCapitalFlow = new SimpleCashFlow(
                -leg1Nominal * spotFx, aDate);
        CashFlow finalCHFCapitalFlow = new SimpleCashFlow(
                leg1Nominal * spotFx, chfLeg.get(chfLeg.size() - 1).date());
        chfLeg.add(0, initialCHFCapitalFlow);
        chfLeg.add(finalCHFCapitalFlow);

        // Create swap
        return new ConstNotionalCrossCurrencySwap(
                usdLeg, Currencies.usd(), chfLeg, Currencies.chf());
    }

    private static ConstNotionalCrossCurrencySwap makeFixFloatXCCYSwap(
            double leg1Nominal, double spotFx) {
        Calendar payCalendar = new JointCalendar(
                new UnitedStates(UnitedStates.Market.Settlement),
                new UnitedKingdom(), new Turkey());

        CommonVars vars = new CommonVars(payCalendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.BACKWARD);
        BusinessDayConvention payConvention = BusinessDayConvention.FOLLOWING;

        Schedule floatSchedule = new Schedule(
                vars.startDate, vars.endDate, new Period(3, TimeUnit.MONTHS),
                payCalendar, vars.convention, vars.convention, vars.rule,
                vars.endOfMonth, new Date(), new Date());

        Schedule fixSchedule = new Schedule(
                vars.startDate, vars.endDate, new Period(1, TimeUnit.YEARS),
                payCalendar, vars.convention, vars.convention, vars.rule,
                vars.endOfMonth, new Date(), new Date());

        // TRY Leg
        double tryRate = 0.249;
        List<CashFlow> tryLeg = new FixedRateLeg(fixSchedule)
                .withNotionals(leg1Nominal * spotFx)
                .withCouponRates(tryRate, vars.dc)
                .withPaymentAdjustment(payConvention)
                .withPaymentCalendar(payCalendar)
                .leg();
        Date aDate = payCalendar.adjust(fixSchedule.dates().get(0),
                vars.convention);
        CashFlow initialTRYCapitalFlow = new SimpleCashFlow(
                -leg1Nominal * spotFx, aDate);
        CashFlow finalTRYCapitalFlow = new SimpleCashFlow(
                leg1Nominal * spotFx, tryLeg.get(tryLeg.size() - 1).date());
        tryLeg.add(0, initialTRYCapitalFlow);
        tryLeg.add(finalTRYCapitalFlow);

        // USD Leg
        USDLibor usdlibor3M = new USDLibor(
                new Period(3, TimeUnit.MONTHS), USDProjectionCurve());
        List<CashFlow> usdLeg = new IborLeg(floatSchedule, usdlibor3M)
                .withNotionals(leg1Nominal)
                .withPaymentAdjustment(payConvention)
                .withPaymentCalendar(payCalendar)
                .leg();
        aDate = payCalendar.adjust(floatSchedule.dates().get(0),
                vars.convention);
        CashFlow initialUSDNotionalExchange = new SimpleCashFlow(
                -leg1Nominal, aDate);
        usdLeg.add(0, initialUSDNotionalExchange);
        CashFlow finalUSDNotionalExchange = new SimpleCashFlow(
                leg1Nominal, usdLeg.get(usdLeg.size() - 1).date());
        usdLeg.add(finalUSDNotionalExchange);

        // Create swap
        return new ConstNotionalCrossCurrencySwap(
                tryLeg, Currencies.tryCurrency(), usdLeg, Currencies.usd());
    }

    private static ConstNotionalCrossCurrencySwap makeFloatFloatXCCYSwap(
            double leg1Nominal, double spotFx) {
        Calendar payCalendar = new JointCalendar(
                new UnitedStates(UnitedStates.Market.Settlement),
                new UnitedKingdom());

        CommonVars vars = new CommonVars(payCalendar,
                BusinessDayConvention.FOLLOWING, DateGenerationRule.FORWARD);

        Schedule schedule = new Schedule(
                vars.startDate, vars.endDate, new Period(3, TimeUnit.MONTHS),
                payCalendar, vars.convention, vars.convention, vars.rule,
                vars.endOfMonth, new Date(), new Date());

        // USD Leg
        USDLibor usdlibor3M = new USDLibor(
                new Period(3, TimeUnit.MONTHS), USDProjectionCurve());
        List<CashFlow> usdLeg = new IborLeg(schedule, usdlibor3M)
                .withNotionals(leg1Nominal)
                .withPaymentAdjustment(vars.convention)
                .withPaymentCalendar(payCalendar)
                .leg();
        Date aDate = payCalendar.adjust(schedule.dates().get(0));
        CashFlow initialUSDNotionalExchange = new SimpleCashFlow(
                -leg1Nominal, aDate);
        usdLeg.add(0, initialUSDNotionalExchange);
        CashFlow finalUSDNotionalExchange = new SimpleCashFlow(
                leg1Nominal, usdLeg.get(usdLeg.size() - 1).date());
        usdLeg.add(finalUSDNotionalExchange);

        // GBP Leg
        GBPLibor gbpLibor3M = new GBPLibor(
                new Period(3, TimeUnit.MONTHS), GBPProjectionCurve());
        List<CashFlow> gbpLeg = new IborLeg(schedule, gbpLibor3M)
                .withNotionals(leg1Nominal * spotFx)
                .withPaymentAdjustment(vars.convention)
                .withPaymentCalendar(payCalendar)
                .leg();
        CashFlow initialGBPNotionalExchange = new SimpleCashFlow(
                -leg1Nominal * spotFx, aDate);
        gbpLeg.add(0, initialGBPNotionalExchange);
        CashFlow finalGBPNotionalExchange = new SimpleCashFlow(
                leg1Nominal * spotFx, gbpLeg.get(gbpLeg.size() - 1).date());
        gbpLeg.add(finalGBPNotionalExchange);

        // Create swap
        return new ConstNotionalCrossCurrencySwap(
                usdLeg, Currencies.usd(), gbpLeg, Currencies.gbp());
    }

    @Test
    public void testFixFixXCCYSwapPricing() {
        message("Test fix/fix cross-currency swap pricing against known results...");

        // Create swap
        double USDNominal = 125_000_000;
        double spotFx = 1.22;
        ConstNotionalCrossCurrencySwap xccySwap =
                makeFixFixXCCYSwap(USDNominal, spotFx);

        // Attach pricing engine
        Handle<jquant.Quote> fxSpotQuote = makeQuoteHandle(1.0 / spotFx);
        DiscountingConstNotionalCrossCurrencySwapEngine engine =
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), USDDiscountCurve(),
                        Currencies.chf(), CHFDiscountCurve(), fxSpotQuote);

        xccySwap.setPricingEngine(engine);

        // Check values
        double tolerance = 0.01;
        double expNpv = -21108172.67;

        checkXccySwapResult("NPV", xccySwap.NPV(), expNpv, tolerance);

        double expPayLegNpv = -17892458.36;
        double expPayLegBps = -58317.61;
        checkXccySwapResult("Leg 0 NPV", xccySwap.legNPV(0), expPayLegNpv, tolerance);
        checkXccySwapResult("Leg 0 BPS", xccySwap.legBPS(0), expPayLegBps, tolerance);
        checkXccySwapResult("Leg 0 inCcyNPV", xccySwap.inCcyLegNPV(0), expPayLegNpv, tolerance);
        checkXccySwapResult("Leg 0 inCcyBPS", xccySwap.inCcyLegBPS(0), expPayLegBps, tolerance);

        double expRecLegNpv = -3215714.30;
        double expRecLegBps = 58542.62;
        checkXccySwapResult("Leg 1 NPV", xccySwap.legNPV(1), expRecLegNpv, tolerance);
        checkXccySwapResult("Leg 1 BPS", xccySwap.legBPS(1), expRecLegBps, tolerance);
        checkXccySwapResult("Leg 1 inCcyNPV", xccySwap.inCcyLegNPV(1),
                expRecLegNpv * spotFx, tolerance * spotFx);
        checkXccySwapResult("Leg 1 inCcyBPS", xccySwap.inCcyLegBPS(1),
                expRecLegBps * spotFx, tolerance * spotFx);

        checkBoostErrors();
    }

    @Test
    public void testFloatFixXCCYSwapPricing() {
        message("Test float/fix cross-currency swap pricing against known results...");

        boolean usingAtParCoupons =
                IborCoupon.Settings.instance().usingAtParCoupons();

        // Create swap
        double USDNominal = 10_000_000;
        double spotFx = 6.4304;
        ConstNotionalCrossCurrencySwap xccySwap =
                makeFixFloatXCCYSwap(USDNominal, spotFx);

        // Attach pricing engine
        Handle<jquant.Quote> fxSpotQuote = makeQuoteHandle(1.0 / spotFx);
        DiscountingConstNotionalCrossCurrencySwapEngine engine =
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), USDDiscountCurve(),
                        Currencies.tryCurrency(), TRYDiscountCurve(), fxSpotQuote);
        xccySwap.setPricingEngine(engine);

        // Check values
        double tolerance = 0.01;

        double expNpv = usingAtParCoupons ? 218961.99 : 218981.99;
        double npv = xccySwap.NPV();
        checkXccySwapResult("NPV", npv, expNpv, tolerance);

        double expPayLegNpv = 77054.99;
        double expPayLegBps = -2591.34;
        checkXccySwapResult("Leg 0 NPV", xccySwap.legNPV(0), expPayLegNpv, tolerance);
        checkXccySwapResult("Leg 0 BPS", xccySwap.legBPS(0), expPayLegBps, tolerance);
        checkXccySwapResult("Leg 0 inCcyNPV", xccySwap.inCcyLegNPV(0),
                expPayLegNpv * spotFx, tolerance * spotFx);
        checkXccySwapResult("Leg 0 inCcyBPS", xccySwap.inCcyLegBPS(0),
                expPayLegBps * spotFx, tolerance * spotFx);

        double expRecLegNpv = usingAtParCoupons ? 141906.99 : 141926.99;
        double expRecLegBps = 4730.19;
        checkXccySwapResult("Leg 1 NPV", xccySwap.legNPV(1), expRecLegNpv, tolerance);
        checkXccySwapResult("Leg 1 BPS", xccySwap.legBPS(1), expRecLegBps, tolerance);
        checkXccySwapResult("Leg 1 inCcyNPV", xccySwap.inCcyLegNPV(1), expRecLegNpv, tolerance);
        checkXccySwapResult("Leg 1 inCcyBPS", xccySwap.inCcyLegBPS(1), expRecLegBps, tolerance);

        checkBoostErrors();
    }

    @Test
    public void testFloatFloatXCCYSwapPricing() {
        message("Test float/float cross-currency swap pricing against known results...");

        boolean usingAtParCoupons =
                IborCoupon.Settings.instance().usingAtParCoupons();

        // Create swap
        double USDNominal = 125_000_000;
        double spotFx = 1.35;
        ConstNotionalCrossCurrencySwap xccySwap =
                makeFloatFloatXCCYSwap(USDNominal, spotFx);

        // Attach pricing engine
        Handle<jquant.Quote> fxSpotQuote = makeQuoteHandle(1.0 / spotFx);
        DiscountingConstNotionalCrossCurrencySwapEngine engine =
                new DiscountingConstNotionalCrossCurrencySwapEngine(
                        Currencies.usd(), USDDiscountCurve(),
                        Currencies.gbp(), GBPDiscountCurve(), fxSpotQuote);

        xccySwap.setPricingEngine(engine);

        // Check values
        double tolerance = 0.01;

        double expNpv = 0.00;
        checkXccySwapResult("NPV", xccySwap.NPV(), expNpv, tolerance);

        double expPayLegNpv = usingAtParCoupons ? -1773829.64 : -1773772.22;
        double expPayLegBps = -59127.58;
        checkXccySwapResult("Leg 0 NPV", xccySwap.legNPV(0), expPayLegNpv, tolerance);
        checkXccySwapResult("Leg 0 BPS", xccySwap.legBPS(0), expPayLegBps, tolerance);
        checkXccySwapResult("Leg 0 inCcyNPV", xccySwap.inCcyLegNPV(0), expPayLegNpv, tolerance);
        checkXccySwapResult("Leg 0 inCcyBPS", xccySwap.inCcyLegBPS(0), expPayLegBps, tolerance);

        double expRecLegNpv = usingAtParCoupons ? 1773829.64 : 1773772.22;
        double expRecLegBps = 58317.61;
        checkXccySwapResult("Leg 1 NPV", xccySwap.legNPV(1), expRecLegNpv, tolerance);
        checkXccySwapResult("Leg 1 BPS", xccySwap.legBPS(1), expRecLegBps, tolerance);
        checkXccySwapResult("Leg 1 inCcyNPV", xccySwap.inCcyLegNPV(1),
                expRecLegNpv * spotFx, tolerance * spotFx);
        checkXccySwapResult("Leg 1 inCcyBPS", xccySwap.inCcyLegBPS(1),
                expRecLegBps * spotFx, tolerance * spotFx);

        checkBoostErrors();
    }
}
