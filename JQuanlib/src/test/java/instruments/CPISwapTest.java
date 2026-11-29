package instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.CPICoupon;
import jquant.cashflows.IborCoupon;
import jquant.indexes.GBPLibor;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.UKRPI;
import jquant.instruments.CPIBond;
import jquant.instruments.CPISwap;
import jquant.instruments.Swap;
import jquant.instruments.ZeroCouponInflationSwap;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.InflationBootstrapHelper;
import jquant.termstructures.inflation.PiecewiseZeroInflationCurve;
import jquant.termstructures.inflation.ZeroCouponInflationSwapHelper;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.termstructures.yield.ZeroCurve;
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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/inflationcpiswap.cpp} tests
 * (suite {@code CPISwapTests}).
 */
public class CPISwapTest {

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

    private record Datum(Date date, double rate) {
    }

    private static final double[] FIX_DATA = {
            206.1, 207.3, 208.0, 208.9, 209.7, 210.9,
            209.8, 211.4, 212.1, 214.0, 215.1, 216.8,
            216.5, 217.2, 218.4, 217.7, 216.0, 212.9,
            210.1, 211.4, 211.3, 211.5, 212.8, 213.4,
            213.4, 213.4, 214.4};

    private static final List<Datum> NOMINAL_DATA = List.of(
            new Datum(new Date(26, Month.NOVEMBER, 2009), 0.475),
            new Datum(new Date(2, Month.DECEMBER, 2009), 0.47498),
            new Datum(new Date(29, Month.DECEMBER, 2009), 0.49988),
            new Datum(new Date(25, Month.FEBRUARY, 2010), 0.59955),
            new Datum(new Date(18, Month.MARCH, 2010), 0.65361),
            new Datum(new Date(25, Month.MAY, 2010), 0.82830),
            new Datum(new Date(16, Month.SEPTEMBER, 2010), 0.78960),
            new Datum(new Date(16, Month.DECEMBER, 2010), 0.93762),
            new Datum(new Date(17, Month.MARCH, 2011), 1.12037),
            new Datum(new Date(16, Month.JUNE, 2011), 1.31308),
            new Datum(new Date(22, Month.SEPTEMBER, 2011), 1.52011),
            new Datum(new Date(25, Month.NOVEMBER, 2011), 1.78399),
            new Datum(new Date(26, Month.NOVEMBER, 2012), 2.41170),
            new Datum(new Date(25, Month.NOVEMBER, 2013), 2.83935),
            new Datum(new Date(25, Month.NOVEMBER, 2014), 3.12888),
            new Datum(new Date(25, Month.NOVEMBER, 2015), 3.34298),
            new Datum(new Date(25, Month.NOVEMBER, 2016), 3.50632),
            new Datum(new Date(27, Month.NOVEMBER, 2017), 3.63666),
            new Datum(new Date(26, Month.NOVEMBER, 2018), 3.74723),
            new Datum(new Date(25, Month.NOVEMBER, 2019), 3.83988),
            new Datum(new Date(25, Month.NOVEMBER, 2021), 4.00508),
            new Datum(new Date(25, Month.NOVEMBER, 2024), 4.16042),
            new Datum(new Date(26, Month.NOVEMBER, 2029), 4.15577),
            new Datum(new Date(27, Month.NOVEMBER, 2034), 4.04933),
            new Datum(new Date(25, Month.NOVEMBER, 2039), 3.95217),
            new Datum(new Date(25, Month.NOVEMBER, 2049), 3.80932),
            new Datum(new Date(25, Month.NOVEMBER, 2059), 3.80849),
            new Datum(new Date(25, Month.NOVEMBER, 2069), 3.72677),
            new Datum(new Date(27, Month.NOVEMBER, 2079), 3.63082));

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
        final Frequency frequency = Frequency.ANNUAL;
        final Calendar calendar;
        final BusinessDayConvention convention;
        final int fixingDays = 0;
        final Date evaluationDate;
        final int settlementDays = 0;
        final Date settlement;
        final Date startDate;
        final Period observationLag;
        final Period contractObservationLag;
        final CPI.InterpolationType contractObservationInterpolation;
        final DayCounter dcZCIIS;
        final DayCounter dcNominal;
        UKRPI ii;
        final Handle<YieldTermStructure> nominalTS;
        Handle<ZeroInflationTermStructure> hcpi;

