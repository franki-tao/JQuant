package instruments;

import jquant.Handle;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.CPILeg;
import jquant.cashflows.CashFlows;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.UKRPI;
import jquant.instruments.CPIBond;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.InflationBootstrapHelper;
import jquant.termstructures.inflation.PiecewiseZeroInflationCurve;
import jquant.termstructures.inflation.ZeroCouponInflationSwapHelper;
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
import jquant.time.TimeUnit;
import jquant.time.calendars.UnitedKingdom;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.ActualActual;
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
 * Official QuantLib {@code test-suite/inflationcpibond.cpp} tests
 * (suite {@code InflationCPIBondTests}).
 */
public class InflationCPIBondTest {

    private SavedSettings savedSettings;
    private Set<Observer> evalObserversAtStart;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
        evalObserversAtStart = snapshotEvalDateObservers();
    }

    @AfterEach
    void restoreSettings() {
        Set<Observer> added = snapshotEvalDateObservers();
        if (evalObserversAtStart != null)
            added.removeAll(evalObserversAtStart);
        for (Observer o : added)
            o.unregisterWithAll();
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    @SuppressWarnings("unchecked")
    private static Set<Observer> snapshotEvalDateObservers() {
        Object observable = Settings.instance.evaluationDate();
        Class<?> c = observable.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField("observers");
                f.setAccessible(true);
                Object v = f.get(observable);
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

    private static void checkClose(double calculated, double expected,
                                   double tolerance, String what) {
        if (Math.abs(calculated - expected) > tolerance)
            fail(what + "\n  expected:   " + expected
                    + "\n  calculated: " + calculated);
    }

    private record Datum(Date date, double rate) {
    }

    private static final double[] FIX_DATA = {
            206.1, 207.3, 208.0, 208.9, 209.7, 210.9,
            209.8, 211.4, 212.1, 214.0, 215.1, 216.8,
            216.5, 217.2, 218.4, 217.7, 216.0, 212.9,
            210.1, 211.4, 211.3, 211.5, 212.8, 213.4,
            213.4, 213.4, 214.4};

    private static final List<Datum> ZCIIS_DATA = List.of(
            new Datum(new Date(25, Month.NOVEMBER, 2010), 3.0495),
            new Datum(new Date(25, Month.NOVEMBER, 2011), 2.93),
            new Datum(new Date(26, Month.NOVEMBER, 2012), 2.9795),
            new Datum(new Date(25, Month.NOVEMBER, 2013), 3.029),
            new Datum(new Date(25, Month.NOVEMBER, 2014), 3.1425),
            new Datum(new Date(25, Month.NOVEMBER, 2015), 3.211),
            new Datum(new Date(25, Month.NOVEMBER, 2016), 3.2675),
            new Datum(new Date(25, Month.NOVEMBER, 2017), 3.3625),
            new Datum(new Date(25, Month.NOVEMBER, 2018), 3.405),
            new Datum(new Date(25, Month.NOVEMBER, 2019), 3.48),
            new Datum(new Date(25, Month.NOVEMBER, 2021), 3.576),
            new Datum(new Date(25, Month.NOVEMBER, 2024), 3.649),
            new Datum(new Date(26, Month.NOVEMBER, 2029), 3.751),
            new Datum(new Date(27, Month.NOVEMBER, 2034), 3.77225),
            new Datum(new Date(25, Month.NOVEMBER, 2039), 3.77),
            new Datum(new Date(25, Month.NOVEMBER, 2049), 3.734),
            new Datum(new Date(25, Month.NOVEMBER, 2059), 3.714));

    /** Port of the official {@code CommonVars} fixture. */
    private static final class CommonVars {
        final Calendar calendar;
        final BusinessDayConvention convention;
        final Date evaluationDate;
        final Period observationLag;
        final DayCounter dayCounter;
        UKRPI ii;
        final Handle<YieldTermStructure> yTS;
        Handle<ZeroInflationTermStructure> cpiTS;

        CommonVars() {
            calendar = new UnitedKingdom();
            convention = BusinessDayConvention.MODIFIED_FOLLOWING;
            Date today = new Date(25, Month.NOVEMBER, 2009);
            evaluationDate = calendar.adjust(today);
            Settings.instance.evaluationDate().equal(evaluationDate);
            dayCounter = new ActualActual(ActualActual.Convention.ISDA);

            ii = new UKRPI();

            Schedule rpiSchedule = new MakeSchedule()
                    .from(new Date(1, Month.JULY, 2007))
                    .to(new Date(1, Month.SEPTEMBER, 2009))
                    .withFrequency(Frequency.MONTHLY)
                    .toSchedule();
            for (int i = 0; i < FIX_DATA.length; i++)
                ii.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

            yTS = new Handle<>(new FlatForward(evaluationDate, 0.05,
                    dayCounter), true);

            observationLag = new Period(2, TimeUnit.MONTHS);

            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    new ArrayList<>();
            for (Datum datum : ZCIIS_DATA) {
                Handle<Quote> quote = new Handle<>(
                        new SimpleQuote(datum.rate() / 100.0), true);
                helpers.add(new ZeroCouponInflationSwapHelper(quote,
                        observationLag, datum.date(), calendar, convention,
                        dayCounter, ii, CPI.InterpolationType.Flat));
            }

            Date baseDate = ii.lastFixingDate();

            PiecewiseZeroInflationCurve curve = new PiecewiseZeroInflationCurve(
                    evaluationDate, baseDate, ii.frequency(), dayCounter,
                    helpers);
            cpiTS = new Handle<>(curve, true);

            ii = new UKRPI(cpiTS);
        }
    }

    private static Schedule fixedSchedule() {
        return new MakeSchedule()
                .from(new Date(2, Month.OCTOBER, 2007))
                .to(new Date(2, Month.OCTOBER, 2052))
                .withTenor(new Period(6, TimeUnit.MONTHS))
                .withCalendar(new UnitedKingdom())
                .withConvention(BusinessDayConvention.UNADJUSTED)
                .backwards()
                .toSchedule();
    }

    @Test
    public void testCleanPrice() {
        System.out.println("Checking cached pricers for CPI bond...");

        CommonVars common = new CommonVars();

        double notional = 1000000.0;
        DayCounter fixedDayCount = new Actual365Fixed();
        BusinessDayConvention fixedPaymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        Period contractObservationLag = new Period(3, TimeUnit.MONTHS);
        CPI.InterpolationType observationInterpolation =
                CPI.InterpolationType.Flat;
        int settlementDays = 3;

        double baseCPI = 206.1;
        Schedule fixedSchedule = fixedSchedule();

        CPIBond bond = new CPIBond(settlementDays, notional, baseCPI,
                contractObservationLag, common.ii, observationInterpolation,
                fixedSchedule, List.of(0.1), fixedDayCount,
                fixedPaymentConvention);

        DiscountingBondEngine engine = new DiscountingBondEngine(common.yTS);
        bond.setPricingEngine(engine);

        double storedPrice = 396.47045891;
        double calculated = bond.dirtyPrice();
        double tolerance = 1.0e-8;
        checkClose(calculated, storedPrice, tolerance,
                "failed to reproduce expected CPI-bond dirty price");

        storedPrice = 394.79676679;
        calculated = bond.cleanPrice();
        checkClose(calculated, storedPrice, tolerance,
                "failed to reproduce expected CPI-bond clean price");
    }

    @Test
    public void testCPILegWithoutBaseCPI() {
        System.out.println("Checking CPI leg with or without explicit base CPI fixing...");

        CommonVars common = new CommonVars();

        double notional = 1000000.0;
        DayCounter fixedDayCount = new Actual365Fixed();
        BusinessDayConvention fixedPaymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        Calendar fixedPaymentCalendar = new UnitedKingdom();
        Period contractObservationLag = new Period(3, TimeUnit.MONTHS);
        CPI.InterpolationType observationInterpolation =
                CPI.InterpolationType.Flat;
        boolean growthOnly = false;
        double baseCPI = 206.1;
        Date baseDate = new Date(1, Month.JULY, 2007);
        Schedule fixedSchedule = fixedSchedule();

        List<jquant.CashFlow> legWithBaseDate = new CPILeg(fixedSchedule,
                common.ii, Double.NaN, contractObservationLag)
                .withSubtractInflationNominal(growthOnly)
                .withNotionals(notional)
                .withBaseDate(baseDate)
                .withFixedRates(List.of(0.1))
                .withPaymentDayCounter(fixedDayCount)
                .withObservationInterpolation(observationInterpolation)
                .withPaymentAdjustment(fixedPaymentConvention)
                .withPaymentCalendar(fixedPaymentCalendar)
                .toLeg();

        List<jquant.CashFlow> legWithBaseCPI = new CPILeg(fixedSchedule,
                common.ii, baseCPI, contractObservationLag)
                .withSubtractInflationNominal(growthOnly)
                .withNotionals(notional)
                .withFixedRates(List.of(0.1))
                .withPaymentDayCounter(fixedDayCount)
                .withObservationInterpolation(observationInterpolation)
                .withPaymentAdjustment(fixedPaymentConvention)
                .withPaymentCalendar(fixedPaymentCalendar)
                .toLeg();

        Date settlementDate = fixedPaymentCalendar.advance(
                common.evaluationDate, 3, TimeUnit.DAYS,
                fixedPaymentConvention);

        double npvWithBaseDate = CashFlows.npv(legWithBaseDate,
                common.yTS.currentLink(), false, settlementDate,
                settlementDate);
        double accruedsBaseDate = CashFlows.accruedAmount(legWithBaseDate,
                false, settlementDate);

        double npvWithBaseCPI = CashFlows.npv(legWithBaseCPI,
                common.yTS.currentLink(), false, settlementDate,
                settlementDate);
        double accruedsBaseCPI = CashFlows.accruedAmount(legWithBaseCPI,
                false, settlementDate);

        double cleanPriceWithBaseDate =
                (npvWithBaseDate - accruedsBaseDate) * 100.0 / notional;
        double cleanPriceWithBaseCPI =
                (npvWithBaseCPI - accruedsBaseCPI) * 100.0 / notional;

        double tolerance = 1.0e-8;
        checkClose(cleanPriceWithBaseDate, cleanPriceWithBaseCPI, tolerance,
                "prices of CPI leg with base date and explicit base CPI "
                        + "fixing are not equal");

        double storedPrice = 394.79676680;
        checkClose(cleanPriceWithBaseDate, storedPrice, tolerance,
                "failed to reproduce expected CPI-bond clean price");
    }
}
