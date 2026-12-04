package models;

import jquant.Compounding;
import jquant.Handle;
import jquant.Option;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.IborCoupon;
import jquant.indexes.Euribor6M;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.instruments.VanillaSwap;
import jquant.math.Array;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.LevenbergMarquardt;
import jquant.models.CalibrationHelper;
import jquant.models.shortrate.calibrationhelpers.SwaptionHelper;
import jquant.models.shortrate.onefactormodels.CoxIngersollRoss;
import jquant.models.shortrate.onefactormodels.ExtendedCoxIngersollRoss;
import jquant.models.shortrate.onefactormodels.HullWhite;
import jquant.models.shortrate.onefactormodels.Vasicek;
import jquant.models.shortrate.twofactormodels.G2;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.pricingengines.swap.TreeVanillaSwapEngine;
import jquant.pricingengines.swaption.JamshidianSwaptionEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.DiscountCurve;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static jquant.Compounding.Continuous;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official cases of QuantLib {@code test-suite/shortratemodels.cpp} that were
 * not yet ported: all fourteen {@code ShortRateModelTests} cases.
 *
 * <p>The fixture data, expected values and tolerances are the official ones.
 * The official cached Hull-White values used here are the at-par coupon ones,
 * so the fixture pins at-par coupons for the class and restores the previous
 * setting afterwards; at-par is also the Java default, but the setting is
 * process-wide and not part of {@link SavedSettings}. Date and quote
 * mutations are restored by {@link SavedSettings} and the fixing history is
 * cleared before the settings are restored.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/test-suite/shortratemodels.cpp
 */
public class ShortRateModelTest {

    private static final class CalibrationData {
        final int start;
        final int length;
        final double volatility;

        CalibrationData(int start, int length, double volatility) {
            this.start = start;
            this.length = length;
            this.volatility = volatility;
        }
    }

    private static final CalibrationData[] CALIBRATION_DATA = {
            new CalibrationData(1, 5, 0.1148),
            new CalibrationData(2, 4, 0.1108),
            new CalibrationData(3, 3, 0.1070),
            new CalibrationData(4, 2, 0.1021),
            new CalibrationData(5, 1, 0.1000)
    };

    private static final class Flag implements Observer {
        private boolean up_ = false;

        boolean isUp() {
            return up_;
        }

        @Override
        public void registerWith(Observable observable) {
            if (observable != null)
                observable.registerObserver(this);
        }

        @Override
        public void unregisterWith(Observable observable) {
            if (observable != null)
                observable.unregisterObserver(this);
        }

        @Override
        public void unregisterWithAll() {
        }

        @Override
        public void update() {
            up_ = true;
        }
    }

    private SavedSettings savedSettings_;
    private boolean previousAtParCoupons_;

    @BeforeEach
    void setUp() {
        savedSettings_ = new SavedSettings();
        // The cached values below are the official at-par coupon ones.
        previousAtParCoupons_ = IborCoupon.Settings.instance().usingAtParCoupons();
        IborCoupon.Settings.instance().createAtParCoupons();
    }

    @AfterEach
    void tearDown() {
        // Clear the fixing history before restoring the evaluation date, as
        // the official fixture's teardown does.
        IndexManager.Instance.clearHistories();
        savedSettings_.restore();
        if (previousAtParCoupons_)
            IborCoupon.Settings.instance().createAtParCoupons();
        else
            IborCoupon.Settings.instance().createIndexedCoupons();
    }

    private static YieldTermStructure flatRate(Date today, double forward,
                                               DayCounter dayCounter) {
        return new FlatForward(today, forward, dayCounter,
                Compounding.Continuous, Frequency.ANNUAL);
    }

    private static List<CalibrationHelper> swaptions(HullWhite model,
                                                     Handle<YieldTermStructure> termStructure,
                                                     IborIndex index) {
        JamshidianSwaptionEngine engine = new JamshidianSwaptionEngine(model);
        List<CalibrationHelper> swaptions = new ArrayList<>();
        for (CalibrationData datum : CALIBRATION_DATA) {
            Handle<jquant.Quote> vol = new Handle<>(new SimpleQuote(datum.volatility), false);
            SwaptionHelper helper = new SwaptionHelper(
                    new Period(datum.start, TimeUnit.YEARS),
                    new Period(datum.length, TimeUnit.YEARS),
                    vol, index, new Period(1, TimeUnit.YEARS),
                    new Thirty360(Thirty360.Convention.BondBasis),
                    new Actual360(), termStructure);
            helper.setPricingEngine(engine);
            swaptions.add(helper);
        }
        return swaptions;
    }

