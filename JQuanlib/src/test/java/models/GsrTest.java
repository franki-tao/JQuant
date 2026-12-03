package models;

import jquant.CashFlow;
import jquant.Exercise;
import jquant.EuropeanExercise;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.StochasticProcess1D;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.FloatingRateCoupon;
import jquant.cashflows.IborCoupon;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.cashflows.RateAveraging;
import jquant.indexes.Euribor6M;
import jquant.indexes.EuriborSwapIsdaFixA;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Sofr;
import jquant.instruments.MakeVanillaSwap;
import jquant.instruments.NonstandardSwap;
import jquant.instruments.NonstandardSwaption;
import jquant.instruments.OvernightIndexedSwap;
import jquant.instruments.Swap;
import jquant.instruments.Swaption;
import jquant.instruments.VanillaSwap;
import jquant.math.Array;
import jquant.math.distributions.InverseCumulativeNormal;
import jquant.math.randomnumbers.InverseCumulativeRsg;
import jquant.math.randomnumbers.PseudoRandom;
import jquant.math.randomnumbers.SobolRsg;
import jquant.methods.montecarlo.Path;
import jquant.methods.montecarlo.PathGenerator;
import jquant.methods.montecarlo.SamplePath;
import jquant.models.shortrate.onefactormodels.Gsr;
import jquant.models.shortrate.onefactormodels.HullWhite;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.pricingengines.swaption.Gaussian1dJamshidianSwaptionEngine;
import jquant.pricingengines.swaption.Gaussian1dNonstandardSwaptionEngine;
import jquant.pricingengines.swaption.Gaussian1dSwaptionEngine;
import jquant.pricingengines.swaption.JamshidianSwaptionEngine;
import jquant.processes.GsrProcess;
import jquant.processes.HullWhiteForwardProcess;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.ZeroCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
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
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/gsr.cpp} tests (suite
 * {@code GsrTests}), all 14 cases:
 * <ul>
 *   <li>{@link #testGsrProcess()};</li>
 *   <li>{@link #testGsrModel()};</li>
 *   <li>{@link #testGsrProcessWithPathGenerator()};</li>
 *   <li>{@link #testGsrModelQuoteUpdate()};</li>
 *   <li>{@link #testGsrIborSwaptionAgainstMonteCarlo()};</li>
 *   <li>{@link #testGsrSofrSwaptionAgainstMonteCarlo()};</li>
 *   <li>{@link #testGsrSofrPaymentLagSwaptionAgainstMonteCarlo()};</li>
 *   <li>{@link #testGsrSofrObservationLagSwaptionAgainstMonteCarlo()};</li>
 *   <li>{@link #testGsrSofrPaymentAndObservationLagSwaptionAgainstMonteCarlo()};</li>
 *   <li>{@link #testSofrSwaptionObservationConventions()};</li>
 *   <li>{@link #testSofrSwaptionObservationShiftNormalization()};</li>
 *   <li>{@link #testOvernightIndexUnderlyingWithIborCoupons()};</li>
 *   <li>{@link #testSofrSwaptionPaymentLag()};</li>
 *   <li>{@link #testNonstandardCopyOfAmortisingOvernightSwap()}.</li>
 * </ul>
 *
 * <p>Official dates, rates, volatilities, reversions, notionals, schedules,
 * integration-grid sizes, seeds, messages and tolerances are transcribed
 * unchanged. Java mappings are the established JQuant ones: QuantLib
 * {@code DiscountingSwapEngine} is the Java {@link DiscountingSwapEngine} on
 * {@code VanillaSwap}/{@code OvernightIndexedSwap} and
 * {@link DiscountingMultiLegSwapEngine} on {@code NonstandardSwap}/
 * {@code Swap}; {@code InterpolatedZeroCurve<Linear>} is {@link ZeroCurve};
 * {@code Null<Natural>()} is {@code null}; {@code Null<Real>()} is
 * {@code Double.NaN}; {@code std::isfinite} is {@link Double#isFinite}.
 */
public class GsrTest {

    private SavedSettings savedSettings;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
    }

    @AfterEach
    void restoreSettings() {
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    // ------------------------------------------------------------------
    // Helpers from the official anonymous namespace
    // ------------------------------------------------------------------

    /** Pair returned by {@code makeObservationConventionSwaption}. */
    private static final class ObservationConventionSwaption {
        final Swaption swaption;
        final OvernightIndexedSwap swap;

        ObservationConventionSwaption(Swaption swaption,
                                      OvernightIndexedSwap swap) {
            this.swaption = swaption;
            this.swap = swap;
        }
    }

    private static ObservationConventionSwaption
    makeObservationConventionSwaption(
            final Schedule schedule,
            final DayCounter fixedDayCounter,
            final OvernightIndex overnightIndex,
            final Calendar paymentCalendar,
            final Exercise exercise,
            final PricingEngine engine,
            final Integer lookbackDays,
            final int lockoutDays,
            final boolean applyObservationShift) {

        // Official helper's averaging default is RateAveraging::Compound.
        OvernightIndexedSwap swap = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, 0.03, fixedDayCounter,
                overnightIndex, 0.0, 0, BusinessDayConvention.FOLLOWING,
                paymentCalendar, false, RateAveraging.Compound,
                lookbackDays, lockoutDays, applyObservationShift, null);
        Swaption swaption = new Swaption(swap, exercise);
        swaption.setPricingEngine(engine);
        return new ObservationConventionSwaption(swaption, swap);
    }

    private static OvernightIndexedSwap makeObservationShiftedSwap(
            final Date start,
            final Date end,
            final Swap.Type type,
            final Calendar calendar,
            final DayCounter fixedDayCounter,
            final OvernightIndex overnightIndex,
            final double strike,
            final int lookbackDays) {

        Schedule schedule = new Schedule(start, end,
                new Period(3, TimeUnit.MONTHS), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        return new OvernightIndexedSwap(type, 1.0, schedule, strike,
                fixedDayCounter, overnightIndex, 0.0, 0,
                BusinessDayConvention.FOLLOWING, calendar, false,
                RateAveraging.Compound, lookbackDays, 0, true, null);
    }

    /* Independent constant-parameter Hull-White reference. The Monte Carlo
       side does not use Gsr bonds, numeraires or its state process. Here x is
       the zero-mean Ornstein-Uhlenbeck state under the risk-neutral measure. */
    private static double hullWhiteDiscountBond(
            final Handle<YieldTermStructure> curve,
            final double t,
            final double maturity,
            final double x,
            final double reversion,
            final double volatility) {

        final double b = (1.0 - Math.exp(-reversion * (maturity - t))) / reversion;
        final double shift = volatility * volatility
                / (2.0 * reversion * reversion)
                * Math.pow(1.0 - Math.exp(-reversion * t), 2);
        final double variance = volatility * volatility / (4.0 * reversion)
                * (1.0 - Math.exp(-2.0 * reversion * t));
        return curve.currentLink().discount(maturity)
                / curve.currentLink().discount(t)
                * Math.exp(-b * x - b * shift - b * b * variance);
    }

    private static double hullWhiteDiscountBond(
            final Handle<YieldTermStructure> curve,
            final double t,
            final Date maturity,
            final double x,
            final double reversion,
            final double volatility) {
        return hullWhiteDiscountBond(curve, t,
                curve.currentLink().timeFromReference(maturity), x,
                reversion, volatility);
    }

    private static double conditionalFloatingRate(
            final Handle<YieldTermStructure> curve,
            final FloatingRateCoupon coupon,
            final double expiry,
            final double x,
            final double reversion,
            final double volatility) {

        if (coupon instanceof OvernightIndexedCoupon overnightCoupon) {
            List<Date> valueDates = overnightCoupon.valueDates();
            List<Date> interestDates = overnightCoupon.interestDates();
            final DayCounter dayCounter = overnightCoupon.index().dayCounter();
            final double rateAccrualTime =
                    overnightCoupon.applyObservationShift()
                            && overnightCoupon.fixingDays() > 0
                            ? dayCounter.yearFraction(valueDates.get(0),
                            valueDates.get(valueDates.size() - 1))
                            : dayCounter.yearFraction(interestDates.get(0),
                            interestDates.get(interestDates.size() - 1));
            return (hullWhiteDiscountBond(curve, expiry, valueDates.get(0), x,
                    reversion, volatility)
                    / hullWhiteDiscountBond(curve, expiry,
                    valueDates.get(valueDates.size() - 1), x, reversion,
                    volatility) - 1.0) / rateAccrualTime;
        }

        if (!(coupon instanceof IborCoupon iborCoupon))
            throw new IllegalArgumentException("unsupported floating coupon");
        return (hullWhiteDiscountBond(curve, expiry,
                iborCoupon.fixingValueDate(), x, reversion, volatility)
                / hullWhiteDiscountBond(curve, expiry,
                iborCoupon.fixingMaturityDate(), x, reversion, volatility) - 1.0)
                / iborCoupon.spanningTimeIndexMaturity();
    }

    private static double discountedEuropeanSwaptionPayoff(
            final Handle<YieldTermStructure> discountCurve,
            final jquant.instruments.FixedVsFloatingSwap swap,
            final Date expiry,
            final double expiryTime,
            final double x,
            final double pathDiscount,
            final double reversion,
            final double volatility) {

        double fixedLegNpv = 0.0;
        for (CashFlow cashflow : swap.fixedLeg()) {
            if (!(cashflow instanceof FixedRateCoupon coupon))
                throw new IllegalArgumentException("unsupported fixed cashflow");
            if (TimeUtils.less(coupon.accrualStartDate(), expiry))
                throw new IllegalArgumentException(
                        "fixed coupon starts before exercise");
            fixedLegNpv += coupon.amount() * hullWhiteDiscountBond(
                    discountCurve, expiryTime, coupon.date(), x, reversion,
                    volatility);
        }

        final Handle<YieldTermStructure> forwardingCurve =
                swap.iborIndex().forwardingTermStructure();
        double floatingLegNpv = 0.0;
        for (CashFlow cashflow : swap.floatingLeg()) {
            if (!(cashflow instanceof FloatingRateCoupon coupon))
                throw new IllegalArgumentException("unsupported floating cashflow");
            if (TimeUtils.less(coupon.accrualStartDate(), expiry))
                throw new IllegalArgumentException(
                        "floating coupon starts before exercise");
            final double rate = conditionalFloatingRate(forwardingCurve, coupon,
                    expiryTime, x, reversion, volatility);
            // A delayed coupon is projected at exercise and discounted from
            // its actual payment date, consistently with the GSR engine. This
            // deliberately excludes post-exercise payment-delay convexity.
            final double amount = coupon.nominal() * coupon.accrualPeriod()
                    * (coupon.gearing() * rate + coupon.spread());
            floatingLegNpv += amount * hullWhiteDiscountBond(discountCurve,
                    expiryTime, coupon.date(), x, reversion, volatility);
        }

        final double payerNpv = floatingLegNpv - fixedLegNpv;
        final double exerciseValue =
                swap.swapType() == Swap.Type.Payer ? payerNpv : -payerNpv;
        return pathDiscount * Math.max(exerciseValue, 0.0);
    }

    private static double hullWhiteMonteCarloEuropeanSwaption(
            final Handle<YieldTermStructure> curve,
            final double reversion,
            final double volatility,
            final jquant.instruments.FixedVsFloatingSwap swap,
            final Date expiry,
            final int samplePairs) {

        final double expiryTime = curve.currentLink().timeFromReference(expiry);
        // x_T and the integral of x over [0,T] are sampled jointly from their
        // exact Gaussian distribution, avoiding a time-discretisation error in
        // both the state and the path discount factor.
        final double varianceX = volatility * volatility
                / (2.0 * reversion) * (1.0 - Math.exp(-2.0 * reversion * expiryTime));
        final double varianceIntegral = volatility * volatility
                / (reversion * reversion)
                * (expiryTime
                - 2.0 * (1.0 - Math.exp(-reversion * expiryTime)) / reversion
                + (1.0 - Math.exp(-2.0 * reversion * expiryTime))
                / (2.0 * reversion));
        final double covariance = volatility * volatility
                / (2.0 * reversion * reversion)
                * Math.pow(1.0 - Math.exp(-reversion * expiryTime), 2);
        final double stdDevX = Math.sqrt(varianceX);
        final double integralLoading = covariance / stdDevX;
        final double residualStdDev = Math.sqrt(
                varianceIntegral - integralLoading * integralLoading);

        SobolRsg sobol = new SobolRsg(2, 42,
                SobolRsg.DirectionIntegers.JoeKuoD7, true);
        final InverseCumulativeNormal inverseNormal = new InverseCumulativeNormal();
        double sum = 0.0;
        for (int i = 0; i < samplePairs; ++i) {
            List<Double> sequence = sobol.nextSequence().value;
            final double z1 = inverseNormal.value(sequence.get(0));
            final double z2 = inverseNormal.value(sequence.get(1));
            final double x = stdDevX * z1;
            final double integral = integralLoading * z1 + residualStdDev * z2;
            final double pathDiscount = curve.currentLink().discount(expiryTime)
                    * Math.exp(-integral - 0.5 * varianceIntegral);
            sum += discountedEuropeanSwaptionPayoff(curve, swap, expiry,
                    expiryTime, x, pathDiscount, reversion, volatility);
            sum += discountedEuropeanSwaptionPayoff(curve, swap, expiry,
                    expiryTime, -x,
                    curve.currentLink().discount(expiryTime)
                            * Math.exp(integral - 0.5 * varianceIntegral),
                    reversion, volatility);
        }
        return sum / (2.0 * samplePairs);
    }

    private static Handle<YieldTermStructure> gsrMonteCarloCurve(
            final Date today) {
        final DayCounter dc = new Actual365Fixed();
        List<Date> dates = new ArrayList<>();
        List<Double> rates = new ArrayList<>();
        dates.add(today);
        rates.add(0.02);
        for (int i = 1; i <= 15; ++i) {
            dates.add(today.add(new Period(i, TimeUnit.YEARS)));
            rates.add(0.02 + 0.015 * (1.0 - Math.exp(-i / 4.0)));
        }
        return new Handle<>(new ZeroCurve(dates, rates, dc), true);
    }

    private static Gsr gsrMonteCarloModel(
            final Handle<YieldTermStructure> curve,
            final double reversion,
            final double volatility) {
        return new Gsr(curve, new ArrayList<>(), List.of(volatility),
                reversion, 12.0);
    }

    private static void checkGsrIborSwaptionAgainstMonteCarlo() {
        final Date today = new Date(30, Month.JUNE, 2025);
        Settings.instance.evaluationDate().equal(today);
        final double reversion = 0.03;
        final double volatility = 0.009;
        final Calendar calendar = new Target();
        final Handle<YieldTermStructure> curve = gsrMonteCarloCurve(today);
        final IborIndex index = new Euribor6M(curve);
        final Date expiry = calendar.adjust(
                today.add(new Period(2, TimeUnit.YEARS)));
        final Date start = calendar.advance(expiry, 2, TimeUnit.DAYS);
        final Date end = calendar.advance(start, 5, TimeUnit.YEARS);
        final Schedule fixedSchedule = new Schedule(start, end,
                new Period(1, TimeUnit.YEARS), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        final Schedule floatingSchedule = new Schedule(start, end,
                new Period(6, TimeUnit.MONTHS), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        final DiscountingSwapEngine discounting =
                new DiscountingSwapEngine(curve);
        VanillaSwap probe = new VanillaSwap(VanillaSwap.Type.Payer, 1.0,
                fixedSchedule, 0.0,
                new Thirty360(Thirty360.Convention.BondBasis),
                floatingSchedule, index, 0.0, new Actual360());
        probe.setPricingEngine(discounting);
        VanillaSwap swap = new VanillaSwap(VanillaSwap.Type.Payer, 1.0,
                fixedSchedule, probe.fairRate(),
                new Thirty360(Thirty360.Convention.BondBasis),
                floatingSchedule, index, 0.0, new Actual360());
        final Gsr model = gsrMonteCarloModel(curve, reversion, volatility);
        Swaption swaption = new Swaption(swap,
                new EuropeanExercise(expiry));
        swaption.setPricingEngine(
                new Gaussian1dSwaptionEngine(model, 128, 8.0));

        final double calculated = swaption.NPV();
        final double expected = hullWhiteMonteCarloEuropeanSwaption(
                curve, reversion, volatility, swap, expiry, 65536);
        assertTrue(Math.abs(calculated - expected) < 2.0e-6,
                "GSR Ibor swaption price " + calculated
                        + " differs from Monte Carlo " + expected);
    }

    private static void checkGsrSofrSwaptionAgainstMonteCarlo(
            final int paymentLag,
            final Integer lookbackDays,
            final boolean applyObservationShift) {

        final Date today = new Date(30, Month.JUNE, 2025);
        Settings.instance.evaluationDate().equal(today);
        final double reversion = 0.03;
        final double volatility = 0.009;
        final Handle<YieldTermStructure> curve = gsrMonteCarloCurve(today);
        final Sofr sofr = new Sofr(curve);
        final Calendar calendar = sofr.fixingCalendar();
        final Date expiry = calendar.adjust(
                today.add(new Period(2, TimeUnit.YEARS)));
        final Date start = calendar.advance(expiry, 10, TimeUnit.DAYS);
        final Date end = calendar.advance(start, 5, TimeUnit.YEARS);
        final Schedule schedule = new Schedule(start, end,
                new Period(1, TimeUnit.YEARS), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        final DiscountingSwapEngine discounting =
                new DiscountingSwapEngine(curve);
        OvernightIndexedSwap probe = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, 0.0, new Actual360(), sofr,
                0.0, paymentLag, BusinessDayConvention.FOLLOWING, calendar,
                false, RateAveraging.Compound, lookbackDays, 0,
                applyObservationShift, null);
        probe.setPricingEngine(discounting);
        OvernightIndexedSwap swap = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, probe.fairRate(),
                new Actual360(), sofr, 0.0, paymentLag,
                BusinessDayConvention.FOLLOWING, calendar, false,
                RateAveraging.Compound, lookbackDays, 0,
                applyObservationShift, null);
        if (!(swap.overnightLeg().get(0) instanceof OvernightIndexedCoupon firstCoupon))
            throw new IllegalArgumentException("expected overnight coupon");
        if (!TimeUtils.greater(firstCoupon.valueDates().get(0), expiry))
            throw new IllegalArgumentException(
                    "observation period must start after exercise");
        final Date expectedRateStart = lookbackDays == null
                ? firstCoupon.accrualStartDate()
                : calendar.advance(firstCoupon.accrualStartDate(),
                -lookbackDays, TimeUnit.DAYS);
        final Date expectedPaymentDate = calendar.advance(
                firstCoupon.accrualEndDate(), paymentLag, TimeUnit.DAYS,
                BusinessDayConvention.FOLLOWING);
        assertTrue(TimeUtils.equals(firstCoupon.valueDates().get(0),
                        expectedRateStart),
                "first value date " + firstCoupon.valueDates().get(0)
                        + " != expected rate start " + expectedRateStart);
        assertTrue(TimeUtils.equals(firstCoupon.date(), expectedPaymentDate),
                "first payment date " + firstCoupon.date()
                        + " != expected " + expectedPaymentDate);
        final Gsr model = gsrMonteCarloModel(curve, reversion, volatility);
        Swaption swaption = new Swaption(swap,
                new EuropeanExercise(expiry));
        swaption.setPricingEngine(
                new Gaussian1dSwaptionEngine(model, 128, 8.0));

        final double calculated = swaption.NPV();
        final double expected = hullWhiteMonteCarloEuropeanSwaption(
                curve, reversion, volatility, swap, expiry, 65536);
        assertTrue(Math.abs(calculated - expected) < 2.0e-6,
                "GSR SOFR swaption price " + calculated
                        + " differs from Monte Carlo " + expected
                        + " (payment lag " + paymentLag + ", lookback "
                        + lookbackDays + ", observation shift "
                        + applyObservationShift + ")");
    }

    /** Boost/QL {@code QL_CHECK_CLOSE}: the tolerance is a percentage. */
    private static void checkClosePercentage(final double calculated,
                                             final double expected,
                                             final double tolerancePercent) {
        assertTrue(Math.abs(calculated - expected)
                        <= Math.abs(expected) * tolerancePercent / 100.0,
                "calculated " + calculated + " and expected " + expected
                        + " differ by more than " + tolerancePercent + "%");
    }

    // ------------------------------------------------------------------
    // Official tests
    // ------------------------------------------------------------------

    @Test
    void testGsrProcess() {
        System.out.println("Testing GSR process...");

        Date refDate = Settings.instance.evaluationDate().Date();

        // constant reversion, constant volatility, test conditional expectation
        // and variance against existing HullWhiteForwardProcess
        // technically we test two representations of the same constant
        // reversion and volatility structure, namely with and without step
        // dates

        final double tol = 1E-8;

        final double reversion = 0.01;
        final double modelvol = 0.01;

        Handle<YieldTermStructure> yts0 = new Handle<>(
                new FlatForward(0, new Target(), 0.00,
                        new Actual365Fixed()), true);

        List<Date> stepDates0 = new ArrayList<>();
        List<Double> vols0 = List.of(modelvol);
        List<Double> reversions0 = List.of(reversion);

        List<Date> stepDates1 = new ArrayList<>();
        for (int i = 1; i < 60; i++)
            stepDates1.add(refDate.add(new Period(i * 6, TimeUnit.MONTHS)));
        List<Double> vols1 = new ArrayList<>(
                Collections.nCopies(stepDates1.size() + 1, modelvol));
        List<Double> reversions1 = new ArrayList<>(
                Collections.nCopies(stepDates1.size() + 1, reversion));

        double T = 10.0;
        do {

            Gsr model = new Gsr(yts0, stepDates0, vols0, reversions0, T);
            StochasticProcess1D gsrProcess = model.stateProcess();
            Gsr model2 = new Gsr(yts0, stepDates1, vols1, reversions1, T);
            StochasticProcess1D gsrProcess2 = model2.stateProcess();

            HullWhiteForwardProcess hwProcess =
                    new HullWhiteForwardProcess(yts0, reversion, modelvol);
            hwProcess.setForwardMeasureTime(T);

            double t = 0.5;
            do {
                double w = 0.0;
                do {
                    double xw = -0.1;
                    do {
                        double hwVal = hwProcess.expectation(w, xw, t - w);
                        double gsrVal = gsrProcess.expectation(w, xw, t - w);
                        double gsr2Val = gsrProcess2.expectation(w, xw, t - w);
                        assertEquals(hwVal, gsrVal, tol,
                                "Expectation E^{T=" + T + "}(x(" + t
                                        + ") | x(" + w + ") = " + xw
                                        + ") is different in HullWhiteProcess("
                                        + hwVal + ") and GsrProcess ("
                                        + gsrVal + ")");
                        assertEquals(hwVal, gsr2Val, tol,
                                "Expectation E^{T=" + T + "}(x(" + t
                                        + ") | x(" + w + ") = " + xw
                                        + ") is different in HullWhiteProcess("
                                        + hwVal + ") and GsrProcess2 ("
                                        + gsr2Val + ")");

                        hwVal = hwProcess.variance(w, xw, t - w);
                        gsrVal = gsrProcess.variance(w, xw, t - w);
                        gsr2Val = gsrProcess2.variance(w, xw, t - w);
                        assertEquals(hwVal, gsrVal, tol,
                                "Variance V((x(" + t + ") | x(" + w + ") = "
                                        + xw + " is different in "
                                        + "HullWhiteProcess(" + hwVal
                                        + ") and GsrProcess (" + gsrVal + ")");
                        assertEquals(hwVal, gsr2Val, tol,
                                "Variance V((x(" + t + ") | x(" + w + ") = "
                                        + xw + " is different in "
                                        + "HullWhiteProcess(" + hwVal
                                        + ") and GsrProcess2 (" + gsr2Val
                                        + ")");
                        xw += 0.01;
                    } while (xw <= 0.1);
                    w += t / 5.0;
                } while (w <= t - 0.1);
                t += T / 20.0;
            } while (t <= T - 0.1);
            T += 10.0;
        } while (T <= 30.0);

        // time dependent reversion and volatility (test cases to be added)

        Array times = new Array(2);
        Array vols = new Array(3);
        Array reversions = new Array(3);

        times.set(0, 1.0);
        times.set(1, 2.0);
        vols.set(0, 0.2);
        vols.set(1, 0.3);
        vols.set(2, 0.4);
        reversions.set(0, 0.50);
        reversions.set(1, 0.80);
        reversions.set(2, 1.30);

        GsrProcess p = new GsrProcess(times, vols, reversions);
        p.setForwardMeasureTime(10.0);

        // add more test cases here ...
    }

    @Test
    void testGsrModel() {
        System.out.println("Testing GSR model...");

        Date refDate = Settings.instance.evaluationDate().Date();

        final double modelvol = 0.01;
        final double reversion = 0.01;

        List<Date> stepDates = new ArrayList<>(); // no step dates
        List<Double> vols = List.of(modelvol);
        List<Double> reversions = List.of(reversion);

        // artificial step dates (should yield the same result)
        List<Date> stepDates1 = new ArrayList<>();
        for (int i = 1; i < 60; i++)
            stepDates1.add(refDate.add(new Period(i * 6, TimeUnit.MONTHS)));
        List<Double> vols1 = new ArrayList<>(
                Collections.nCopies(stepDates1.size() + 1, modelvol));
        List<Double> reversions1 = new ArrayList<>(
                Collections.nCopies(stepDates1.size() + 1, reversion));

        Handle<YieldTermStructure> yts = new Handle<>(
                new FlatForward(0, new Target(), 0.03,
                        new Actual365Fixed()), true);
        Gsr model = new Gsr(yts, stepDates, vols, reversions, 50.0);
        Gsr model2 = new Gsr(yts, stepDates1, vols1, reversions1, 50.0);
        HullWhite hw = new HullWhite(yts, reversion, modelvol);

        // test zerobond prices against existing HullWhite model
        // technically we test two representations of the same constant
        // reversion and volatility structure, namely with and without step
        // dates

        final double tol0 = 1E-8;

        double w = 0.1;
        do {
            double t = w + 0.1;
            do {
                double xw = -0.10;
                do {
                    double yw =
                            (xw - model.stateProcess().expectation(0.0, 0.0, w))
                                    / model.stateProcess().stdDeviation(0.0, 0.0, w);
                    double rw = xw + 0.03; // instantaneous forward is 0.03
                    double gsrVal = model.zerobond(t, w, yw);
                    double gsr2Val = model2.zerobond(t, w, yw);
                    double hwVal = hw.discountBond(w, t, rw);
                    assertEquals(hwVal, gsrVal, tol0,
                            "Zerobond P(" + w + "," + t + " | x=" + xw
                                    + " / y=" + yw
                                    + ") is different in HullWhite ("
                                    + hwVal + ") and Gsr (" + gsrVal + ")");
                    assertEquals(hwVal, gsr2Val, tol0,
                            "Zerobond P(" + w + "," + t + " | x=" + xw
                                    + " / y=" + yw
                                    + ") is different in HullWhite ("
                                    + hwVal + ") and Gsr2 (" + gsr2Val + ")");
                    xw += 0.01;
                } while (xw <= 0.10);
                t += 2.5;
            } while (t <= 50.0);
            w += 5.0;
        } while (w <= 50.0);

        // test standard, nonstandard and jamshidian engine against existing
        // Hull White Jamshidian engine

        Date expiry = new Target().advance(refDate, 5, TimeUnit.YEARS);
        Period tenor = new Period(10, TimeUnit.YEARS);
        EuriborSwapIsdaFixA swpIdx = new EuriborSwapIsdaFixA(tenor, yts);
        double forward = swpIdx.fixing(expiry, false);

        VanillaSwap underlyingFixed = new MakeVanillaSwap(
                new Period(10, TimeUnit.YEARS), swpIdx.iborIndex())
                .withFixedRate(forward)
                .withEffectiveDate(swpIdx.valueDate(expiry))
                .withFixedLegCalendar(swpIdx.fixingCalendar())
                .withFixedLegDayCount(swpIdx.dayCounter())
                .withFixedLegTenor(swpIdx.fixedLegTenor())
                .withFixedLegConvention(swpIdx.fixedLegConvention())
                .withFixedLegTerminationDateConvention(
                        swpIdx.fixedLegConvention())
                .makeSwap();
        Exercise exercise = new EuropeanExercise(expiry);
        Swaption stdswaption = new Swaption(underlyingFixed, exercise);
        NonstandardSwaption nonstdswaption =
                new NonstandardSwaption(stdswaption);

        stdswaption.setPricingEngine(
                new JamshidianSwaptionEngine(hw, yts));
        double HwJamNpv = stdswaption.NPV();

        nonstdswaption.setPricingEngine(
                new Gaussian1dNonstandardSwaptionEngine(model, 64, 7.0,
                        true, false));
        stdswaption.setPricingEngine(
                new Gaussian1dSwaptionEngine(model, 64, 7.0, true, false));
        double GsrNonStdNpv = nonstdswaption.NPV();
        double GsrStdNpv = stdswaption.NPV();
        stdswaption.setPricingEngine(
                new Gaussian1dJamshidianSwaptionEngine(model));
        double GsrJamNpv = stdswaption.NPV();

        assertTrue(Math.abs(HwJamNpv - GsrNonStdNpv) <= 0.00005,
                "Jamshidian HW NPV (" + HwJamNpv
                        + ") deviates from Gaussian1dNonstandardSwaptionEngine"
                        + " NPV (" + GsrNonStdNpv + ")");
        assertTrue(Math.abs(HwJamNpv - GsrStdNpv) <= 0.00005,
                "Jamshidian HW NPV (" + HwJamNpv
                        + ") deviates from Gaussian1dSwaptionEngine NPV ("
                        + GsrStdNpv + ")");
        assertTrue(Math.abs(HwJamNpv - GsrJamNpv) <= 0.00005,
                "Jamshidian HW NPV (" + HwJamNpv
                        + ") deviates from Gaussian1dJamshidianEngine NPV ("
                        + GsrJamNpv + ")");
    }

    @Test
    void testGsrProcessWithPathGenerator() {
        System.out.println("Testing GSR process path generation...");

        // This test verifies that GsrProcess works correctly with
        // PathGenerator. Previously, GsrProcessCore stored references to the
        // input arrays instead of copies, which caused crashes when temporary
        // arrays were passed (common in language bindings like Python/SWIG).

        int timeSteps = 4;
        double length = 2.0;

        // Create GsrProcess with temporary Array objects.
        GsrProcess process = new GsrProcess(
                new Array(1, 1.0),      // times (temporary)
                new Array(2, 0.005),    // vols (temporary)
                new Array(1, 0.03));    // reversions (temporary)

        InverseCumulativeRsg rsg =
                PseudoRandom.make_sequence_generator(timeSteps, 42);
        PathGenerator generator =
                new PathGenerator(process, length, timeSteps, rsg, false);

        // Generate paths - this would crash before the fix due to dangling
        // references.
        SamplePath sample = generator.next();
        Path path = sample.value;

        // Verify the path has the expected structure.
        assertEquals(timeSteps + 1, path.length());
        assertEquals(0.0, path.front(), 0.0); // x0 is always 0 for GsrProcess

        // Verify path values are finite (not NaN or Inf).
        for (int i = 0; i < path.length(); ++i)
            assertTrue(Double.isFinite(path.get(i)),
                    "Path value at index " + i + " is not finite: "
                            + path.get(i));

        // Generate a few more paths to ensure stability.
        for (int n = 0; n < 10; ++n) {
            SamplePath s = generator.next();
            for (int i = 0; i < s.value.length(); ++i)
                assertTrue(Double.isFinite(s.value.get(i)),
                        "Path " + n + " value at index " + i
                                + " is not finite: " + s.value.get(i));
        }
    }

    @Test
    void testGsrModelQuoteUpdate() {
        System.out.println("Testing GSR model when updating quotes...");

        Date refDate = Settings.instance.evaluationDate().Date();

        final double modelvol = 0.01;
        final double reversion = 0.01;

        List<Date> stepDates = new ArrayList<>();
        List<Double> vols = List.of(modelvol);
        List<Double> reversions = List.of(reversion);

        SimpleQuote rate = new SimpleQuote(0.03);

        Handle<YieldTermStructure> yts = new Handle<>(
                new FlatForward(0, new Target(), new Handle<>(rate, true),
                        new Actual365Fixed()), true);
        Gsr model = new Gsr(yts, stepDates, vols, reversions, 50.0);
        HullWhite hw = new HullWhite(yts, reversion, modelvol);

        Date expiry = new Target().advance(refDate, 5, TimeUnit.YEARS);
        Period tenor = new Period(10, TimeUnit.YEARS);
        EuriborSwapIsdaFixA swpIdx = new EuriborSwapIsdaFixA(tenor, yts);
        double forward = swpIdx.fixing(expiry, false);

        VanillaSwap underlyingFixed = new MakeVanillaSwap(
                new Period(10, TimeUnit.YEARS), swpIdx.iborIndex())
                .withFixedRate(forward)
                .withEffectiveDate(swpIdx.valueDate(expiry))
                .withFixedLegCalendar(swpIdx.fixingCalendar())
                .withFixedLegDayCount(swpIdx.dayCounter())
                .withFixedLegTenor(swpIdx.fixedLegTenor())
                .withFixedLegConvention(swpIdx.fixedLegConvention())
                .withFixedLegTerminationDateConvention(
                        swpIdx.fixedLegConvention())
                .makeSwap();
        Exercise exercise = new EuropeanExercise(expiry);
        Swaption stdswaption = new Swaption(underlyingFixed, exercise);

        stdswaption.setPricingEngine(
                new Gaussian1dSwaptionEngine(model, 64, 7.0, true, false));

        // Official mutates the quote without restoring it; the Java test
        // restores it in a finally block so the following test cases see the
        // original market data.
        try {
            assertDoesNotThrow(stdswaption::NPV);
            double before = stdswaption.NPV();

            assertDoesNotThrow(() -> rate.setValue(0.04));

            double after = stdswaption.NPV();
            assertTrue(Math.abs(before - after) > 0.01,
                    "swaption NPV did not change after quote update: before "
                            + before + ", after " + after);
        } finally {
            rate.setValue(0.03);
        }
    }

    @Test
    void testGsrIborSwaptionAgainstMonteCarlo() {
        System.out.println(
                "Testing GSR Ibor swaption against Monte Carlo...");
        checkGsrIborSwaptionAgainstMonteCarlo();
    }

    @Test
    void testGsrSofrSwaptionAgainstMonteCarlo() {
        System.out.println(
                "Testing GSR SOFR swaption against Monte Carlo...");
        checkGsrSofrSwaptionAgainstMonteCarlo(0, null, false);
    }

    @Test
    void testGsrSofrPaymentLagSwaptionAgainstMonteCarlo() {
        System.out.println(
                "Testing GSR payment-lagged SOFR swaption against Monte Carlo...");
        checkGsrSofrSwaptionAgainstMonteCarlo(2, null, false);
    }

    @Test
    void testGsrSofrObservationLagSwaptionAgainstMonteCarlo() {
        System.out.println(
                "Testing GSR observation-lagged SOFR swaption against Monte Carlo...");
        checkGsrSofrSwaptionAgainstMonteCarlo(0, 5, true);
    }

    @Test
    void testGsrSofrPaymentAndObservationLagSwaptionAgainstMonteCarlo() {
        System.out.println("Testing GSR payment- and observation-lagged SOFR "
                + "swaption against Monte Carlo...");
        checkGsrSofrSwaptionAgainstMonteCarlo(2, 5, true);
    }

    @Test
    void testSofrSwaptionObservationConventions() {
        System.out.println(
                "Testing Gaussian1d telescoping with SOFR observation conventions...");

        Date today = new Date(30, Month.JUNE, 2025);
        Settings.instance.evaluationDate().equal(today);
        DayCounter dc = new Actual365Fixed();

        List<Date> curveDates = new ArrayList<>();
        List<Double> zeroRates = new ArrayList<>();
        curveDates.add(today);
        zeroRates.add(0.02);
        for (int i = 1; i <= 12; ++i) {
            curveDates.add(today.add(new Period(i, TimeUnit.YEARS)));
            zeroRates.add(0.02 + 0.015 * (1.0 - Math.exp(-i / 3.0)));
        }
        Handle<YieldTermStructure> curve = new Handle<>(
                new ZeroCurve(curveDates, zeroRates, dc), true);

        Sofr sofr = new Sofr(curve);
        Calendar calendar = sofr.fixingCalendar();
        Gsr gsr = new Gsr(curve, new ArrayList<>(), List.of(0.008), 0.03,
                12.0);
        Gaussian1dSwaptionEngine engine =
                new Gaussian1dSwaptionEngine(gsr, 128, 8.0);

        // The exercise date sits two business days before the accrual start,
        // as it does for a real SOFR swaption, so a lookback puts the coupon's
        // first value date on or before the exercise date.
        for (int gapDays : new int[]{2, 5}) {

            Date expiry = calendar.adjust(
                    today.add(new Period(2, TimeUnit.YEARS)));
            Date start = calendar.advance(expiry, gapDays, TimeUnit.DAYS);
            Date end = calendar.advance(start, 5, TimeUnit.YEARS);
            Schedule schedule = new Schedule(start, end,
                    new Period(1, TimeUnit.YEARS), calendar,
                    BusinessDayConvention.MODIFIED_FOLLOWING,
                    BusinessDayConvention.MODIFIED_FOLLOWING,
                    DateGenerationRule.FORWARD, false, new Date(), new Date());
            Exercise exercise = new EuropeanExercise(expiry);

            // Plain compounding and lookback-with-observation-shift both
            // telescope exactly, so both must price.
            ObservationConventionSwaption plain =
                    makeObservationConventionSwaption(schedule, dc, sofr,
                            calendar, exercise, engine, null, 0, false);
            ObservationConventionSwaption shifted =
                    makeObservationConventionSwaption(schedule, dc, sofr,
                            calendar, exercise, engine, 5, 0, true);

            if (!(shifted.swap.overnightLeg().get(0)
                    instanceof OvernightIndexedCoupon shiftedCoupon))
                throw new IllegalArgumentException("expected overnight coupon");
            assertTrue(TimeUtils.less(shiftedCoupon.valueDates().get(0),
                            shiftedCoupon.accrualStartDate()),
                    "first value date " + shiftedCoupon.valueDates().get(0)
                            + " is not before accrual start "
                            + shiftedCoupon.accrualStartDate());
            // the lookback is what this test is about: it must reach back past
            // the exercise date, which is the case the projection has to
            // handle
            assertTrue(TimeUtils.leq(shiftedCoupon.valueDates().get(0),
                    expiry), "first value date "
                    + shiftedCoupon.valueDates().get(0)
                    + " is after expiry " + expiry);

            double plainValue = plain.swaption.NPV();
            double shiftedValue = shifted.swaption.NPV();
            assertTrue(plainValue > 0.0, "plain value " + plainValue
                    + " is not positive");
            assertTrue(shiftedValue > 0.0, "shifted value " + shiftedValue
                    + " is not positive");
            // the lookback moves the underlying forward, so the prices must
            // differ
            assertTrue(Math.abs(shiftedValue - plainValue) > 1.0e-8,
                    "shifted value " + shiftedValue
                            + " equals plain value " + plainValue);

            // Lookback without observation shift and lockout do not telescope
            // exactly; they are approximated by the same endpoint ratio rather
            // than raising, so the engine must still return a finite, positive
            // value.
            List<Double> values = List.of(
                    makeObservationConventionSwaption(schedule, dc, sofr,
                            calendar, exercise, engine, 5, 0, false)
                            .swaption.NPV(),
                    makeObservationConventionSwaption(schedule, dc, sofr,
                            calendar, exercise, engine, 5, 2, true)
                            .swaption.NPV());
            for (double v : values) {
                assertTrue(Double.isFinite(v), "value " + v + " is not finite");
                assertTrue(v > 0.0, "value " + v + " is not positive");
            }
        }
    }

    @Test
    void testSofrSwaptionObservationShiftNormalization() {
        System.out.println(
                "Testing Gaussian1d observation-shift accrual normalization...");

        // Under an observation shift the coupon divides its compounded factor
        // by the year fraction over the shifted value dates, while its amount
        // multiplies by the contractual accrual period. The engine must keep
        // that accrualPeriod/tau adjustment, otherwise the swaption underlying
        // drifts from the forward swap on periods whose shifted interval has a
        // different calendar length. Put-call parity ties the engine underlying
        // to the DiscountingSwapEngine value.

        Date today = new Date(30, Month.JUNE, 2025);
        Settings.instance.evaluationDate().equal(today);
        DayCounter dc = new Actual360();

        List<Date> curveDates = new ArrayList<>();
        List<Double> zeroRates = new ArrayList<>();
        curveDates.add(today);
        zeroRates.add(0.02);
        for (int i = 1; i <= 12; ++i) {
            curveDates.add(today.add(new Period(i, TimeUnit.YEARS)));
            zeroRates.add(0.02 + 0.015 * (1.0 - Math.exp(-i / 3.0)));
        }
        Handle<YieldTermStructure> curve = new Handle<>(
                new ZeroCurve(curveDates, zeroRates, dc), true);

        Sofr sofr = new Sofr(curve);
        Calendar calendar = sofr.fixingCalendar();
        Gsr gsr = new Gsr(curve, new ArrayList<>(), List.of(0.008), 0.03,
                12.0);
        Gaussian1dSwaptionEngine engine =
                new Gaussian1dSwaptionEngine(gsr, 128, 8.0);
        DiscountingSwapEngine discounting = new DiscountingSwapEngine(curve);

        final double strike = 0.03;
        final int lookback = 5;
        // Use a single 3M period whose observation-shift window is
        // holiday-asymmetric (tau != accrualPeriod), so the normalization error
        // does not cancel across coupons. Place the exercise a few weeks before
        // the accrual start so the first value date stays after expiry (no
        // pre-expiry stub in the check).
        Date expiry = null;
        Date start = null;
        Date end = null;
        OvernightIndexedCoupon coupon = null;
        double bugMagnitude = 0.0;
        for (int wk = 26; wk < 130 && coupon == null; ++wk) {
            Date s = calendar.advance(today, wk, TimeUnit.WEEKS);
            Date e = calendar.advance(s, new Period(3, TimeUnit.MONTHS));
            Date ex = calendar.advance(s, -3, TimeUnit.WEEKS);
            if (!(makeObservationShiftedSwap(s, e, Swap.Type.Payer, calendar,
                    dc, sofr, strike, lookback).overnightLeg().get(0)
                    instanceof OvernightIndexedCoupon c))
                throw new IllegalArgumentException("expected overnight coupon");
            double ap = c.accrualPeriod();
            double tau = dc.yearFraction(c.valueDates().get(0),
                    c.valueDates().get(c.valueDates().size() - 1));
            if (Math.abs(ap - tau) > 1.0e-3
                    && TimeUtils.greater(c.valueDates().get(0), ex)) {
                double cfm1 = curve.currentLink().discount(
                        c.valueDates().get(0))
                        / curve.currentLink().discount(
                        c.valueDates().get(c.valueDates().size() - 1)) - 1.0;
                bugMagnitude = Math.abs(cfm1 * (1.0 - ap / tau)
                        * curve.currentLink().discount(c.date()));
                expiry = ex;
                start = s;
                end = e;
                coupon = c;
            }
        }
        assertNotNull(coupon, "no suitable observation-shifted period found");
        // the chosen period must actually exercise the bug, else the test is
        // vacuous
        assertTrue(bugMagnitude > 5.0e-5,
                "chosen period does not exercise the bug (bug magnitude "
                        + bugMagnitude + ")");

        Exercise exercise = new EuropeanExercise(expiry);
        OvernightIndexedSwap forwardSwap = makeObservationShiftedSwap(start,
                end, Swap.Type.Payer, calendar, dc, sofr, strike, lookback);
        forwardSwap.setPricingEngine(discounting);
        final double reference = forwardSwap.NPV();

        Swaption payer = new Swaption(makeObservationShiftedSwap(start, end,
                Swap.Type.Payer, calendar, dc, sofr, strike, lookback),
                exercise);
        Swaption receiver = new Swaption(makeObservationShiftedSwap(start, end,
                Swap.Type.Receiver, calendar, dc, sofr, strike, lookback),
                exercise);
        payer.setPricingEngine(engine);
        receiver.setPricingEngine(engine);

        // put-call parity: payer - receiver = value of the forward payer swap;
        // the old normalization missed this by ~bugMagnitude, so require a
        // tight match
        final double parity = payer.NPV() - receiver.NPV();
        assertTrue(Math.abs(parity - reference) < 1.0e-5,
                "Gaussian1d observation-shifted underlying (" + parity
                        + ") does not match the DiscountingSwapEngine forward"
                        + " swap (" + reference + "), diff "
                        + (parity - reference) + " (bug magnitude "
                        + bugMagnitude + ")");
    }

    @Test
    void testOvernightIndexUnderlyingWithIborCoupons() {
        System.out.println("Testing Gaussian1dSwaptionEngine with a "
                + "VanillaSwap built on an overnight index...");

        // A VanillaSwap always builds an IborLeg, so an overnight index yields
        // IborCoupons rather than OvernightIndexedCoupons. The engine must
        // project each coupon from its single fixing instead of compounding
        // over the whole schedule period.

        Date today = new Date(30, Month.JUNE, 2025);
        Settings.instance.evaluationDate().equal(today);
        DayCounter dc = new Actual365Fixed();
        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(today, 0.03, dc), true);

        Sofr sofr = new Sofr(curve);
        Calendar calendar = sofr.fixingCalendar();
        Date expiry = calendar.adjust(
                today.add(new Period(2, TimeUnit.YEARS)));
        Date start = calendar.advance(expiry, 2, TimeUnit.DAYS);
        Date end = calendar.advance(start, 5, TimeUnit.YEARS);
        Schedule schedule = new Schedule(start, end,
                new Period(1, TimeUnit.YEARS), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        Gsr gsr = new Gsr(curve, new ArrayList<>(), List.of(0.008), 0.03,
                12.0);
        VanillaSwap payerSwap = new VanillaSwap(VanillaSwap.Type.Payer, 1.0,
                schedule, 0.03, dc, schedule, sofr, 0.0, dc);
        assertFalse(payerSwap.floatingLeg().get(0)
                        instanceof OvernightIndexedCoupon,
                "VanillaSwap on SOFR unexpectedly built an "
                        + "OvernightIndexedCoupon");

        // Build an otherwise identical one-day Ibor index. Both swaps contain
        // the same IborCoupons and must therefore take the same generic
        // projection path; dispatching on the SOFR index type instead would
        // compound over each annual schedule period and make the prices
        // diverge.
        IborIndex oneDayIndex = new IborIndex("SOFR-like",
                new Period(1, TimeUnit.DAYS), sofr.fixingDays(),
                sofr.currency(), calendar,
                BusinessDayConvention.FOLLOWING, false, sofr.dayCounter(),
                curve);
        VanillaSwap referenceSwap = new VanillaSwap(VanillaSwap.Type.Payer,
                1.0, schedule, 0.03, dc, schedule, oneDayIndex, 0.0, dc);

        Exercise exercise = new EuropeanExercise(expiry);
        Swaption payer = new Swaption(payerSwap, exercise);
        Swaption referenceSwaption = new Swaption(referenceSwap, exercise);
        Gaussian1dSwaptionEngine engine =
                new Gaussian1dSwaptionEngine(gsr, 128, 8.0);
        payer.setPricingEngine(engine);
        referenceSwaption.setPricingEngine(engine);

        final double value = payer.NPV();
        final double reference = referenceSwaption.NPV();
        assertTrue(Math.abs(value - reference) < 1.0e-10,
                "Gaussian1d price for IborCoupons on SOFR (" + value
                        + ") does not match the equivalent one-day Ibor index"
                        + " price (" + reference + "), diff "
                        + (value - reference));
    }

    @Test
    void testSofrSwaptionPaymentLag() {
        System.out.println(
                "Testing Gaussian1d engines with SOFR payment lag...");

        Date today = new Date(30, Month.JUNE, 2025);
        Settings.instance.evaluationDate().equal(today);
        DayCounter dc = new Actual365Fixed();

        List<Date> curveDates = new ArrayList<>();
        List<Double> zeroRates = new ArrayList<>();
        curveDates.add(today);
        zeroRates.add(0.025);
        for (int i = 1; i <= 12; ++i) {
            curveDates.add(today.add(new Period(i, TimeUnit.YEARS)));
            zeroRates.add(0.025 + 0.01 * (1.0 - Math.exp(-i / 3.0)));
        }
        Handle<YieldTermStructure> curve = new Handle<>(
                new ZeroCurve(curveDates, zeroRates, dc), true);

        Sofr sofr = new Sofr(curve);
        Calendar calendar = sofr.fixingCalendar();
        Date expiry = calendar.adjust(
                today.add(new Period(3, TimeUnit.YEARS)));
        Date start = calendar.advance(expiry, 2, TimeUnit.DAYS);
        Date end = calendar.advance(start, 5, TimeUnit.YEARS);
        Schedule schedule = new Schedule(start, end,
                new Period(1, TimeUnit.YEARS), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        DiscountingSwapEngine discountingEngine =
                new DiscountingSwapEngine(curve);
        // Java mapping: NonstandardSwap's arguments derive from
        // DiscountingMultiLegSwapEngine, so the official DiscountingSwapEngine
        // attachment is mapped to that engine (same curve, same cash flows).
        DiscountingMultiLegSwapEngine multiLegEngine =
                new DiscountingMultiLegSwapEngine(curve);
        OvernightIndexedSwap probe = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, 0.0, dc, sofr, 0.0, 2,
                BusinessDayConvention.FOLLOWING, calendar, false,
                RateAveraging.Compound, null, 0, false, null);
        probe.setPricingEngine(discountingEngine);
        OvernightIndexedSwap swap = new OvernightIndexedSwap(
                Swap.Type.Payer, 1.0, schedule, probe.fairRate(), dc, sofr,
                0.0, 2, BusinessDayConvention.FOLLOWING, calendar, false,
                RateAveraging.Compound, null, 0, false, null);
        swap.setPricingEngine(discountingEngine);
        assertTrue(Math.abs(swap.NPV()) <= 1.0e-12,
                "forward payer swap NPV " + swap.NPV()
                        + " is not close to zero");

        for (CashFlow cashflow : swap.overnightLeg()) {
            if (!(cashflow instanceof OvernightIndexedCoupon coupon))
                throw new IllegalArgumentException("expected overnight coupon");
            Date expectedPayment = calendar.advance(coupon.accrualEndDate(),
                    2, TimeUnit.DAYS, BusinessDayConvention.FOLLOWING);
            assertTrue(TimeUtils.equals(coupon.date(), expectedPayment),
                    "payment date " + coupon.date() + " != expected "
                            + expectedPayment);
            assertTrue(TimeUtils.greater(coupon.date(),
                    coupon.accrualEndDate()), "payment date " + coupon.date()
                    + " is not after accrual end " + coupon.accrualEndDate());
        }

        final double reversion = 0.03, sigma = 0.008;
        Gsr gsr = new Gsr(curve, new ArrayList<>(), List.of(sigma), reversion,
                12.0);
        Exercise exercise = new EuropeanExercise(expiry);
        Swaption swaption = new Swaption(swap, exercise);

        swaption.setPricingEngine(
                new Gaussian1dSwaptionEngine(gsr, 128, 8.0));
        double gaussian = swaption.NPV();
        swaption.setPricingEngine(
                new Gaussian1dJamshidianSwaptionEngine(gsr));
        double gaussianJamshidian = swaption.NPV();

        checkClosePercentage(gaussianJamshidian, gaussian, 0.2);
        // Conversion to a NonstandardSwap must preserve the payment lag, and
        // the nonstandard Gaussian engine must reproduce the standard engine.
        NonstandardSwap nonstandardSwap = new NonstandardSwap(swap);
        nonstandardSwap.setPricingEngine(multiLegEngine);
        assertEquals(2, nonstandardSwap.paymentLag(),
                "payment lag not preserved");
        assertTrue(Math.abs(nonstandardSwap.NPV() - swap.NPV()) <= 1.0e-12,
                "nonstandard swap NPV " + nonstandardSwap.NPV()
                        + " differs from standard swap NPV " + swap.NPV());
        NonstandardSwaption nonstandardSwaption =
                new NonstandardSwaption(nonstandardSwap, exercise);
        nonstandardSwaption.setPricingEngine(
                new Gaussian1dNonstandardSwaptionEngine(gsr, 128, 8.0, true,
                        false, new Handle<>(null, false), curve));
        checkClosePercentage(nonstandardSwaption.NPV(), gaussian, 0.2);

        // Exercise the same path with variable notionals and margins.
        int coupons = schedule.size() - 1;
        List<Double> fixedNominals = new ArrayList<>(
                Collections.nCopies(coupons, 0.0));
        List<Double> floatingNominals = new ArrayList<>(
                Collections.nCopies(coupons, 0.0));
        List<Double> fixedRates = new ArrayList<>(
                Collections.nCopies(coupons, probe.fairRate()));
        List<Double> gearings = new ArrayList<>(
                Collections.nCopies(coupons, 1.0));
        List<Double> spreads = new ArrayList<>(
                Collections.nCopies(coupons, 0.0));
        for (int i = 0; i < coupons; ++i) {
            fixedNominals.set(i, 1.0 - 0.05 * i);
            floatingNominals.set(i, 1.0 - 0.04 * i);
            spreads.set(i, 0.0001 * i);
        }
        NonstandardSwap variableSwap = new NonstandardSwap(Swap.Type.Payer,
                fixedNominals, floatingNominals, schedule, fixedRates, dc,
                schedule, sofr, gearings, spreads, dc, false, false,
                BusinessDayConvention.FOLLOWING, 2, calendar);
        variableSwap.setPricingEngine(multiLegEngine);
        assertTrue(Double.isFinite(variableSwap.NPV()),
                "variable swap NPV " + variableSwap.NPV() + " is not finite");
        for (CashFlow cashflow : variableSwap.floatingLeg()) {
            if (!(cashflow instanceof OvernightIndexedCoupon coupon))
                throw new IllegalArgumentException("expected overnight coupon");
            Date expectedPayment = calendar.advance(coupon.accrualEndDate(),
                    2, TimeUnit.DAYS, BusinessDayConvention.FOLLOWING);
            assertTrue(TimeUtils.equals(coupon.date(), expectedPayment),
                    "variable payment date " + coupon.date() + " != expected "
                            + expectedPayment);
        }
        NonstandardSwaption variableSwaption =
                new NonstandardSwaption(variableSwap, exercise);
        variableSwaption.setPricingEngine(
                new Gaussian1dNonstandardSwaptionEngine(gsr, 128, 8.0, true,
                        false, new Handle<>(null, false), curve));
        double payerValue = variableSwaption.NPV();
        assertTrue(Double.isFinite(payerValue),
                "variable swaption NPV " + payerValue + " is not finite");
        assertTrue(payerValue >= 0.0,
                "variable swaption NPV " + payerValue + " is negative");

        List<Double> scaledFixedNominals = new ArrayList<>();
        List<Double> scaledFloatingNominals = new ArrayList<>();
        for (int i = 0; i < coupons; ++i) {
            scaledFixedNominals.add(fixedNominals.get(i) * 2.0);
            scaledFloatingNominals.add(floatingNominals.get(i) * 2.0);
        }
        NonstandardSwap scaledSwap = new NonstandardSwap(Swap.Type.Payer,
                scaledFixedNominals, scaledFloatingNominals, schedule,
                fixedRates, dc, schedule, sofr, gearings, spreads, dc, false,
                false, BusinessDayConvention.FOLLOWING, 2, calendar);
        NonstandardSwaption scaledSwaption =
                new NonstandardSwaption(scaledSwap, exercise);
        scaledSwaption.setPricingEngine(
                new Gaussian1dNonstandardSwaptionEngine(gsr, 128, 8.0, true,
                        false, new Handle<>(null, false), curve));
        // Exact notional homogeneity provides a reference value while
        // retaining the variable-notional, variable-margin and payment-lag
        // path. The two prices come from separate integrations, so the check
        // is relative but not at roundoff level (BOOST_CHECK_CLOSE takes a
        // percentage).
        checkClosePercentage(scaledSwaption.NPV(), 2.0 * payerValue, 1.0e-6);
    }

    @Test
    void testNonstandardCopyOfAmortisingOvernightSwap() {
        System.out.println(
                "Testing copying a nonstandard amortising overnight swap...");

        Date today = new Date(25, Month.JUNE, 2026);
        Settings.instance.evaluationDate().equal(today);
        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(today, 0.037123, new Actual365Fixed()), true);
        Sofr index = new Sofr(curve);
        Calendar calendar = index.fixingCalendar();
        Schedule schedule = new Schedule(new Date(28, Month.JUNE, 2027),
                new Date(28, Month.JUNE, 2030), new Period(1, TimeUnit.YEARS),
                calendar, BusinessDayConvention.MODIFIED_FOLLOWING,
                BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());

        OvernightIndexedSwap original = new OvernightIndexedSwap(
                Swap.Type.Payer, List.of(1000000.0, 800000.0), schedule, 0.035,
                new Actual360(), index, 0.001, 3,
                BusinessDayConvention.PRECEDING, new Target(), false,
                RateAveraging.Compound, 2, 2, true, null);
        NonstandardSwap copy = new NonstandardSwap(original);
        assertEquals(original.paymentLag(), copy.paymentLag(),
                "payment lag not copied");
        assertEquals(original.paymentConvention(), copy.paymentConvention(),
                "payment convention not copied");
        for (int leg = 0; leg < 2; ++leg) {
            List<CashFlow> source = original.leg(leg);
            List<CashFlow> target = copy.leg(leg);
            assertEquals(source.size(), target.size(),
                    "leg " + leg + " has a different number of cash flows");
            for (int i = 0; i < source.size(); ++i) {
                assertTrue(source.get(i) instanceof jquant.cashflows.Coupon,
                        "leg " + leg + " flow " + i + " is not a coupon");
                assertTrue(target.get(i) instanceof jquant.cashflows.Coupon,
                        "leg " + leg + " flow " + i + " is not a coupon");
                jquant.cashflows.Coupon expected =
                        (jquant.cashflows.Coupon) source.get(i);
                jquant.cashflows.Coupon actual =
                        (jquant.cashflows.Coupon) target.get(i);
                assertEquals(expected.nominal(), actual.nominal(), 0.0,
                        "leg " + leg + " flow " + i + " nominal differs");
                assertTrue(TimeUtils.equals(expected.date(), actual.date()),
                        "leg " + leg + " flow " + i + " date "
                                + actual.date() + " != expected "
                                + expected.date());
                assertTrue(Math.abs(actual.amount() - expected.amount())
                                <= 1.0e-8,
                        "leg " + leg + " flow " + i + " amount "
                                + actual.amount() + " != expected "
                                + expected.amount());
            }
        }
    }
}
