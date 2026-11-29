package instruments;

import jquant.Handle;
import jquant.Option;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.experimental.inflation.CPICapFloorTermPriceSurface;
import jquant.experimental.inflation.InterpolatedCPICapFloorTermPriceSurface;
import jquant.experimental.inflation.InterpolatingCPICapFloorEngine;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.UKRPI;
import jquant.instruments.CPICapFloor;
import jquant.math.Matrix;
import jquant.patterns.Observer;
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
 * Official QuantLib {@code test-suite/inflationcpicapfloor.cpp} tests
 * (suite {@code InflationCPICapFloorTests}).
 */
public class InflationCPICapFloorTest {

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
        try {
            if (!boostErrors.isEmpty())
                fail(String.join("\n", boostErrors));
        } finally {
            Set<Observer> added = snapshotEvalDateObservers();
            if (evalObserversAtStart != null)
                added.removeAll(evalObserversAtStart);
            for (Observer o : added)
                o.unregisterWithAll();
            IndexManager.Instance.clearHistories();
            savedSettings.restore();
        }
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

    private static double fabs(double x) {
        return Math.abs(x);
    }

    private record Datum(Date date, double rate) {
    }

    private static final List<Datum> NOMINAL_DATA = List.of(
            new Datum(new Date(2, Month.JUNE, 2010), 0.499997),
            new Datum(new Date(3, Month.JUNE, 2010), 0.524992),
            new Datum(new Date(8, Month.JUNE, 2010), 0.524974),
            new Datum(new Date(15, Month.JUNE, 2010), 0.549942),
            new Datum(new Date(22, Month.JUNE, 2010), 0.549913),
            new Datum(new Date(1, Month.JULY, 2010), 0.574864),
            new Datum(new Date(2, Month.AUGUST, 2010), 0.624668),
            new Datum(new Date(1, Month.SEPTEMBER, 2010), 0.724338),
            new Datum(new Date(16, Month.SEPTEMBER, 2010), 0.769461),
            new Datum(new Date(1, Month.DECEMBER, 2010), 0.997501),
            new Datum(new Date(17, Month.MARCH, 2011), 0.916996),
            new Datum(new Date(16, Month.JUNE, 2011), 0.984339),
            new Datum(new Date(22, Month.SEPTEMBER, 2011), 1.06085),
            new Datum(new Date(22, Month.DECEMBER, 2011), 1.141788),
            new Datum(new Date(1, Month.JUNE, 2012), 1.504426),
            new Datum(new Date(3, Month.JUNE, 2013), 1.92064),
            new Datum(new Date(2, Month.JUNE, 2014), 2.290824),
            new Datum(new Date(1, Month.JUNE, 2015), 2.614394),
            new Datum(new Date(1, Month.JUNE, 2016), 2.887445),
            new Datum(new Date(1, Month.JUNE, 2017), 3.122128),
            new Datum(new Date(1, Month.JUNE, 2018), 3.322511),
            new Datum(new Date(3, Month.JUNE, 2019), 3.483997),
            new Datum(new Date(1, Month.JUNE, 2020), 3.616896),
            new Datum(new Date(1, Month.JUNE, 2022), 3.8281),
            new Datum(new Date(2, Month.JUNE, 2025), 4.0341),
            new Datum(new Date(3, Month.JUNE, 2030), 4.070854),
            new Datum(new Date(1, Month.JUNE, 2035), 4.023202),
            new Datum(new Date(1, Month.JUNE, 2040), 3.954748),
            new Datum(new Date(1, Month.JUNE, 2050), 3.870953),
            new Datum(new Date(1, Month.JUNE, 2060), 3.85298),
            new Datum(new Date(2, Month.JUNE, 2070), 3.757542),
            new Datum(new Date(3, Month.JUNE, 2080), 3.651379));

