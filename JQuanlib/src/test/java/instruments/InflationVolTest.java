package instruments;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.experimental.inflation.InterpolatedNodes;
import jquant.experimental.inflation.InterpolatedYoYCapFloorTermPriceSurface;
import jquant.experimental.inflation.InterpolatedYoYOptionletStripper;
import jquant.experimental.inflation.KInterpolatedYoYOptionletVolatilitySurface;
import jquant.experimental.inflation.YoYCapFloorTermPriceSurface;
import jquant.experimental.inflation.YoYOptionletStripper;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.EUHICP;
import jquant.indexes.inflation.UKRPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.math.Matrix;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.inflation.YoYInflationUnitDisplacedBlackCapFloorEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.Inflation;
import jquant.termstructures.inflation.InterpolatedYoYInflationCurve;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.termstructures.volatility.inflation.ConstantCPIVolatility;
import jquant.termstructures.volatility.inflation.ConstantYoYOptionletVolatility;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.termstructures.yield.CubicZeroCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.TimeUnit;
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
 * Official QuantLib {@code test-suite/inflationvolatility.cpp} tests
 * (suite {@code InflationVolTests}).
 */
public class InflationVolTest {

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

    private void check(boolean ok, String message) {
        if (!ok)
            boostErrors.add(message);
    }

    private static void require(boolean ok, String message) {
        if (!ok)
            fail(message);
    }

    private static double fabs(double x) {
        return Math.abs(x);
    }

    private void checkClose(double x, double y, double tolerancePercent,
                            String message) {
        boolean ok;
        if (y == 0.0)
            ok = fabs(x) <= tolerancePercent;
        else
            ok = fabs(x / y - 1.0) * 100.0 <= tolerancePercent;
        check(ok, message + " (got " + x + ", expected " + y + ")");
    }

    /** Official {@code reset()}: drop the global references. */
    private static final class Fixture {
        Handle<YieldTermStructure> nominalEUR;
        Handle<YieldTermStructure> nominalGBP;
        final RelinkableHandle<YoYInflationTermStructure> yoyEU =
                new RelinkableHandle<>();
        final RelinkableHandle<YoYInflationTermStructure> yoyUK =
                new RelinkableHandle<>();
        YoYInflationIndex yoyIndexEU;
        YoYInflationIndex yoyIndexUK;
        final List<Double> cStrikesEU = new ArrayList<>();
        final List<Double> fStrikesEU = new ArrayList<>();
        final List<Period> cfMaturitiesEU = new ArrayList<>();
        Matrix cPriceEU;
        Matrix fPriceEU;
        InterpolatedYoYCapFloorTermPriceSurface priceSurfEU;
    }

    private static final double[] TIMES_EUR = {
            0.0109589, 0.0684932, 0.263014, 0.317808, 0.567123, 0.816438,
            1.06575, 1.31507, 1.56438, 2.0137, 3.01918, 4.01644,
            5.01644, 6.01644, 7.01644, 8.01644, 9.02192, 10.0192,
            12.0192, 15.0247, 20.0301, 25.0356, 30.0329, 40.0384,
            50.0466};
    private static final double[] RATES_EUR = {
            0.0415600, 0.0426840, 0.0470980, 0.0458506, 0.0449550, 0.0439784,
            0.0431887, 0.0426604, 0.0422925, 0.0424591, 0.0421477, 0.0421853,
            0.0424016, 0.0426969, 0.0430804, 0.0435011, 0.0439368, 0.0443825,
            0.0452589, 0.0463389, 0.0472636, 0.0473401, 0.0470629, 0.0461092,
            0.0450794};

    private static final double[] TIMES_GBP = {
            0.008219178, 0.010958904, 0.01369863, 0.019178082, 0.073972603,
            0.323287671, 0.57260274, 0.821917808, 1.071232877, 1.320547945,
            1.506849315, 2.002739726, 3.002739726, 4.002739726, 5.005479452,
            6.010958904, 7.008219178, 8.005479452, 9.008219178, 10.00821918,
            12.01369863, 15.0109589, 20.01369863, 25.01917808, 30.02191781,
            40.03287671, 50.03561644, 60.04109589, 70.04931507};
    private static final double[] RATES_GBP = {
            0.0577363, 0.0582314, 0.0585265, 0.0587165, 0.0596598,
            0.0612506, 0.0589676, 0.0570512, 0.0556147, 0.0546082,
            0.0549492, 0.053801, 0.0529333, 0.0524068, 0.0519712,
            0.0516615, 0.0513711, 0.0510433, 0.0507974, 0.0504833,
            0.0498998, 0.0490464, 0.04768, 0.0464862, 0.045452,
            0.0437699, 0.0425311, 0.0420073, 0.041151};