        CommonVars() {
            calendar = new UnitedKingdom();
            convention = BusinessDayConvention.MODIFIED_FOLLOWING;
            Date today = new Date(25, Month.NOVEMBER, 2009);
            evaluationDate = calendar.adjust(today);
            Settings.instance.evaluationDate().equal(evaluationDate);
            settlement = calendar.advance(today, settlementDays,
                    TimeUnit.DAYS);
            startDate = settlement;
            dcZCIIS = new ActualActual(ActualActual.Convention.ISDA);
            dcNominal = new ActualActual(ActualActual.Convention.ISDA);

            Schedule rpiSchedule = new MakeSchedule()
                    .from(new Date(1, Month.JULY, 2007))
                    .to(new Date(1, Month.SEPTEMBER, 2009))
                    .withFrequency(Frequency.MONTHLY)
                    .toSchedule();

            ii = new UKRPI();
            for (int i = 0; i < rpiSchedule.size(); i++)
                ii.addFixing(rpiSchedule.date(i), FIX_DATA[i], true);

            List<Date> nomD = new ArrayList<>();
            List<Double> nomR = new ArrayList<>();
            for (Datum datum : NOMINAL_DATA) {
                nomD.add(datum.date());
                nomR.add(datum.rate() / 100.0);
            }
            YieldTermStructure nominal = new ZeroCurve(nomD, nomR, dcNominal);
            nominalTS = new Handle<>(nominal, true);

            observationLag = new Period(2, TimeUnit.MONTHS);
            contractObservationLag = new Period(3, TimeUnit.MONTHS);
            contractObservationInterpolation = CPI.InterpolationType.Flat;

            List<InflationBootstrapHelper<ZeroInflationTermStructure>> helpers =
                    new ArrayList<>();
            for (Datum datum : ZCIIS_DATA) {
                Handle<Quote> quote = new Handle<>(
                        new SimpleQuote(datum.rate() / 100.0), true);
                helpers.add(new ZeroCouponInflationSwapHelper(quote,
                        observationLag, datum.date(), calendar, convention,
                        dcZCIIS, ii, CPI.InterpolationType.Flat));
            }

            Date baseDate = ii.lastFixingDate();
            PiecewiseZeroInflationCurve curve = new PiecewiseZeroInflationCurve(
                    evaluationDate, baseDate, ii.frequency(), dcZCIIS, helpers);

            hcpi = new Handle<>(curve, true);
            ii = new UKRPI(hcpi);
        }
    }

    private static Schedule halfYearSchedule(Date startDate, Date endDate,
                                             Calendar calendar,
                                             BusinessDayConvention convention) {
        return new MakeSchedule().from(startDate).to(endDate)
                .withTenor(new Period(6, TimeUnit.MONTHS))
                .withCalendar(calendar)
                .withConvention(convention)
                .backwards()
                .toSchedule();
    }

    @Test
    public void consistency() {
        System.out.println("Checking CPI swap against inflation term structure...");

        boolean usingAtParCoupons =
                IborCoupon.Settings.instance().usingAtParCoupons();

        CommonVars common = new CommonVars();

        Swap.Type type = Swap.Type.Payer;
        double nominal = 1000000.0;
        boolean subtractInflationNominal = true;
        double spread = 0.0;
        DayCounter floatDayCount = new Actual365Fixed();
        BusinessDayConvention floatPaymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        int fixingDays = 0;
        GBPLibor floatIndex = new GBPLibor(
                new Period(6, TimeUnit.MONTHS), common.nominalTS);

        double fixedRate = 0.1;
        double baseCPI = 206.1;
        DayCounter fixedDayCount = new Actual365Fixed();
        BusinessDayConvention fixedPaymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        Calendar fixedPaymentCalendar = new UnitedKingdom();
        Period contractObservationLag = common.contractObservationLag;
        CPI.InterpolationType observationInterpolation =
                common.contractObservationInterpolation;

        Date startDate = new Date(2, Month.OCTOBER, 2007);
        Date endDate = new Date(2, Month.OCTOBER, 2052);
        Schedule floatSchedule = halfYearSchedule(startDate, endDate,
                new UnitedKingdom(), floatPaymentConvention);
        Schedule fixedSchedule = halfYearSchedule(startDate, endDate,
                new UnitedKingdom(), BusinessDayConvention.UNADJUSTED);

        CPISwap zisV = new CPISwap(type, nominal, subtractInflationNominal,
                spread, floatDayCount, floatSchedule, floatPaymentConvention,
                fixingDays, floatIndex, fixedRate, baseCPI, fixedDayCount,
                fixedSchedule, fixedPaymentConvention, contractObservationLag,
                common.ii, observationInterpolation);
        Date asofDate = Settings.instance.evaluationDate().Date();

        double[] floatFix = {0.06255, 0.05975, 0.0637, 0.018425, 0.0073438,
                -1, -1};
        double[] cpiFix = {211.4, 217.2, 211.4, 213.4, -2, -2};
        for (int i = 0; i < floatSchedule.size(); i++) {
            if (jquant.time.TimeUtils.less(floatSchedule.date(i),
                    common.evaluationDate)) {
                floatIndex.addFixing(floatSchedule.date(i), floatFix[i], true);
            }

            if (zisV.cpiLeg().get(i) instanceof CPICoupon zic) {
                if (jquant.time.TimeUtils.less(zic.fixingDate(),
                        common.evaluationDate.substract(
                                new Period(1, TimeUnit.MONTHS)))) {
                    common.ii.addFixing(zic.fixingDate(), cpiFix[i], true);
                }
            }
        }

        DiscountingMultiLegSwapEngine dse =
                new DiscountingMultiLegSwapEngine(common.nominalTS);
        zisV.setPricingEngine(dse);

        double testInfLegNPV = 0.0;
        for (int i = 0; i < zisV.leg(0).size(); i++) {
            Date zicPayDate = zisV.leg(0).get(i).date();
            if (jquant.time.TimeUtils.greater(zicPayDate, asofDate)) {
                testInfLegNPV += zisV.leg(0).get(i).amount()
                        * common.nominalTS.currentLink().discount(zicPayDate);
            }

            if (zisV.cpiLeg().get(i) instanceof CPICoupon zicV) {
                double diff = Math.abs(zicV.rate()
                        - fixedRate * (zicV.indexFixing() / baseCPI));
                if (diff >= 1e-8)
                    fail("failed " + i + "th coupon reconstruction as "
                            + (fixedRate * (zicV.indexFixing() / baseCPI))
                            + " vs rate = " + zicV.rate()
                            + ", with difference: " + diff);
            }
        }

        double error = Math.abs(testInfLegNPV - zisV.legNPV(0));
        if (error >= 1e-5)
            fail("failed manual inf leg NPV calc vs pricing engine: "
                    + testInfLegNPV + " vs " + zisV.legNPV(0));

        double diff = Math.abs(1 - zisV.NPV() / 4191797.54);
        double maxDiff = usingAtParCoupons ? 1e-5 : 3e-5;
        if (diff >= maxDiff)
            fail("failed stored consistency value test, ratio = " + diff);
    }

    @Test
    public void zciisconsistency() {
        System.out.println("Checking CPI swap against zero-coupon inflation swap...");

        CommonVars common = new CommonVars();

        Swap.Type ztype = Swap.Type.Payer;
        double nominal = 1000000.0;
        Date startDate = common.evaluationDate.copy();
        Date endDate = new Date(25, Month.NOVEMBER, 2059);
        Calendar cal = new UnitedKingdom();
        BusinessDayConvention paymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        DayCounter dummyDC = new DayCounter();
        DayCounter dc = new ActualActual(ActualActual.Convention.ISDA);
        Period observationLag = new Period(2, TimeUnit.MONTHS);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        double quote = 0.03714;
        ZeroCouponInflationSwap zciis = new ZeroCouponInflationSwap(ztype,
                nominal, startDate, endDate, cal, paymentConvention, dc,
                quote, common.ii, observationLag, interpolation);

        DiscountingMultiLegSwapEngine dse =
                new DiscountingMultiLegSwapEngine(common.nominalTS);
        zciis.setPricingEngine(dse);
        if (Math.abs(zciis.NPV()) >= 1e-3)
            fail("zciis does not reprice to zero");

        Schedule schOneDate = new Schedule(List.of(endDate), cal,
                paymentConvention);

        Swap.Type stype = Swap.Type.Payer;
        double inflationNominal = nominal;
        double floatNominal = inflationNominal * Math.pow(1.0 + quote, 50);
        boolean subtractInflationNominal = true;
        double dummySpread = 0.0;
        double dummyFixedRate = 0.0;
        int fixingDays = 0;
        double baseCPI = CPI.laggedFixing(common.ii, startDate,
                observationLag, interpolation);

        CPISwap cS = new CPISwap(stype, floatNominal,
                subtractInflationNominal, dummySpread, dummyDC, schOneDate,
                paymentConvention, fixingDays, null, dummyFixedRate, baseCPI,
                dummyDC, schOneDate, paymentConvention, observationLag,
                common.ii, interpolation, inflationNominal);

        cS.setPricingEngine(dse);
        if (Math.abs(cS.NPV()) >= 1e-3)
            fail("CPISwap as ZCIIS does not reprice to zero");

        for (int i = 0; i < 2; i++) {
            if (Math.abs(cS.legNPV(i) - zciis.legNPV(i)) >= 1e-3)
                fail("zciis leg does not equal CPISwap leg");
        }
    }

    @Test
    public void cpibondconsistency() {
        System.out.println("Checking CPI swap against CPI bond...");

        CommonVars common = new CommonVars();

        Swap.Type type = Swap.Type.Payer;
        double nominal = 1000000.0;
        boolean subtractInflationNominal = false;
        double spread = 0.0;
        DayCounter floatDayCount = new Actual365Fixed();
        BusinessDayConvention floatPaymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        int fixingDays = 0;
        GBPLibor floatIndex = new GBPLibor(
                new Period(6, TimeUnit.MONTHS), common.nominalTS);

        double fixedRate = 0.1;
        double baseCPI = 206.1;
        DayCounter fixedDayCount = new Actual365Fixed();
        BusinessDayConvention fixedPaymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        Period contractObservationLag = common.contractObservationLag;
        CPI.InterpolationType observationInterpolation =
                common.contractObservationInterpolation;

        Date startDate = new Date(2, Month.OCTOBER, 2007);
        Date endDate = new Date(2, Month.OCTOBER, 2052);
        Schedule floatSchedule = halfYearSchedule(startDate, endDate,
                new UnitedKingdom(), floatPaymentConvention);
        Schedule fixedSchedule = halfYearSchedule(startDate, endDate,
                new UnitedKingdom(), BusinessDayConvention.UNADJUSTED);

        CPISwap zisV = new CPISwap(type, nominal, subtractInflationNominal,
                spread, floatDayCount, floatSchedule, floatPaymentConvention,
                fixingDays, floatIndex, fixedRate, baseCPI, fixedDayCount,
                fixedSchedule, fixedPaymentConvention, contractObservationLag,
                common.ii, observationInterpolation);

        double[] floatFix = {0.06255, 0.05975, 0.0637, 0.018425, 0.0073438,
                -1, -1};
        double[] cpiFix = {211.4, 217.2, 211.4, 213.4, -2, -2};
        for (int i = 0; i < floatSchedule.size(); i++) {
            if (jquant.time.TimeUtils.less(floatSchedule.date(i),
                    common.evaluationDate)) {
                floatIndex.addFixing(floatSchedule.date(i), floatFix[i], true);
            }

            if (zisV.cpiLeg().get(i) instanceof CPICoupon zic) {
                if (jquant.time.TimeUtils.less(zic.fixingDate(),
                        common.evaluationDate.substract(
                                new Period(1, TimeUnit.MONTHS)))) {
                    common.ii.addFixing(zic.fixingDate(), cpiFix[i], true);
                }
            }
        }

        DiscountingMultiLegSwapEngine dse =
                new DiscountingMultiLegSwapEngine(common.nominalTS);
        zisV.setPricingEngine(dse);

        List<Double> fixedRates = new ArrayList<>();
        fixedRates.add(fixedRate);
        int settlementDays = 1; // cannot be zero!
        CPIBond cpiB = new CPIBond(settlementDays, nominal, baseCPI,
                contractObservationLag, common.ii, observationInterpolation,
                fixedSchedule, fixedRates, fixedDayCount,
                fixedPaymentConvention);

        DiscountingBondEngine dbe = new DiscountingBondEngine(common.nominalTS);
        cpiB.setPricingEngine(dbe);

        if (Math.abs(cpiB.NPV() - zisV.legNPV(0)) >= 1e-5)
            fail("cpi bond does not equal equivalent cpi swap leg");
    }

    private static Schedule oneDateSchedule(Date endDate, Calendar cal,
                                            BusinessDayConvention convention) {
        return new Schedule(List.of(endDate), cal, convention);
    }

    @Test
    public void testZeroBpsFairRateAndSpread() {
        System.out.println(
                "Testing CPI swap fair rate/spread calculation with zero BPS...");

        CommonVars common = new CommonVars();

        Swap.Type type = Swap.Type.Payer;
        double nominal = 0.0;
        Date startDate = common.evaluationDate.copy();
        Date endDate = new Date(25, Month.NOVEMBER, 2059);
        Calendar cal = new UnitedKingdom();
        BusinessDayConvention paymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        DayCounter dummyDC = new DayCounter();
        Period observationLag = new Period(2, TimeUnit.MONTHS);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        Schedule schOneDate = oneDateSchedule(endDate, cal,
                paymentConvention);

        double baseCPI = CPI.laggedFixing(common.ii, startDate,
                observationLag, interpolation);

        CPISwap swap = new CPISwap(type, nominal, true, 0.0, dummyDC,
                schOneDate, paymentConvention, 0, null, 0.1, baseCPI, dummyDC,
                schOneDate, paymentConvention, observationLag, common.ii,
                interpolation);

        DiscountingMultiLegSwapEngine dse =
                new DiscountingMultiLegSwapEngine(common.nominalTS);
        swap.setPricingEngine(dse);

        if (swap.isExpired())
            fail("zero-notional swap is expired");
        if (swap.legBPS(0) != 0.0)
            fail("cpi leg BPS should be zero");
        if (swap.legBPS(1) != 0.0)
            fail("float leg BPS should be zero");

        assertThrows(RuntimeException.class, swap::fairRate);
        assertThrows(RuntimeException.class, swap::fairSpread);
    }

    @Test
    public void testExpiredSwapFairRateAndSpread() {
        System.out.println(
                "Testing CPI swap fair rate/spread for expired swap...");

        CommonVars common = new CommonVars();

        Swap.Type type = Swap.Type.Payer;
        double nominal = 1000000.0;
        Date startDate = common.evaluationDate.copy();
        Date endDate = new Date(25, Month.NOVEMBER, 2059);
        Calendar cal = new UnitedKingdom();
        BusinessDayConvention paymentConvention =
                BusinessDayConvention.MODIFIED_FOLLOWING;
        DayCounter dummyDC = new DayCounter();
        Period observationLag = new Period(2, TimeUnit.MONTHS);
        CPI.InterpolationType interpolation = CPI.InterpolationType.Flat;

        Schedule schOneDate = oneDateSchedule(endDate, cal,
                paymentConvention);

        double baseCPI = CPI.laggedFixing(common.ii, startDate,
                observationLag, interpolation);

        CPISwap swap = new CPISwap(type, nominal, true, 0.0, dummyDC,
                schOneDate, paymentConvention, 0, null, 0.1, baseCPI, dummyDC,
                schOneDate, paymentConvention, observationLag, common.ii,
                interpolation);

        DiscountingMultiLegSwapEngine dse =
                new DiscountingMultiLegSwapEngine(common.nominalTS);
        swap.setPricingEngine(dse);

        Settings.instance.evaluationDate().equal(
                endDate.add(new Period(1, TimeUnit.YEARS)));

        if (!swap.isExpired())
            fail("swap should be expired");

        assertThrows(RuntimeException.class, swap::fairRate);
        assertThrows(RuntimeException.class, swap::fairSpread);
    }
}