    private static final List<Datum> ZCIIS_DATA = List.of(
            new Datum(new Date(1, Month.JUNE, 2011), 3.087),
            new Datum(new Date(1, Month.JUNE, 2012), 3.12),
            new Datum(new Date(1, Month.JUNE, 2013), 3.059),
            new Datum(new Date(1, Month.JUNE, 2014), 3.11),
            new Datum(new Date(1, Month.JUNE, 2015), 3.15),
            new Datum(new Date(1, Month.JUNE, 2016), 3.207),
            new Datum(new Date(1, Month.JUNE, 2017), 3.253),
            new Datum(new Date(1, Month.JUNE, 2018), 3.288),
            new Datum(new Date(1, Month.JUNE, 2019), 3.314),
            new Datum(new Date(1, Month.JUNE, 2020), 3.401),
            new Datum(new Date(1, Month.JUNE, 2022), 3.458),
            new Datum(new Date(1, Month.JUNE, 2025), 3.52),
            new Datum(new Date(1, Month.JUNE, 2030), 3.655),
            new Datum(new Date(1, Month.JUNE, 2035), 3.668),
            new Datum(new Date(1, Month.JUNE, 2040), 3.695),
            new Datum(new Date(1, Month.JUNE, 2050), 3.634),
            new Datum(new Date(1, Month.JUNE, 2060), 3.629));

    private static final double[] FIX_DATA = {
            206.1, 207.3, 208.0, 208.9, 209.7, 210.9,
            209.8, 211.4, 212.1, 214.0, 215.1, 216.8,   //  2008
            216.5, 217.2, 218.4, 217.7, 216.0, 212.9,
            210.1, 211.4, 211.3, 211.5, 212.8, 213.4,   //  2009
            213.4, 214.4, 215.3, 216.0, 216.6, 218.0,
            217.9, 219.2, 220.7, 222.8};                //  2010

    private static final double[][] C_PRICE = {
            {227.6, 100.27, 38.8, 14.94},
            {345.32, 127.9, 40.59, 14.11},
            {477.95, 170.19, 50.62, 16.88},
            {757.81, 303.95, 107.62, 43.61},
            {1140.73, 481.89, 168.4, 63.65},
            {1537.6, 607.72, 172.27, 54.87},
            {2211.67, 839.24, 184.75, 45.03}};

    private static final double[][] F_PRICE = {
            {15.62, 28.38, 53.61, 104.6},
            {21.45, 36.73, 66.66, 129.6},
            {24.45, 42.08, 77.04, 152.24},
            {39.25, 63.52, 109.2, 203.44},
            {36.82, 63.62, 116.97, 232.73},
            {39.7, 67.47, 121.79, 238.56},
            {41.48, 73.9, 139.75, 286.75}};

    /** Port of the official {@code CommonVars} fixture. */
    private static final class CommonVars {
        final Frequency frequency;
        final List<Double> nominals;
        final Calendar calendar;
        final BusinessDayConvention convention;
        final int fixingDays;
        final Date evaluationDate;
        final int settlementDays;
        final Date settlement;
        final Period observationLag;
        final Period contractObservationLag;
        final CPI.InterpolationType contractObservationInterpolation;
        final DayCounter dcZCIIS;
        final DayCounter dcNominal;
        UKRPI ii;
        final Handle<YieldTermStructure> nominalUK;
        final Handle<ZeroInflationTermStructure> cpiUK;
        final double baseZeroRate;

        final List<Double> cStrikesUK = new ArrayList<>();
        final List<Double> fStrikesUK = new ArrayList<>();
        final List<Period> cfMaturitiesUK = new ArrayList<>();
        final Matrix cPriceUK;
        final Matrix fPriceUK;