    // ------------------------------------------------------------------
    // 1. Hull-White r0 update on relink
    // ------------------------------------------------------------------

    @Test
    void testHullWhiteUpdatesR0WhenTermStructureRelinks() {
        Date today = new Date(19, Month.MAY, 2026);
        Settings.instance.evaluationDate().equal(today);

        RelinkableHandle<YieldTermStructure> termStructure = new RelinkableHandle<>();
        termStructure.linkTo(flatRate(today, 0.02, new Actual365Fixed()), true);

        HullWhite model = new HullWhite(termStructure);

        termStructure.linkTo(flatRate(today, 0.05, new Actual365Fixed()), true);

        double expected = termStructure.currentLink()
                .forwardRate(0.0, 0.0, Continuous, Frequency.NO_FREQUENCY, false).rate();
        double tolerance = 1.0e-12;

        assertEquals(expected, model.r0(), tolerance,
                "failed to update r0 after relinking the term structure:\n"
                        + "expected:   " + expected + "\n"
                        + "calculated: " + model.r0());
    }

    // ------------------------------------------------------------------
    // 2. Extended CIR notification on relink
    // ------------------------------------------------------------------

    @Test
    void testExtendedCoxIngersollRossUpdatesWhenTermStructureRelinks() {
        Date today = new Date(19, Month.MAY, 2026);
        Settings.instance.evaluationDate().equal(today);

        RelinkableHandle<YieldTermStructure> termStructure = new RelinkableHandle<>();
        termStructure.linkTo(flatRate(today, 0.02, new Actual365Fixed()), true);

        ExtendedCoxIngersollRoss model = new ExtendedCoxIngersollRoss(
                termStructure, 0.02, 1.0, 1e-4, 0.02);

        Flag flag = new Flag();
        flag.registerWith(model);

        termStructure.linkTo(flatRate(today, 0.05, new Actual365Fixed()), true);

        assertTrue(flag.isUp(),
                "extended CIR model was not notified of the curve relink");
    }

    // ------------------------------------------------------------------
    // 3. Cached Hull-White calibration
    // ------------------------------------------------------------------

    @Test
    void testCachedHullWhite() {
        boolean usingAtParCoupons = IborCoupon.Settings.instance().usingAtParCoupons();

        Date today = new Date(15, Month.FEBRUARY, 2002);
        Date settlement = new Date(19, Month.FEBRUARY, 2002);
        Settings.instance.evaluationDate().equal(today);
        Handle<YieldTermStructure> termStructure = new Handle<>(
                flatRate(settlement, 0.04875825, new Actual365Fixed()), false);
        HullWhite model = new HullWhite(termStructure);
        IborIndex index = new Euribor6M(termStructure);

        List<CalibrationHelper> swaptions = swaptions(model, termStructure, index);

        LevenbergMarquardt optimizationMethod =
                new LevenbergMarquardt(1.0e-8, 1.0e-8, 1.0e-8);
        EndCriteria endCriteria = new EndCriteria(10000, 100, 1e-6, 1e-8, 1e-8);

        model.calibrate(swaptions, optimizationMethod, endCriteria);
        EndCriteria.Type ecType = model.endCriteria();

        double cachedA, cachedSigma;
        if (!usingAtParCoupons) {
            cachedA = 0.0463679;
            cachedSigma = 0.00579831;
        } else {
            cachedA = 0.0464041;
            cachedSigma = 0.00579912;
        }

        double tolerance = 1.3e-5;
        Array xMinCalculated = model.params();
        double yMinCalculated = model.value(xMinCalculated, swaptions);
        Array xMinExpected = new Array(new double[]{cachedA, cachedSigma});
        double yMinExpected = model.value(xMinExpected, swaptions);

        boolean ok = Math.abs(xMinCalculated.get(0) - cachedA) <= tolerance
                && Math.abs(xMinCalculated.get(1) - cachedSigma) <= tolerance;
        assertTrue(ok,
                "Failed to reproduce cached calibration results:\n"
                        + "calculated: a = " + xMinCalculated.get(0) + ", "
                        + "sigma = " + xMinCalculated.get(1) + ", "
                        + "f(a) = " + yMinCalculated + ",\n"
                        + "expected:   a = " + xMinExpected.get(0) + ", "
                        + "sigma = " + xMinExpected.get(1) + ", "
                        + "f(a) = " + yMinExpected + ",\n"
                        + "difference: a = " + (xMinCalculated.get(0) - xMinExpected.get(0)) + ", "
                        + "sigma = " + (xMinCalculated.get(1) - xMinExpected.get(1)) + ", "
                        + "f(a) = " + (yMinCalculated - yMinExpected) + ",\n"
                        + "end criteria = " + ecType);
    }