    private static final double[] YOY_EU_RATES = {
            0.0237951,
            0.0238749, 0.0240334, 0.0241934, 0.0243567, 0.0245323,
            0.0247213, 0.0249348, 0.0251768, 0.0254337, 0.0257258,
            0.0260217, 0.0263006, 0.0265538, 0.0267803, 0.0269378,
            0.0270608, 0.0271363, 0.0272, 0.0272512, 0.0272927,
            0.027317, 0.0273615, 0.0273811, 0.0274063, 0.0274307,
            0.0274625, 0.027527, 0.0275952, 0.0276734, 0.027794};

    private static final double[] CAP_STRIKES_EU =
            {0.02, 0.025, 0.03, 0.035, 0.04, 0.05};
    private static final double[] FLOOR_STRIKES_EU =
            {-0.01, 0.00, 0.005, 0.01, 0.015, 0.02};
    private static final Period[] CAP_MATURITIES_EU = {
            new Period(3, TimeUnit.YEARS), new Period(5, TimeUnit.YEARS),
            new Period(7, TimeUnit.YEARS), new Period(10, TimeUnit.YEARS),
            new Period(15, TimeUnit.YEARS), new Period(20, TimeUnit.YEARS),
            new Period(30, TimeUnit.YEARS)};
    private static final double[][] CAP_PRICES_EU = {
            {116.225, 204.945, 296.285, 434.29, 654.47, 844.775, 1132.33},
            {34.305, 71.575, 114.1, 184.33, 307.595, 421.395, 602.35},
            {6.37, 19.085, 35.635, 66.42, 127.69, 189.685, 296.195},
            {1.325, 5.745, 12.585, 26.945, 58.95, 94.08, 158.985},
            {0.501, 2.37, 5.38, 13.065, 31.91, 53.95, 96.97},
            {0.501, 0.695, 1.47, 4.415, 12.86, 23.75, 46.7}};
    private static final double[][] FLOOR_PRICES_EU = {
            {0.501, 0.851, 2.44, 6.645, 16.23, 26.85, 46.365},
            {0.501, 2.236, 5.555, 13.075, 28.46, 44.525, 73.08},
            {1.025, 3.935, 9.095, 19.64, 39.93, 60.375, 96.02},
            {2.465, 7.885, 16.155, 31.6, 59.34, 86.21, 132.045},
            {6.9, 17.92, 32.085, 56.08, 95.95, 132.85, 194.18},
            {23.52, 47.625, 74.085, 114.355, 175.72, 229.565, 316.285}};