        CommonVars() {
            nominals = List.of(1000000.0);
            frequency = Frequency.ANNUAL;

            calendar = new UnitedKingdom();
            convention = BusinessDayConvention.MODIFIED_FOLLOWING;
            Date today = new Date(1, Month.JUNE, 2010);
            evaluationDate = calendar.adjust(today);
            Settings.instance.evaluationDate().equal(evaluationDate);
            settlementDays = 0;
            fixingDays = 0;
            settlement = calendar.advance(today, settlementDays,
                    TimeUnit.DAYS);
            dcZCIIS = new ActualActual(ActualActual.Convention.ISDA);
            dcNominal = new ActualActual(ActualActual.Convention.ISDA);

            // UK RPI index fixing data
            Schedule rpiSchedule = new MakeSchedule()
                    .from(new Date(1, Month.JULY, 2007))
                    .to(new Date(1, Month.APRIL, 2010))
                    .withFrequency(Frequency.MONTHLY)
                    .toSchedule();

            ii = new UKRPI();
            if (rpiSchedule.size() != FIX_DATA.length)
                fail("RPI schedule has " + rpiSchedule.size()
                        + " dates but there are " + FIX_DATA.length
                        + " fixings");
            for (int i = 0; i < rpiSchedule.size(); i++)
                ii.addFixing(rpiSchedule.date(i), FIX_DATA[i], true);

            List<Date> nomD = new ArrayList<>();
            List<Double> nomR = new ArrayList<>();
            for (Datum datum : NOMINAL_DATA) {
                nomD.add(datum.date());
                nomR.add(datum.rate() / 100.0);
            }
            YieldTermStructure nominalTS = new ZeroCurve(nomD, nomR,
                    dcNominal);
            nominalUK = new Handle<>(nominalTS, true);

            // now build the zero inflation curve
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

            // we can use historical or first ZCIIS for this
            // we know historical is WAY off market-implied, so use market
            // implied flat.
            baseZeroRate = ZCIIS_DATA.get(0).rate() / 100.0;
            Date baseDate = ii.lastFixingDate();
            PiecewiseZeroInflationCurve pCPIts =
                    new PiecewiseZeroInflationCurve(evaluationDate, baseDate,
                            ii.frequency(), dcZCIIS, helpers);

            cpiUK = new Handle<>(pCPIts, true);

            // make sure that the index has the latest zero inflation term
            // structure
            ii = new UKRPI(cpiUK);

            // cpi CF price surf data
            Period[] cfMat = {new Period(3, TimeUnit.YEARS),
                    new Period(5, TimeUnit.YEARS), new Period(7, TimeUnit.YEARS),
                    new Period(10, TimeUnit.YEARS),
                    new Period(15, TimeUnit.YEARS),
                    new Period(20, TimeUnit.YEARS),
                    new Period(30, TimeUnit.YEARS)};
            double[] cStrike = {0.03, 0.04, 0.05, 0.06};
            double[] fStrike = {-0.01, 0, 0.01, 0.02};
            int ncStrikes = 4, nfStrikes = 4, ncfMaturities = 7;

            cStrikesUK.clear();
            fStrikesUK.clear();
            cfMaturitiesUK.clear();
            for (int i = 0; i < ncStrikes; i++)
                cStrikesUK.add(cStrike[i]);
            for (int i = 0; i < nfStrikes; i++)
                fStrikesUK.add(fStrike[i]);
            for (int i = 0; i < ncfMaturities; i++)
                cfMaturitiesUK.add(cfMat[i]);

            cPriceUK = new Matrix(ncStrikes, ncfMaturities);
            fPriceUK = new Matrix(nfStrikes, ncfMaturities);
            for (int i = 0; i < ncStrikes; i++) {
                for (int j = 0; j < ncfMaturities; j++) {
                    cPriceUK.set(i, j, C_PRICE[j][i] / 10000.0);
                }
            }
            for (int i = 0; i < nfStrikes; i++) {
                for (int j = 0; j < ncfMaturities; j++) {
                    fPriceUK.set(i, j, F_PRICE[j][i] / 10000.0);
                }
            }
        }
    }