    @Test
    void testCachedHullWhiteFixedReversion() {
        boolean usingAtParCoupons = IborCoupon.Settings.instance().usingAtParCoupons();

        Date today = new Date(15, Month.FEBRUARY, 2002);
        Date settlement = new Date(19, Month.FEBRUARY, 2002);
        Settings.instance.evaluationDate().equal(today);
        Handle<YieldTermStructure> termStructure = new Handle<>(
                flatRate(settlement, 0.04875825, new Actual365Fixed()), false);
        HullWhite model = new HullWhite(termStructure, 0.05, 0.01);
        IborIndex index = new Euribor6M(termStructure);

        List<CalibrationHelper> swaptions = swaptions(model, termStructure, index);

        // Official LevenbergMarquardt() defaults.
        LevenbergMarquardt optimizationMethod =
                new LevenbergMarquardt(1.0e-8, 1.0e-8, 1.0e-8);
        EndCriteria endCriteria = new EndCriteria(1000, 500, 1E-8, 1E-8, 1E-8);

        model.calibrate(swaptions, optimizationMethod, endCriteria,
                new Constraint(null), new ArrayList<>(), HullWhite.FixedReversion());
        EndCriteria.Type ecType = model.endCriteria();

        double cachedA, cachedSigma;
        if (!usingAtParCoupons) {
            cachedA = 0.05;
            cachedSigma = 0.00585835;
        } else {
            cachedA = 0.05;
            cachedSigma = 0.00585858;
        }

        double tolerance = 1.0e-5;
        Array xMinCalculated = model.params();
        double yMinCalculated = model.value(xMinCalculated, swaptions);
        Array xMinExpected = new Array(new double[]{cachedA, cachedSigma});
        double yMinExpected = model.value(xMinExpected, swaptions);

        boolean ok = Math.abs(xMinCalculated.get(0) - cachedA) <= tolerance
                && Math.abs(xMinCalculated.get(1) - cachedSigma) <= tolerance;
        assertTrue(ok,
                "Failed to reproduce cached calibration results:\n"
                        + "calculated: a = " + xMinCalculated.get(0) + ", "
                        + "sigma = " + xMinCalculated.get(1) + ", "
                        + "f(a) = " + yMinCalculated + ",\n"
                        + "expected:   a = " + xMinExpected.get(0) + ", "
                        + "sigma = " + xMinExpected.get(1) + ", "
                        + "f(a) = " + yMinExpected + ",\n"
                        + "difference: a = " + (xMinCalculated.get(0) - xMinExpected.get(0)) + ", "
                        + "sigma = " + (xMinCalculated.get(1) - xMinExpected.get(1)) + ", "
                        + "f(a) = " + (yMinCalculated - yMinExpected) + ",\n"
                        + "end criteria = " + ecType);
    }