    /** Port of the official {@code setup()} helper. */
    private static Fixture setup() {
        // make sure of the evaluation date
        Date eval = new Date(23, Month.NOVEMBER, 2007);
        Settings.instance.evaluationDate().equal(eval);

        Fixture f = new Fixture();
        f.yoyIndexUK = new YoYInflationIndex(new UKRPI(), f.yoyUK);
        f.yoyIndexEU = new YoYInflationIndex(new EUHICP(), f.yoyEU);

        // nominal yield curve (interpolated; times assume year parts have
        // 365 days)
        List<Date> d = new ArrayList<>();
        List<Double> r = new ArrayList<>();
        for (int i = 0; i < TIMES_EUR.length; i++) {
            r.add(RATES_EUR[i]);
            int ys = (int) Math.floor(TIMES_EUR[i]);
            int ds = (int) ((TIMES_EUR[i] - ys) * 365);
            Date dd = eval.add(new Period(ys, TimeUnit.YEARS))
                    .add(new Period(ds, TimeUnit.DAYS));
            d.add(dd);
        }
        CubicZeroCurve euriborTS = new CubicZeroCurve(d, r,
                new Actual365Fixed());
        f.nominalEUR = new Handle<>(euriborTS, false);

        d = new ArrayList<>();
        r = new ArrayList<>();
        for (int i = 0; i < TIMES_GBP.length; i++) {
            r.add(RATES_GBP[i]);
            int ys = (int) Math.floor(TIMES_GBP[i]);
            int ds = (int) ((TIMES_GBP[i] - ys) * 365);
            Date dd = eval.add(new Period(ys, TimeUnit.YEARS))
                    .add(new Period(ds, TimeUnit.DAYS));
            d.add(dd);
        }
        CubicZeroCurve gbpLiborTS = new CubicZeroCurve(d, r,
                new Actual365Fixed());
        f.nominalGBP = new Handle<>(gbpLiborTS, false);

        // times = years - lag, where the lag is 2 months or 2/12
        // because this data is derived from cap/floor data that
        // is based on a 2 month lag.
        // note that these are NOT swap rates
        // also note that the first value MUST be in the base period
        // i.e. the first rate is for a negative time
        Date baseDate = Inflation.inflationPeriod(
                eval.substract(new Period(1, TimeUnit.MONTHS)),
                f.yoyIndexEU.frequency()).first;
        List<Date> dy = new ArrayList<>();
        List<Double> ry = new ArrayList<>();
        dy.add(baseDate);
        ry.add(YOY_EU_RATES[0]);

        // cap maturities are based on the observation lag
        Target cal = new Target();
        Date capStartDate = cal.advance(eval, -2, TimeUnit.MONTHS,
                BusinessDayConvention.MODIFIED_FOLLOWING);
        for (int i = 1; i < YOY_EU_RATES.length; i++) {
            Date dd = cal.advance(capStartDate, i, TimeUnit.YEARS,
                    BusinessDayConvention.MODIFIED_FOLLOWING);
            dy.add(dd);
            ry.add(YOY_EU_RATES[i]);
        }

        InterpolatedYoYInflationCurve pYTSEU =
                new InterpolatedYoYInflationCurve(eval, dy, ry,
                        Frequency.MONTHLY, new Actual365Fixed());
        f.yoyEU.linkTo(pYTSEU, true);

        // price data
        for (double v : CAP_STRIKES_EU)
            f.cStrikesEU.add(v);
        for (double v : FLOOR_STRIKES_EU)
            f.fStrikesEU.add(v);
        for (Period p : CAP_MATURITIES_EU)
            f.cfMaturitiesEU.add(p);
        f.cPriceEU = new Matrix(CAP_PRICES_EU);
        f.fPriceEU = new Matrix(FLOOR_PRICES_EU);

        return f;
    }

    /** Port of the official {@code setupPriceSurface()} helper. */
    private static void setupPriceSurface(Fixture f) {
        // construct:
        //  calendar, business day convention, and day counter are
        //  taken from the nominal base give the reference date for
        //  the inflation options (generally 2 or 3 months before
        //  nominal reference date)
        int fixingDays = 0;
        int lag = 3; // must be 3 because we use an interpolated index (EU)
        Period yyLag = new Period(lag, TimeUnit.MONTHS);
        Actual365Fixed dc = new Actual365Fixed();
        Target cal = new Target();
        BusinessDayConvention bdc = BusinessDayConvention.MODIFIED_FOLLOWING;
        Handle<YieldTermStructure> n = new Handle<>(
                f.nominalEUR.currentLink(), false);
        f.priceSurfEU = new InterpolatedYoYCapFloorTermPriceSurface(
                fixingDays, yyLag, f.yoyIndexEU, CPI.InterpolationType.Linear,
                n, dc, cal, bdc,
                f.cStrikesEU, f.fStrikesEU, f.cfMaturitiesEU,
                f.cPriceEU, f.fPriceEU);
    }

    /** Exposes the stripped vol curves, as the official test subclass. */
    private static final class InspectableStripper
            extends InterpolatedYoYOptionletStripper {
        List<YoYOptionletVolatilitySurface> curves() {
            return volCurves_;
        }
    }