    @Test
    public void cpicapfloorpricesurface() {
        System.out.println("Checking CPI cap/floor against price surface...");

        CommonVars common = new CommonVars();

        double nominal = 1.0;
        InterpolatedCPICapFloorTermPriceSurface cpiSurf =
                new InterpolatedCPICapFloorTermPriceSurface(nominal,
                        common.baseZeroRate, common.observationLag,
                        common.calendar, common.convention, common.dcZCIIS,
                        common.ii, CPI.InterpolationType.Flat,
                        common.nominalUK, common.cStrikesUK,
                        common.fStrikesUK, common.cfMaturitiesUK,
                        common.cPriceUK, common.fPriceUK);

        // test code - note order of indices
        for (int i = 0; i < common.fStrikesUK.size(); i++) {
            double qK = common.fStrikesUK.get(i);
            int nMat = common.cfMaturitiesUK.size();
            for (int j = 0; j < nMat; j++) {
                Period t = common.cfMaturitiesUK.get(j);
                double a = common.fPriceUK.get(i, j);
                double b = cpiSurf.floorPrice(t, qK);

                if (fabs(a - b) >= 1e-7)
                    fail("cannot reproduce cpi floor data from surface: "
                            + a + " vs constructed = " + b);
            }
        }

        for (int i = 0; i < common.cStrikesUK.size(); i++) {
            double qK = common.cStrikesUK.get(i);
            int nMat = common.cfMaturitiesUK.size();
            for (int j = 0; j < nMat; j++) {
                Period t = common.cfMaturitiesUK.get(j);
                double a = common.cPriceUK.get(i, j);
                double b = cpiSurf.capPrice(t, qK);

                if (fabs(a - b) >= 1e-7)
                    fail("cannot reproduce cpi cap data from surface: "
                            + a + " vs constructed = " + b);
            }
        }

        // Test the price method also i.e. does it pick out the correct
        // premium? Look up premium from surface at 3 years and strike of 1%.
        // Expect, as 1% < ATM, to get back floor premium at 1% i.e. 53.61 bps
        double premium = cpiSurf.price(new Period(3, TimeUnit.YEARS), 0.01);
        double expPremium = common.fPriceUK.get(2, 0);
        if (fabs(premium - expPremium) > 1e-12) {
            boostErrors.add("The requested premium, " + premium
                    + ", does not equal the expected premium, "
                    + expPremium + ".");
        }
    }

    @Test
    public void cpicapfloorpricer() {
        System.out.println("Checking CPI cap/floor pricer...");

        CommonVars common = new CommonVars();
        double nominal = 1.0;
        CPICapFloorTermPriceSurface cpiCFpriceSurf =
                new InterpolatedCPICapFloorTermPriceSurface(nominal,
                        common.baseZeroRate, common.observationLag,
                        common.calendar, common.convention, common.dcZCIIS,
                        common.ii, CPI.InterpolationType.Flat,
                        common.nominalUK, common.cStrikesUK,
                        common.fStrikesUK, common.cfMaturitiesUK,
                        common.cPriceUK, common.fPriceUK);

        Handle<CPICapFloorTermPriceSurface> cpiCFsurfUKh =
                new Handle<>(cpiCFpriceSurf, true);

        // interpolation pricer first
        // N.B. no new instrument required but we do need a new pricer
        Date startDate = Settings.instance.evaluationDate().Date();
        Date maturity = startDate.add(new Period(3, TimeUnit.YEARS));
        Calendar fixCalendar = new UnitedKingdom(),
                payCalendar = new UnitedKingdom();
        BusinessDayConvention fixConvention =
                BusinessDayConvention.UNADJUSTED,
                payConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
        double strike = 0.03;
        // because the surface interpolates
        CPI.InterpolationType observationInterpolation =
                CPI.InterpolationType.Linear;
        double baseCPI = CPI.laggedFixing(common.ii, startDate,
                common.observationLag, observationInterpolation);
        CPICapFloor aCap = new CPICapFloor(Option.Type.Call, nominal,
                startDate, // start date of contract (only)
                baseCPI,
                maturity, // this is pre-adjustment!
                fixCalendar, fixConvention, payCalendar, payConvention,
                strike, common.ii, common.observationLag,
                observationInterpolation);

        InterpolatingCPICapFloorEngine engine =
                new InterpolatingCPICapFloorEngine(cpiCFsurfUKh);
        try {
            aCap.setPricingEngine(engine);

            // We should get back the cap premium at strike 0.03 i.e. 227.6 bps
            double cached = common.cPriceUK.get(0, 0);

            if (fabs(cached - aCap.NPV()) >= 1e-10)
                fail("InterpolatingCPICapFloorEngine does not reproduce"
                        + " cached price: " + cached + " vs " + aCap.NPV());
        } finally {
            engine.unregisterWithAll();
        }
    }
}