    @Test
    void testCachedHullWhite2() {
        boolean usingAtParCoupons = IborCoupon.Settings.instance().usingAtParCoupons();

        Date today = new Date(15, Month.FEBRUARY, 2002);
        Date settlement = new Date(19, Month.FEBRUARY, 2002);
        Settings.instance.evaluationDate().equal(today);
        Handle<YieldTermStructure> termStructure = new Handle<>(
                flatRate(settlement, 0.04875825, new Actual365Fixed()), false);
        HullWhite model = new HullWhite(termStructure);
        IborIndex index = new Euribor6M(termStructure);
        // Euribor 6m with zero fixing days.
        IborIndex index0 = new IborIndex(
                index.familyName(), index.tenor(), 0, index.currency(),
                index.fixingCalendar(), index.businessDayConvention(),
                index.endOfMonth(), index.dayCounter(), termStructure);

        List<CalibrationHelper> swaptions = swaptions(model, termStructure, index0);

        LevenbergMarquardt optimizationMethod =
                new LevenbergMarquardt(1.0e-8, 1.0e-8, 1.0e-8);
        EndCriteria endCriteria = new EndCriteria(10000, 100, 1e-6, 1e-8, 1e-8);

        model.calibrate(swaptions, optimizationMethod, endCriteria);
        EndCriteria.Type ecType = model.endCriteria();

        // The cached values were produced with an older version of the
        // JamshidianEngine not accounting for the delay between option
        // expiry and underlying start.
        double cachedA, cachedSigma;
        if (!usingAtParCoupons) {
            cachedA = 0.0481608;
            cachedSigma = 0.00582493;
        } else {
            cachedA = 0.0482063;
            cachedSigma = 0.00582687;
        }

        double tolerance = 1.0e-5;
        Array xMinCalculated = model.params();
        double yMinCalculated = model.value(xMinCalculated, swaptions);
        Array xMinExpected = new Array(new double[]{cachedA, cachedSigma});
        double yMinExpected = model.value(xMinExpected, swaptions);

        boolean ok = Math.abs(xMinCalculated.get(0) - cachedA) <= tolerance
                && Math.abs(xMinCalculated.get(1) - cachedSigma) <= tolerance;
        assertTrue(ok,
                "Failed to reproduce cached calibration results:\n"
                        + "calculated: a = " + xMinCalculated.get(0) + ", "
                        + "sigma = " + xMinCalculated.get(1) + ", "
                        + "f(a) = " + yMinCalculated + ",\n"
                        + "expected:   a = " + xMinExpected.get(0) + ", "
                        + "sigma = " + xMinExpected.get(1) + ", "
                        + "f(a) = " + yMinExpected + ",\n"
                        + "difference: a = " + (xMinCalculated.get(0) - xMinExpected.get(0)) + ", "
                        + "sigma = " + (xMinCalculated.get(1) - xMinExpected.get(1)) + ", "
                        + "f(a) = " + (yMinCalculated - yMinExpected) + ",\n"
                        + "end criteria = " + ecType);
    }

    // ------------------------------------------------------------------
    // 4. Hull-White swap pricing
    // ------------------------------------------------------------------