    @Test
    void testYoYPriceSurfaceToVol() {
        System.out.println("Testing conversion from YoY price surface "
                + "to YoY volatility surface...");

        Fixture f = setup();
        try {
            // first get the price surface set up
            setupPriceSurface(f);

            // caplet pricer, recall that
            // setCapletVolatility(Handle<YoYOptionletVolatilitySurface>)
            // exists ... we'll use it with the -Curve variant of the
            // surface; test UNIT DISPLACED pricer
            Handle<YoYOptionletVolatilitySurface> hVS =
                    new Handle<>(null, false);
            YoYInflationUnitDisplacedBlackCapFloorEngine yoyPricerUD =
                    new YoYInflationUnitDisplacedBlackCapFloorEngine(
                            f.yoyIndexEU, hVS, f.nominalEUR);
            // N.B. the vol gets set in the stripper ... else no point!

            // cap stripper
            InspectableStripper yoyOptionletStripper =
                    new InspectableStripper();

            // now set up all the variables for the stripping
            int settlementDays = 0;
            Target cal = new Target();
            BusinessDayConvention bdc =
                    BusinessDayConvention.MODIFIED_FOLLOWING;
            Actual365Fixed dc = new Actual365Fixed();

            Period lag = f.priceSurfEU.observationLag();

            // when you have bad data, i.e. very low/constant
            // prices for short dated extreme strikes
            // then you cannot assume constant caplet vol
            // (else arbitrage)
            // N.B. if this is too extreme then can't
            // get a no-arbitrage solution anyway
            // the way the slope is used means that the slope is
            // proportional to the level so higher slopes at
            // the edges when things are more volatile
            double slope = -0.5;

            // Actually it doesn't matter what the interpolation is
            // because we only intend to use the K values that correspond
            // to quotes ... for model fitting.
            KInterpolatedYoYOptionletVolatilitySurface yoySurf =
                    new KInterpolatedYoYOptionletVolatilitySurface(
                            settlementDays, cal, bdc, dc, lag,
                            f.priceSurfEU, yoyPricerUD, yoyOptionletStripper,
                            slope);

            // Bootstrapped curves must expose their calibrated nodes
            // through the shared interface.
            require(!yoyOptionletStripper.curves().isEmpty(),
                    "no vol curves were stripped");
            for (YoYOptionletVolatilitySurface curve
                    : yoyOptionletStripper.curves()) {
                require(curve instanceof InterpolatedNodes,
                        "stripped curve does not expose its nodes");
                InterpolatedNodes interpolated = (InterpolatedNodes) curve;
                curve.update();
                List<Map.Entry<Date, Double>> nodes = interpolated.nodes();
                List<Date> dates = interpolated.dates();
                List<Double> data = interpolated.data();
                require(nodes.size() > 1,
                        "expected more than one node, got " + nodes.size());
                require(nodes.size() == dates.size(),
                        "node count " + nodes.size()
                                + " differs from date count "
                                + dates.size());
                require(nodes.size() == data.size(),
                        "node count " + nodes.size()
                                + " differs from data count " + data.size());
                for (int i = 0; i < nodes.size(); i++) {
                    check(nodes.get(i).getKey().equals(dates.get(i)),
                            "node " + i + " date " + nodes.get(i).getKey()
                                    + " differs from " + dates.get(i));
                    check(nodes.get(i).getValue().equals(data.get(i)),
                            "node " + i + " value " + nodes.get(i).getValue()
                                    + " differs from " + data.get(i));
                }
            }

            // now use it for something ... like stating what the
            // T=const lines look like
            double[] volATyear1 = {
                    0.0129, 0.0094, 0.0083, 0.0073, 0.0064,
                    0.0058, 0.0042, 0.0046, 0.0053, 0.0064,
                    0.0098};
            double[] volATyear3 = {
                    0.0080, 0.0058, 0.0051, 0.0045, 0.0040,
                    0.0035, 0.0026, 0.0028, 0.0033, 0.0040,
                    0.0061};

            Date d = yoySurf.baseDate().add(new Period(1, TimeUnit.YEARS));
            YoYOptionletStripper.Slice someSlice = yoySurf.Dslice(d);

            int n = someSlice.first.size();
            double eps = 0.0001;
            for (int i = 0; i < n; i++) {
                require(fabs(someSlice.second.get(i) - volATyear1[i]) < eps,
                        "could not recover 1yr vol: "
                                + someSlice.second.get(i) + " vs "
                                + volATyear1[i]);
            }

            d = yoySurf.baseDate().add(new Period(3, TimeUnit.YEARS));
            YoYOptionletStripper.Slice someOtherSlice =
                    yoySurf.Dslice(d);
            n = someOtherSlice.first.size();
            for (int i = 0; i < n; i++) {
                require(fabs(someOtherSlice.second.get(i) - volATyear3[i])
                                < eps,
                        "could not recover 3yr vol: "
                                + someOtherSlice.second.get(i) + " vs "
                                + volATyear3[i]);
            }
        } finally {
            // the official reset(): drop the global references
            f.yoyIndexEU = null;
            f.yoyIndexUK = null;
            f.priceSurfEU = null;
            f.cPriceEU = null;
            f.fPriceEU = null;
        }
    }

