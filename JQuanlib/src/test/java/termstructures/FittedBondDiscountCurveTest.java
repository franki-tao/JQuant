package termstructures;

import jquant.Compounding;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.instruments.Bond;
import jquant.instruments.FixedRateBond;
import jquant.instruments.ZeroCouponBond;
import jquant.math.Array;
import jquant.math.MathUtils;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.OptimizationMethod;
import jquant.math.optimization.PositiveConstraint;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BondHelper;
import jquant.termstructures.yield.ExponentialSplinesFitting;
import jquant.termstructures.yield.FittedBondDiscountCurve;
import jquant.termstructures.yield.NelsonSiegelFitting;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.Canada;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.ActualActual;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official BOOST ports of {@code test-suite/fittedbonddiscountcurve.cpp}:
 * <ul>
 *   <li>{@link #testEvaluation()};</li>
 *   <li>{@link #testFlatExtrapolation()};</li>
 *   <li>{@link #testRequiredGuess()};</li>
 *   <li>{@link #testGuessSize()};</li>
 *   <li>{@link #testConstraint()}.</li>
 * </ul>
 *
 * <p>Official dates, quotes, guesses, expected error codes and tolerances are
 * transcribed unchanged. {@code QL_CHECK_CLOSE(..., 1.0)} and
 * {@code QL_CHECK_CLOSE(..., 6)} are Boost percentage-relative checks.
 */
public class FittedBondDiscountCurveTest {

    private SavedSettings savedSettings;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
    }

    @AfterEach
    void restoreSettings() {
        savedSettings.restore();
    }

    private static Handle<Quote> makeQuoteHandle(double value) {
        return new Handle<>(new SimpleQuote(value), true);
    }

    /** Boost/QL {@code QL_CHECK_CLOSE}: percentage-relative tolerance. */
    private static void checkClosePercent(double calculated, double expected,
                                          double tolerancePercent,
                                          String message) {
        final double relativePercent = Math.abs(calculated - expected)
                / Math.abs(expected) * 100.0;
        assertTrue(relativePercent <= tolerancePercent, message
                + "\n    calculated: " + calculated
                + "\n    expected:   " + expected
                + "\n    tolerance:  " + tolerancePercent + "%");
    }

    private static Bond canadianBond(Date issue, Date maturity, Date first,
                                     double coupon) {
        Schedule schedule = new Schedule(issue, maturity,
                new Period(6, TimeUnit.MONTHS), new Canada(),
                BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING,
                DateGenerationRule.FORWARD, false, first, new Date());
        // Official five-argument FixedRateBond defaults: Following, 100.0.
        return new FixedRateBond(2, 100.0, schedule, new double[]{coupon},
                new ActualActual(ActualActual.Convention.ISDA),
                BusinessDayConvention.FOLLOWING, 100.0);
    }

    @Test
    public void testEvaluation() {
        System.out.println(
                "Testing that fitted bond curves work as evaluators...");

        Date today = Settings.instance.evaluationDate().Date();
        Date maxDate = today.add(new Period(10, TimeUnit.YEARS));

        ExponentialSplinesFitting fittingMethod =
                new ExponentialSplinesFitting();

        Array parameters = new Array(new double[]{
                -51293.44,
                -212240.36,
                168668.51,
                88792.51,
                120712.13,
                -34332.83,
                -66479.66,
                13605.17,
                0.0
        });

        FittedBondDiscountCurve curve1 = new FittedBondDiscountCurve(
                today, fittingMethod, parameters, maxDate,
                new Actual365Fixed());

        FittedBondDiscountCurve curve2 = new FittedBondDiscountCurve(
                0, new Target(), fittingMethod, parameters, maxDate,
                new Actual365Fixed());

        // they work...
        assertDoesNotThrow(() -> curve1.discount(3.0));
        assertDoesNotThrow(() -> curve2.discount(3.0));

        // ...but not after the max date
        IllegalArgumentException e1 = assertThrows(
                IllegalArgumentException.class, () -> curve1.discount(12.0));
        assertTrue(e1.getMessage().contains("past max curve time"),
                e1.getMessage());
        IllegalArgumentException e2 = assertThrows(
                IllegalArgumentException.class, () -> curve2.discount(12.0));
        assertTrue(e2.getMessage().contains("past max curve time"),
                e2.getMessage());
    }

    @Test
    public void testFlatExtrapolation() {
        System.out.println(
                "Testing fitted bond curve with flat extrapolation...");

        Date asof = new Date(15, Month.JULY, 2019);
        Settings.instance.evaluationDate().equal(asof);

        // market quotes for bonds below
        double[] quotes = {101.2100, 100.6270, 99.9210, 101.6700};

        List<Bond> bonds = new ArrayList<>();

        // EJ5346956
        bonds.add(canadianBond(new Date(1, Month.FEBRUARY, 2013),
                new Date(3, Month.FEBRUARY, 2020),
                new Date(3, Month.AUGUST, 2013), 0.046));

        // EK9689119
        bonds.add(canadianBond(new Date(12, Month.JUNE, 2015),
                new Date(12, Month.JUNE, 2020),
                new Date(12, Month.DECEMBER, 2015), 0.0295));

        // AQ1410069
        bonds.add(canadianBond(new Date(24, Month.NOVEMBER, 2017),
                new Date(24, Month.NOVEMBER, 2020),
                new Date(24, Month.MAY, 2018), 0.02689));

        // AM5387676
        bonds.add(canadianBond(new Date(21, Month.FEBRUARY, 2017),
                new Date(21, Month.FEBRUARY, 2022),
                new Date(21, Month.AUGUST, 2017), 0.0338));

        List<BondHelper> helpers = new ArrayList<>();

        for (int i = 0; i < bonds.size(); ++i) {
            helpers.add(new BondHelper(makeQuoteHandle(quotes[i]),
                    bonds.get(i)));
        }

        // method1 with the usual extrapolation
        NelsonSiegelFitting method1 = new NelsonSiegelFitting();

        // method2 extrapoates flat before the first and after the last bond
        // maturity
        NelsonSiegelFitting method2 = new NelsonSiegelFitting(
                new Array(new double[0]), (OptimizationMethod) null,
                new Array(new double[0]),
                new Actual365Fixed().yearFraction(asof,
                        helpers.get(0).bond().maturityDate()),
                new Actual365Fixed().yearFraction(asof,
                        helpers.get(helpers.size() - 1)
                                .bond().maturityDate()));

        // Set a guess that will provoke a "bad" calibration for method1,
        // actually this result was observed as a real calibration outcome
        // given the default guess. The setup was more elaborate though and we
        // do not aim to replicate that here.

        Array guess = new Array(new double[]{0.0317, 5.0, -3.6796, 24.1703});

        // build the fitted bond curves

        FittedBondDiscountCurve curve1 = new FittedBondDiscountCurve(
                asof, helpers, new Actual365Fixed(), method1,
                1E-10, 10000, guess);

        FittedBondDiscountCurve curve2 = new FittedBondDiscountCurve(
                asof, helpers, new Actual365Fixed(), method2,
                1E-10, 10000, guess);

        curve1.enableExtrapolation();
        curve2.enableExtrapolation();

        // extract the model prices using the two curves

        List<Bond.Price> modelPrices1 = new ArrayList<>();
        List<Bond.Price> modelPrices2 = new ArrayList<>();

        PricingEngine engine1 = new DiscountingBondEngine(
                new Handle<YieldTermStructure>(curve1, true));
        PricingEngine engine2 = new DiscountingBondEngine(
                new Handle<YieldTermStructure>(curve2, true));

        for (Bond bond : bonds) {
            bond.setPricingEngine(engine1);
            modelPrices1.add(new Bond.Price(bond.cleanPrice(),
                    Bond.Price.Type.CLEAN));
            bond.setPricingEngine(engine2);
            modelPrices2.add(new Bond.Price(bond.cleanPrice(),
                    Bond.Price.Type.CLEAN));
        }

        assertEquals(EndCriteria.Type.MaxIterations,
                curve1.fitResults().errorCode());

        // Unfortunately, the error code for curve2 depends on the
        // floating-point flags used during compilation so we can't have a
        // corresponding check. We can check that the costs for the two fits
        // are similar, though:

        double cost1 = Math.sqrt(curve1.fitResults().minimumCostValue());
        double cost2 = Math.sqrt(curve2.fitResults().minimumCostValue());
        assertTrue(Math.abs(cost1 - cost2) <= 1e-3,
                "costs differ: curve1 = " + cost1 + ", curve2 = " + cost2);

        // the resulting cost values are similar for both approaches
        // i.e. the fit has a similar quality, I get for example:
        // fitted curve cost1 = 0.0921232
        // fitted curve cost2 = 0.0919438

        // It turns out that the model yields are quite close for model1 and
        // model2 while the curve yields are hugely different: for model1 the
        // yields are completely off (>> 100%) while for model2 they are close
        // to the bond model yields, as it should be.
        //
        // helper  maturity  market yield model yield 1 model yield 2 curve yield 1 curve yield 2
        //  0      0.556164     0.0235711     0.0235647     0.0235709       8.69643     0.0235709
        //  1      0.912329     0.0222977     0.0231515     0.0231468       5.31326     0.0231466
        //  2       1.36438     0.0272363     0.0254977     0.0255014       3.56288      0.025524
        //  3       2.61096     0.0268932     0.0277398     0.0277418       1.87629     0.0278147

        for (int i = 0; i < helpers.size(); ++i) {
            double t = curve1.timeFromReference(
                    helpers.get(i).bond().maturityDate());
            // double marketYield = bonds.get(i).yield(quotes[i],
            //     new Actual365Fixed(), Compounding.Continuous,
            //     Frequency.NO_FREQUENCY);
            // double modelYield1 = bonds.get(i).yield(modelPrices1.get(i),
            //     new Actual365Fixed(), Compounding.Continuous,
            //     Frequency.NO_FREQUENCY);
            double modelYield2 = bonds.get(i).yield(modelPrices2.get(i),
                    new Actual365Fixed(), Compounding.Continuous,
                    Frequency.NO_FREQUENCY);
            double curveYield1 = curve1.zeroRate(t,
                    Compounding.Continuous, Frequency.ANNUAL, false).rate();
            double curveYield2 = curve2.zeroRate(t,
                    Compounding.Continuous, Frequency.ANNUAL, false).rate();

            if (curveYield1 < 1.0) {
                assertTrue(false,
                        "Expecting huge yield; the test premise might be outdated");
            }
            // 1.0 percent relative tolerance
            checkClosePercent(modelYield2, curveYield2, 1.0,
                    "model and curve yields are not close for bond " + i);
        }

        // resetting the guess changes the calibration

        curve1.resetGuess(new Array(new double[]{0.02, 0.0, 0.0, 0.0}));

        assertEquals(EndCriteria.Type.StationaryPoint,
                curve1.fitResults().errorCode());

        for (int i = 0; i < helpers.size(); ++i) {
            double t = curve1.timeFromReference(
                    helpers.get(i).bond().maturityDate());
            double modelYield1 = bonds.get(i).yield(modelPrices1.get(i),
                    new Actual365Fixed(), Compounding.Continuous,
                    Frequency.NO_FREQUENCY);
            double curveYield1 = curve1.zeroRate(t,
                    Compounding.Continuous, Frequency.ANNUAL, false).rate();

            // somewhat better, within a dozen bps
            checkClosePercent(modelYield1, curveYield1, 6.0,
                    "model and curve yields are not close for bond " + i
                            + " after resetting the guess");
        }
    }

    private static List<BondHelper> zeroCouponHelpers() {
        Date today = Settings.instance.evaluationDate().Date();
        List<BondHelper> helpers = new ArrayList<>(4);
        helpers.add(new BondHelper(makeQuoteHandle(99.0),
                new ZeroCouponBond(3, new Target(), 100.0,
                        today.add(new Period(1, TimeUnit.YEARS)))));
        helpers.add(new BondHelper(makeQuoteHandle(98.0),
                new ZeroCouponBond(3, new Target(), 100.0,
                        today.add(new Period(2, TimeUnit.YEARS)))));
        helpers.add(new BondHelper(makeQuoteHandle(95.0),
                new ZeroCouponBond(3, new Target(), 100.0,
                        today.add(new Period(5, TimeUnit.YEARS)))));
        helpers.add(new BondHelper(makeQuoteHandle(90.0),
                new ZeroCouponBond(3, new Target(), 100.0,
                        today.add(new Period(10, TimeUnit.YEARS)))));
        return helpers;
    }

    @Test
    public void testRequiredGuess() {
        System.out.println(
                "Testing that fitted bond curves require a guess when given an L2 penalty...");

        List<BondHelper> helpers = zeroCouponHelpers();

        Array weights = new Array(new double[0]);
        OptimizationMethod optimizer = null;
        Array l2 = new Array(new double[]{0.25, 0.25, 0.25, 0.25});
        NelsonSiegelFitting fittingMethod =
                new NelsonSiegelFitting(weights, optimizer, l2);

        double accuracy = 1e-10;
        int maxIterations = 10000;
        FittedBondDiscountCurve curve = new FittedBondDiscountCurve(
                0, new Target(), helpers, new Actual365Fixed(),
                fittingMethod, accuracy, maxIterations);

        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class, () -> curve.discount(3.0));
        assertTrue(e.getMessage().contains("L2 penalty requires a guess"),
                e.getMessage());
    }

    @Test
    public void testGuessSize() {
        System.out.println(
                "Testing that fitted bond curves check the guess size when given...");

        List<BondHelper> helpers = zeroCouponHelpers();

        NelsonSiegelFitting fittingMethod = new NelsonSiegelFitting();

        double accuracy = 1e-10;
        int maxIterations = 10000;
        // too few
        Array guess = new Array(new double[]{0.01, 0.0, 0.0});
        FittedBondDiscountCurve curve = new FittedBondDiscountCurve(
                0, new Target(), helpers, new Actual365Fixed(),
                fittingMethod, accuracy, maxIterations, guess);

        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class, () -> curve.discount(3.0));
        assertTrue(e.getMessage().contains("wrong size for guess"),
                e.getMessage());
    }

    /** Official {@code FlatZero} local fitting method. */
    private static class FlatZero
            extends FittedBondDiscountCurve.FittingMethod {

        FlatZero() {
            this(new NoConstraint());
        }

        FlatZero(Constraint constraint) {
            super(true,        // constrainAtZero
                    new Array(new double[0]),     // weights
                    null,
                    new Array(new double[0]),     // l2
                    0.0,                          // minCutoffTime
                    MathUtils.QL_MAX_REAL,        // maxCutoffTime
                    constraint);
        }

        private FlatZero(FlatZero other) {
            super(other);
        }

        @Override
        public FittedBondDiscountCurve.FittingMethod clone() {
            return new FlatZero(this);
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        protected double discountFunction(Array x, double t) {
            double zeroRate = x.get(0);
            return Math.exp(-zeroRate * t);
        }
    }

    @Test
    public void testConstraint() {
        System.out.println(
                "Testing that fitted bond curves respect passed constraint...");

        Date today = Settings.instance.evaluationDate().Date();
        List<BondHelper> helpers = new ArrayList<>(2);
        helpers.add(new BondHelper(makeQuoteHandle(101.0),
                new ZeroCouponBond(3, new Target(), 100.0,
                        today.add(new Period(1, TimeUnit.YEARS)))));
        helpers.add(new BondHelper(makeQuoteHandle(102.0),
                new ZeroCouponBond(3, new Target(), 100.0,
                        today.add(new Period(2, TimeUnit.YEARS)))));

        double accuracy = 1e-10;      // default value
        int maxIterations = 10000;    // default value
        // something positive so that initial value is in feasible region
        Array guess = new Array(new double[]{0.01});

        FlatZero unconstrainedMethod = new FlatZero();
        FittedBondDiscountCurve unconstrainedCurve =
                new FittedBondDiscountCurve(0, new Target(), helpers,
                        new Actual365Fixed(), unconstrainedMethod,
                        accuracy, maxIterations, guess);
        assertTrue(unconstrainedCurve.fitResults().solution().get(0) < 0.0);

        FlatZero positiveMethod = new FlatZero(new PositiveConstraint());
        FittedBondDiscountCurve positiveCurve =
                new FittedBondDiscountCurve(0, new Target(), helpers,
                        new Actual365Fixed(), positiveMethod,
                        accuracy, maxIterations, guess);
        assertTrue(positiveCurve.fitResults().solution().get(0) > 0.0);
    }
}