    @Test
    void testSwaps() {
        boolean usingAtParCoupons = IborCoupon.Settings.instance().usingAtParCoupons();

        Date today = Settings.instance.evaluationDate().Date();
        Calendar calendar = new Target();
        today = calendar.adjust(today);
        Settings.instance.evaluationDate().equal(today);

        Date settlement = calendar.advance(today, 2, TimeUnit.DAYS);

        List<Date> dates = List.of(
                settlement,
                calendar.advance(settlement, 1, TimeUnit.WEEKS),
                calendar.advance(settlement, 1, TimeUnit.MONTHS),
                calendar.advance(settlement, 3, TimeUnit.MONTHS),
                calendar.advance(settlement, 6, TimeUnit.MONTHS),
                calendar.advance(settlement, 9, TimeUnit.MONTHS),
                calendar.advance(settlement, 1, TimeUnit.YEARS),
                calendar.advance(settlement, 2, TimeUnit.YEARS),
                calendar.advance(settlement, 3, TimeUnit.YEARS),
                calendar.advance(settlement, 5, TimeUnit.YEARS),
                calendar.advance(settlement, 10, TimeUnit.YEARS),
                calendar.advance(settlement, 15, TimeUnit.YEARS));
        List<Double> discounts = List.of(
                1.0,
                0.999258,
                0.996704,
                0.990809,
                0.981798,
                0.972570,
                0.963430,
                0.929532,
                0.889267,
                0.803693,
                0.596903,
                0.433022);

        Handle<YieldTermStructure> termStructure = new Handle<>(
                new DiscountCurve(dates, discounts, new Actual365Fixed()), false);

        HullWhite model = new HullWhite(termStructure);

        int[] start = {-3, 0, 3};
        int[] length = {2, 5, 10};
        double[] rates = {0.02, 0.04, 0.06};
        IborIndex euribor = new Euribor6M(termStructure);

        TreeVanillaSwapEngine engine = new TreeVanillaSwapEngine(model, 120);

        double tolerance = usingAtParCoupons ? 1.0e-8 : 4.0e-3;

        for (int i = 0; i < start.length; i++) {

            Date startDate = calendar.advance(settlement, start[i], TimeUnit.MONTHS);
            if (TimeUtils.less(startDate, today)) {
                Date fixingDate = calendar.advance(startDate, -2, TimeUnit.DAYS);
                euribor.addFixing(fixingDate, 0.03, false);
            }

            for (int j = 0; j < length.length; j++) {

                // Official uses length[i] here, not length[j].
                Date maturity = calendar.advance(startDate, length[i], TimeUnit.YEARS);
                Schedule fixedSchedule = new Schedule(
                        startDate, maturity, new Period(1, TimeUnit.YEARS),
                        calendar, BusinessDayConvention.UNADJUSTED,
                        BusinessDayConvention.UNADJUSTED,
                        DateGenerationRule.FORWARD, false, new Date(), new Date());
                Schedule floatSchedule = new Schedule(
                        startDate, maturity, new Period(6, TimeUnit.MONTHS),
                        calendar, BusinessDayConvention.FOLLOWING,
                        BusinessDayConvention.FOLLOWING,
                        DateGenerationRule.FORWARD, false, new Date(), new Date());
                for (double rate : rates) {

                    VanillaSwap swap = new VanillaSwap(
                            VanillaSwap.Type.Payer, 1000000.0, fixedSchedule, rate,
                            new Thirty360(Thirty360.Convention.BondBasis),
                            floatSchedule, euribor, 0.0, new Actual360());
                    swap.setPricingEngine(new DiscountingSwapEngine(termStructure));
                    double expected = swap.NPV();
                    swap.setPricingEngine(engine);
                    double calculated = swap.NPV();

                    double error = Math.abs((expected - calculated) / expected);
                    assertFalse(error > tolerance,
                            "Failed to reproduce swap NPV:"
                                    + "\n    calculated: " + calculated
                                    + "\n    expected:   " + expected
                                    + "\n    rel. error: " + error);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 5. Futures convexity bias
    // ------------------------------------------------------------------

    @Test
    void testFuturesConvexityBias() {
        double futureQuote = 94.0;
        double sigma = 0.015;
        double t = 5.0;
        double tolerance = 0.0000001;

        double[][] data = {
                {5.25, 0.03, 0.0573037},
                {5.25, 1e-4, 0.0568627},
                {5.25, 0.0, 0.0568611},
                {5.001, 0.03, 0.0575736},
                {5.0, 0.03, 0.0575747}
        };

        for (double[] datum : data) {
            double T = datum[0], a = datum[1], expectedForward = datum[2];
            double futureImpliedRate = (100.0 - futureQuote) / 100.0;
            double calculatedForward = futureImpliedRate
                    - HullWhite.convexityBias(futureQuote, t, T, sigma, a);

            double error = Math.abs(calculatedForward - expectedForward);
            assertFalse(!(error < tolerance),
                    "Failed to reproduce convexity bias:"
                            + "\ncalculated: " + calculatedForward
                            + "\n  expected: " + expectedForward
                            + "\n     error: " + error
                            + "\n tolerance: " + tolerance);
        }
    }

    // ------------------------------------------------------------------
    // 6. G2 zero-bond pricing for small mean reversion
    // ------------------------------------------------------------------

    @Test
    void testG2DiscountBondForSmallMeanReversion() {
        double[][] cases = {
                {0.03, 1e-9, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88003659072582035},
                {0.03, 1e-8, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88003659138856715},
                {0.03, 1e-7, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88003659801603423},
                {0.03, 1e-6, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88003666429061573},
                {0.03, 1e-5, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88003732702749102},
                {0.03, 0.0001, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88004395350237115},
                {0.03, 0.001, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88011012895729353},
                {0.03, 0.1, 0.01, 1e-9, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.89274066161481982},
                {0.03, 0.1, 0.01, 1e-7, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.89274065456434843},
                {0.03, 0.1, 0.01, 1e-5, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.89273994952677022},
                {0.03, 0.1, 0.01, 0.001, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.89266954128089552},
                {0.03, 1e-7, 0.01, 2e-7, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88625548898935952},
                {0.03, 1e-6, 0.01, 1e-6, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.8862554988312159},
                {0.03, 1e-5, 0.01, 0.001, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88618543097653418},
                {0.03, 0.2, 0.01, 0.3, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88288328570041449},
                {0.03, 0.4, 0.01, 0.1, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.89837482145762172},
                {0.03, 0.5, 0.01, 0.125, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.899459669703478},
                {0.03, 0.45, 0.01, 0.04, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.90323235067173138},
                {0.03, 1.0, 0.01, 0.03, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.91184613030830664},
                {0.03, 3.0, 0.01, 5.0, 0.005, -0.5, 1.0, 5.0, 0.01, -0.01, 0.88573682792113109},
                {0.05, 1e-6, 0.02, 0.05, 0.01, 0.8, 0.5, 10.0, -0.02, 0.015, 0.6600529015892483},
                {0.05, 0.03, 0.02, 1e-7, 0.01, -0.9, 2.0, 30.0, 0.0, 0.0, 0.23888590049897576}
        };

        Date today = Settings.instance.evaluationDate().Date();
        double tolerance = 1e-14;
        for (double[] c : cases) {
            Handle<YieldTermStructure> termStructure = new Handle<>(
                    flatRate(today, c[0], new Actual365Fixed()), false);
            G2 model = new G2(termStructure, c[1], c[2], c[3], c[4], c[5]);
            double calculated = model.discountBond(c[6], c[7], c[8], c[9]);
            double error = Math.abs(calculated / c[10] - 1.0);
            assertFalse(error > tolerance,
                    "Failed to reproduce zero-bond price:"
                            + "\n  a, b          : " + c[1] + ", " + c[3]
                            + "\n  t, T          : " + c[6] + ", " + c[7]
                            + "\n  calculated    : " + calculated
                            + "\n  expected      : " + c[10]
                            + "\n  rel. error    : " + error
                            + "\n  tolerance     : " + tolerance);
        }
    }

    // ------------------------------------------------------------------
    // 7. Extended CIR zero-bond pricing
    // ------------------------------------------------------------------

    @Test
    void testExtendedCoxIngersollRossDiscountFactor() {
        Date today = Settings.instance.evaluationDate().Date();

        double rate = 0.1;
        Handle<YieldTermStructure> rTS = new Handle<>(
                flatRate(today, rate, new Actual365Fixed()), false);

        double now = 1.5;
        double maturity = 2.5;

        ExtendedCoxIngersollRoss cirModel =
                new ExtendedCoxIngersollRoss(rTS, rate, 1.0, 1e-4, rate);

        double expected = rTS.currentLink().discount(maturity, false)
                / rTS.currentLink().discount(now, false);
        double calculated = cirModel.discountBond(now, maturity, rate);

        double tol = 1e-6;
        double diff = Math.abs(expected - calculated);

        assertFalse(diff > tol,
                "Failed to reproduce zero bound price:"
                        + "\n  calculated: " + calculated
                        + "\n  expected  : " + expected
                        + "\n  difference: " + diff
                        + "\n  tolerance : " + tol);
    }

    // ------------------------------------------------------------------
    // 8. CIR short-expiry bond options
    // ------------------------------------------------------------------

    @Test
    void testCoxIngersollRossShortExpiryBondOptions() {
        // For short option expiries, the arguments of the non-central
        // chi-square distribution in the closed formula become very
        // large; it used to return 0, so that in-the-money calls were
        // priced at 0 and puts at minus their intrinsic value.
        CoxIngersollRoss model = new CoxIngersollRoss(0.03, 0.04, 0.3, 0.1);
        double bondMaturity = 1.0;

        double[][] cases = {
                {1.0 / 52, 0.90, 0.0696854342991965, 0.0},
                {1.0 / 365, 0.97, 6.19091004229057e-5, 8.16319849046085e-4}
        };

        double tolerance = 1e-12;
        for (double[] c : cases) {
            double expiry = c[0], strike = c[1];
            double call = model.discountBondOption(
                    Option.Type.Call, strike, expiry, bondMaturity);
            double put = model.discountBondOption(
                    Option.Type.Put, strike, expiry, bondMaturity);

            assertFalse(Math.abs(call - c[2]) > tolerance
                            || Math.abs(put - c[3]) > tolerance,
                    "Failed to reproduce CIR bond option prices:"
                            + "\n  expiry    : " + expiry
                            + "\n  strike    : " + strike
                            + "\n  call      : " + call
                            + "\n  expected  : " + c[2]
                            + "\n  put       : " + put
                            + "\n  expected  : " + c[3]
                            + "\n  tolerance : " + tolerance);
        }
    }

    // ------------------------------------------------------------------
    // 9. Vasicek zero-bond pricing for small mean reversion
    // ------------------------------------------------------------------

    @Test
    void testVasicekDiscountFactorForSmallMeanReversion() {
        double r0 = 0.05;
        double a = 1e-12;
        double b = 0.05;
        double sigma = 0.01;
        double lambda = 0.0;
        double now = 0.0;
        double maturity = 1.0;

        Vasicek model = new Vasicek(r0, a, b, sigma, lambda);

        double expected = Math.exp(-r0 * maturity
                + sigma * sigma * maturity * maturity * maturity / 6.0);
        double calculated = model.discountBond(now, maturity, r0);

        double tolerance = 1e-12;
        double error = Math.abs(expected - calculated);

        assertFalse(error > tolerance,
                "Failed to reproduce small-mean-reversion zero-bond price:"
                        + "\n  calculated: " + calculated
                        + "\n  expected  : " + expected
                        + "\n  error     : " + error
                        + "\n  tolerance : " + tolerance);
    }

    // ------------------------------------------------------------------
    // 10. Hull-White forward-start bond option for small mean reversion
    // ------------------------------------------------------------------

    @Test
    void testHullWhiteForwardStartBondOptionForSmallMeanReversion() {
        // Reference values: the model's own closed form for the forward-start
        // option variance, evaluated in 60-digit arithmetic so that the
        // cancellation between its exponential terms does not occur.
        // Flat 3% curve, sigma = 1%, call struck at 0.9 with a 5-year maturity
        // on a zero-coupon bond running from 7 to 10 years.
        Date today = new Date(6, Month.OCTOBER, 2026);
        Handle<YieldTermStructure> curve = new Handle<>(
                flatRate(today, 0.03, new Actual365Fixed()), false);
        double sigma = 0.01;

        double[][] data = {
                {1e-10, 0.02583033167966132},
                {1e-08, 0.025830330541905436},
                {1e-07, 0.025830320198673824},
                {1e-06, 0.02583021676672261},
                {1e-05, 0.025829182483700523},
                {0.0001, 0.025818843301606956},
                {0.001, 0.025715815418306653},
                {0.01, 0.024721072199122764},
                {0.1, 0.017614510032769554}
        };

        double tolerance = 1e-13;
        for (double[] datum : data) {
            double a = datum[0], expected = datum[1];
            HullWhite model = new HullWhite(curve, a, sigma);
            double calculated =
                    model.discountBondOption(Option.Type.Call, 0.9, 5.0, 7.0, 10.0);
            double error = Math.abs(calculated - expected);
            assertFalse(error > tolerance,
                    "Failed to reproduce forward-start bond option price for small mean reversion:"
                            + "\n  a         : " + a
                            + "\n  calculated: " + calculated
                            + "\n  expected  : " + expected
                            + "\n  error     : " + error
                            + "\n  tolerance : " + tolerance);
        }
    }

    // ------------------------------------------------------------------
    // 11. Vasicek zero-bond pricing just above the small-a cutoff
    // ------------------------------------------------------------------

    @Test
    void testVasicekDiscountFactorJustAboveSmallMeanReversionCutoff() {
        double[][] cases = {
                {0.03, 1.5e-8, 0.03, 0.01, 0.0, 5.0, 0.86250298709518503},
                {0.03, 2.0e-8, 0.03, 0.01, 0.0, 5.0, 0.86250298706149353},
                {0.03, 5.0e-8, 0.03, 0.01, 0.0, 5.0, 0.86250298685934446},
                {0.03, 1.0e-7, 0.03, 0.01, 0.0, 5.0, 0.86250298652242929},
                {0.03, 1.0e-6, 0.03, 0.01, 0.0, 5.0, 0.8625029804579708},
                {0.03, 1.0e-5, 0.03, 0.01, 0.0, 5.0, 0.86250291981478866},
                {0.03, 1.0e-4, 0.03, 0.01, 0.0, 5.0, 0.86250231352326301},
                {0.05, 1.0e-9, 0.04, 0.02, -0.3, 10.0, 0.87517331816777411},
                {0.05, 1.5e-8, 0.04, 0.02, -0.3, 10.0, 0.87517330591534837},
                {0.05, 1.0e-7, 0.04, 0.02, -0.3, 10.0, 0.87517323152564763},
                {0.05, 1.0e-5, 0.04, 0.02, -0.3, 10.0, 0.87516456763064299},
                {0.05, 1.0e-3, 0.04, 0.02, -0.3, 10.0, 0.87430134378833069},
                {0.05, 0.05, 0.04, 0.02, -0.3, 10.0, 0.8382610373371705},
                {0.05, 0.4, 0.04, 0.02, -0.3, 10.0, 0.73828243526215487},
                {0.05, 2.0, 0.04, 0.02, -0.3, 10.0, 0.68657658594684234}
        };

        double tolerance = 1e-14;
        for (double[] c : cases) {
            Vasicek model = new Vasicek(c[0], c[1], c[2], c[3], c[4]);
            double calculated = model.discountBond(0.0, c[5], c[0]);
            double error = Math.abs(calculated / c[6] - 1.0);
            assertFalse(error > tolerance,
                    "Failed to reproduce zero-bond price:"
                            + "\n  mean reversion: " + c[1]
                            + "\n  maturity      : " + c[5]
                            + "\n  calculated    : " + calculated
                            + "\n  expected      : " + c[6]
                            + "\n  rel. error    : " + error
                            + "\n  tolerance     : " + tolerance);
        }
    }

    // ------------------------------------------------------------------
    // 12. Vasicek bond options for small mean reversion
    // ------------------------------------------------------------------

    @Test
    void testVasicekDiscountBondOptionForSmallMeanReversion() {
        double r0 = 0.05;
        double b = 0.05;
        double sigma = 0.02;
        double lambda = 0.1;
        double maturity = 2.0;
        double bondMaturity = 7.0;
        double strike = 0.9;

        double[][] cases = {
                {1.0e-7, 0.0061208618684224086, 0.13114554144413559},
                {1.0e-5, 0.006120132213223925, 0.13114486562595751},
                {0.1, 0.0015560169600970369, 0.12618440799746233}
        };

        double tolerance = 1e-13;
        for (double[] c : cases) {
            Vasicek model = new Vasicek(r0, c[0], b, sigma, lambda);
            for (Option.Type type : new Option.Type[]{Option.Type.Call, Option.Type.Put}) {
                double calculated = model.discountBondOption(
                        type, strike, maturity, bondMaturity);
                double expected = type == Option.Type.Call ? c[1] : c[2];
                double error = Math.abs(calculated - expected);
                assertFalse(error > tolerance,
                        "Failed to reproduce bond option price:"
                                + "\n  mean reversion: " + c[0]
                                + "\n  option type   : " + type
                                + "\n  calculated    : " + calculated
                                + "\n  expected      : " + expected
                                + "\n  error         : " + error
                                + "\n  tolerance     : " + tolerance);
            }
        }
    }
}