    @Test
    void testYoYPriceSurfaceToATM() {
        System.out.println("Testing conversion from YoY cap-floor surface "
                + "to YoY inflation term structure...");

        Fixture f = setup();
        try {
            setupPriceSurface(f);

            YoYCapFloorTermPriceSurface.TimeRates yyATMt =
                    f.priceSurfEU.atmYoYSwapTimeRates();
            YoYCapFloorTermPriceSurface.DateRates yyATMd =
                    f.priceSurfEU.atmYoYSwapDateRates();

            double[] crv = {0.024586, 0.0247575, 0.0249396, 0.0252596,
                    0.0258498, 0.0262883, 0.0267915};
            double[] swaps = {0.024586, 0.0247575, 0.0249396, 0.0252596,
                    0.0258498, 0.0262883, 0.0267915};
            double[] ayoy = {0.0247659, 0.0251437, 0.0255945, 0.0265015,
                    0.0280457, 0.0285534, 0.0295884};
            double eps = 2e-5;
            for (int i = 0; i < yyATMt.first.size(); i++) {
                require(fabs(yyATMt.second.get(i) - crv[i]) < eps,
                        "could not recover cached yoy swap curve "
                                + yyATMt.second.get(i) + " vs " + crv[i]);
            }

            for (int i = 0; i < yyATMd.first.size(); i++) {
                require(fabs(f.priceSurfEU.atmYoYSwapRate(
                                yyATMd.first.get(i)) - swaps[i]) < eps,
                        "could not recover yoy swap curve "
                                + f.priceSurfEU.atmYoYSwapRate(
                                yyATMd.first.get(i))
                                + " vs " + swaps[i]);
            }
            for (int i = 0; i < yyATMd.first.size(); i++) {
                require(fabs(f.priceSurfEU.atmYoYRate(
                                yyATMd.first.get(i)) - ayoy[i]) < eps,
                        "could not recover cached yoy curve "
                                + f.priceSurfEU.atmYoYRate(
                                yyATMd.first.get(i))
                                + " vs " + ayoy[i]
                                + " at " + yyATMd.first.get(i));
            }
        } finally {
            f.yoyIndexEU = null;
            f.yoyIndexUK = null;
            f.priceSurfEU = null;
            f.cPriceEU = null;
            f.fPriceEU = null;
        }
    }

    @Test
    void testConstantVolatilityQuoteIsObserved() {
        System.out.println("Testing that constant inflation volatility "
                + "surfaces observe their quote...");

        SimpleQuote quote = new SimpleQuote(0.01);
        Handle<Quote> handle = new Handle<>(quote, true);

        ConstantCPIVolatility cpi = new ConstantCPIVolatility(
                handle, 0, new Target(), BusinessDayConvention.FOLLOWING,
                new Actual365Fixed(), new Period(3, TimeUnit.MONTHS),
                Frequency.MONTHLY, false);
        ConstantYoYOptionletVolatility yoy =
                new ConstantYoYOptionletVolatility(
                        handle, 0, new Target(),
                        BusinessDayConvention.FOLLOWING,
                        new Actual365Fixed(),
                        new Period(3, TimeUnit.MONTHS),
                        Frequency.MONTHLY, false);

        Flag cpiFlag = new Flag();
        Flag yoyFlag = new Flag();
        cpiFlag.registerWith(cpi);
        yoyFlag.registerWith(yoy);
        cpiFlag.lower();
        yoyFlag.lower();

        quote.setValue(0.02);

        check(cpiFlag.isUp(), "ConstantCPIVolatility did not notify when "
                + "its quote moved");
        check(yoyFlag.isUp(), "ConstantYoYOptionletVolatility did not "
                + "notify when its quote moved");

        // volatilityImpl reads the quote on every call, so these pass
        // either way.
        checkClose(cpi.volatility(1.0, 0.02), 0.02, 1.0e-10,
                "ConstantCPIVolatility quote mismatch");
        checkClose(yoy.volatility(1.0, 0.02), 0.02, 1.0e-10,
                "ConstantYoYOptionletVolatility quote mismatch");

        cpiFlag.unregisterWithAll();
        yoyFlag.unregisterWithAll();
    }

    /** Local copy of the official test-suite {@code Flag} helper. */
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
