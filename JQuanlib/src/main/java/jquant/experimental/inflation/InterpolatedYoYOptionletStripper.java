package jquant.experimental.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.instruments.MakeYoYInflationCapFloor;
import jquant.instruments.YoYInflationCapFloor;
import jquant.math.Function;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.math.solvers1d.Brent;
import jquant.pricingengines.inflation.YoYInflationCapFloorEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.termstructures.volatility.inflation.ConstantYoYOptionletVolatility;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Interpolated year-on-year inflation-cap stripping.
 *
 * <p>The interpolated version interpolates along each strike (as opposed to
 * fitting a model).
 *
 * <p>Port of {@code InterpolatedYoYOptionletStripper} from
 * {@code ql/experimental/inflation/interpolatedyoyoptionletstripper.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/interpolatedyoyoptionletstripper.hpp
 */
public class InterpolatedYoYOptionletStripper extends YoYOptionletStripper {

    protected final List<YoYOptionletVolatilitySurface> volCurves_ =
            new ArrayList<>();
    private final Interpolator interpolator1D_;

    public InterpolatedYoYOptionletStripper() {
        this(new Linear());
    }

    public InterpolatedYoYOptionletStripper(Interpolator interpolator) {
        interpolator1D_ = interpolator;
    }

    @Override
    public double minStrike() {
        return surface_.strikes().get(0);
    }

    @Override
    public double maxStrike() {
        return surface_.strikes().get(surface_.strikes().size() - 1);
    }

    @Override
    public List<Double> strikes() {
        return surface_.strikes();
    }

    /**
     * Used to set up the first point on each vol curve using assumptions on
     * unobserved vols at the start.
     */
    private class ObjectiveFunction implements Function {
        private final double slope_;
        private final double K_;
        private final Frequency frequency_;
        private boolean indexIsInterpolated_ = false;
        private final double[] tvec_ = new double[2];
        private final Date[] dvec_ = new Date[2];
        private final double[] vvec_ = new double[2];
        private final YoYInflationCapFloor capfloor_;
        private final double priceToMatch_;
        private final YoYCapFloorTermPriceSurface surf_;
        private final Period lag_;
        private final YoYInflationCapFloorEngine p_;

        ObjectiveFunction(YoYInflationCapFloor.Type type,
                          double slope,
                          double K,
                          Period lag,
                          int fixingDays,
                          YoYInflationIndex anIndex,
                          YoYCapFloorTermPriceSurface surf,
                          YoYInflationCapFloorEngine p,
                          double priceToMatch) {
            slope_ = slope;
            K_ = K;
            frequency_ = anIndex.frequency();
            priceToMatch_ = priceToMatch;
            surf_ = surf;
            p_ = p;
            lag_ = surf.observationLag();

            capfloor_ = new MakeYoYInflationCapFloor(type, anIndex,
                    (int) Math.floor(0.5
                            + surf.timeFromReference(surf.minMaturity())),
                    surf.calendar(), lag, CPI.InterpolationType.Flat)
                    .withNominal(10000.0)
                    .withStrike(K)
                    .makeYoYInflationCapFloor();

            // shortest time available from price surface
            dvec_[0] = surf.baseDate();
            dvec_[1] = surf.minMaturity().add(
                    new Period(7, TimeUnit.DAYS));
            tvec_[0] = surf.dayCounter().yearFraction(surf.referenceDate(),
                    dvec_[0]);
            tvec_[1] = surf.dayCounter().yearFraction(surf.referenceDate(),
                    dvec_[1]);

            int n = (int) Math.floor(0.5
                    + surf.timeFromReference(surf.minMaturity()));
            QL_REQUIRE(n > 0,
                    "first maturity in price surface not > 0: " + n);

            capfloor_.setPricingEngine(p_);
            // pricer already setup just need to do the volatility surface
            // each time
        }

        @Override
        public double value(double guess) {
            vvec_[1] = guess;
            vvec_[0] = guess - slope_ * (tvec_[1] - tvec_[0]) * guess;
            // could have Interpolator1D instead of Linear
            InterpolatedYoYOptionletVolatilityCurve vCurve =
                    new InterpolatedYoYOptionletVolatilityCurve(
                            0, new Target(),
                            BusinessDayConvention.MODIFIED_FOLLOWING,
                            new Actual365Fixed(), lag_,
                            frequency_, indexIsInterpolated_,
                            List.of(dvec_[0], dvec_[1]),
                            toList(vvec_),
                            -1.0, 3.0); // strike limits
            Handle<YoYOptionletVolatilitySurface> hCurve =
                    new Handle<>(vCurve, true);
            p_.setVolatility(hCurve);
            // hopefully this gets to the pricer ... then
            return priceToMatch_ - capfloor_.NPV();
        }
    }

    private static List<Double> toList(double[] values) {
        List<Double> result = new ArrayList<>(values.length);
        for (double v : values)
            result.add(v);
        return result;
    }

    @Override
    public void initialize(YoYCapFloorTermPriceSurface s,
                           YoYInflationCapFloorEngine p,
                           double slope) {
        surface_ = s;
        pricer_ = p;
        lag_ = surface_.observationLag();
        frequency_ = surface_.frequency();
        indexIsInterpolated_ = surface_.indexIsInterpolated();
        int fixingDays = surface_.fixingDays();
        int settlementDays = 0; // always
        Calendar cal = surface_.calendar();
        BusinessDayConvention bdc = surface_.businessDayConvention();
        DayCounter dc = surface_.dayCounter();

        // switch from caps to floors when out of floors
        double maxFloor = surface_.floorStrikes()
                .get(surface_.floorStrikes().size() - 1);
        YoYInflationCapFloor.Type useType = YoYInflationCapFloor.Type.Floor;
        Period TPmin = surface_.maturities().get(0);
        // create a "fake index" based on Generic, this should work provided
        // that the lag and frequency are correct
        RelinkableHandle<YoYInflationTermStructure> hYoY =
                new RelinkableHandle<>(surface_.YoYTS(), true);
        YoYInflationIndex anIndex = new YYGenericCPI(frequency_, false, lag_,
                new jquant.Currency(), hYoY);

        // strip each K separately
        for (int i = 0; i < surface_.strikes().size(); i++) {
            double K = surface_.strikes().get(i);
            if (K > maxFloor)
                useType = YoYInflationCapFloor.Type.Cap;

            // solve for the initial point on the vol curve
            Brent solver = new Brent();
            double solverTolerance = 1e-7;
            // these are VOLATILITY guesses (always +)
            double lo = 0.00001, hi = 0.08;
            double guess = (hi + lo) / 2.0;
            double found;
            double priceToMatch =
                    (useType == YoYInflationCapFloor.Type.Cap
                            ? surface_.capPrice(TPmin, K)
                            : surface_.floorPrice(TPmin, K));

            try {
                found = solver.solve(
                        new ObjectiveFunction(useType, slope, K, lag_,
                                fixingDays, anIndex, surface_, p,
                                priceToMatch),
                        solverTolerance, guess, lo, hi);
            } catch (RuntimeException e) {
                QL_FAIL("failed to find solution here because: "
                        + e.getMessage());
                return;
            }

            // ***create helpers***
            double notional = 10000; // work in bps
            List<YoYOptionletHelper> helperInstruments = new ArrayList<>();
            for (int j = 0; j < surface_.maturities().size(); j++) {
                Period Tp = surface_.maturities().get(j);

                double nextPrice =
                        (useType == YoYInflationCapFloor.Type.Cap
                                ? surface_.capPrice(Tp, K)
                                : surface_.floorPrice(Tp, K));

                Handle<Quote> quote1 = new Handle<>(
                        new SimpleQuote(nextPrice), true);
                // helper should be an integer number of periods away,
                // this is enforced by rounding
                int nT = (int) Math.floor(surface_.timeFromReference(
                        surface_.yoyOptionDateFromTenor(Tp)) + 0.5);
                YoYOptionletHelper helper = new YoYOptionletHelper(quote1,
                        notional, useType, lag_, dc, cal, fixingDays,
                        anIndex, CPI.InterpolationType.Flat, K, nT, p);
                helperInstruments.add(helper);

                ConstantYoYOptionletVolatility yoyVolBLACK =
                        new ConstantYoYOptionletVolatility(found,
                                settlementDays, cal, bdc, dc, lag_,
                                frequency_, false,
                                // -100% to +300%
                                -1.0, 3.0,
                                jquant.termstructures.volatility.Sarb
                                        .VolatilityType.ShiftedLognormal,
                                0.0);

                helper.setTermStructure(yoyVolBLACK);
            }
            // ***bootstrap***
            // this is the artificial vol at zero so that first section works
            double Tmin = surface_.timeFromReference(
                    surface_.yoyOptionDateFromTenor(TPmin));
            double baseYoYVolatility = found - slope * Tmin * found;
            double eps = Math.max(K, 0.02) / 1000.0;
            double minStrike = K - eps;
            double maxStrike = K + eps;
            PiecewiseYoYOptionletVolatilityCurve testPW =
                    new PiecewiseYoYOptionletVolatilityCurve(
                            settlementDays, cal, bdc, dc, lag_,
                            frequency_, indexIsInterpolated_,
                            minStrike, maxStrike,
                            baseYoYVolatility,
                            helperInstruments, 1.0e-12, interpolator1D_);
            testPW.recalculate();
            volCurves_.add(testPW);
        }
    }

    @Override
    public Slice slice(Date d) {
        List<Double> Ks = strikes();
        int nK = Ks.size();
        List<Double> rates = new ArrayList<>(nK);
        List<Double> vols = new ArrayList<>(nK);
        for (int i = 0; i < nK; i++) {
            double K = Ks.get(i);
            double v = volCurves_.get(i).volatility(d, K);
            rates.add(K);
            vols.add(v);
        }
        return new Slice(rates, vols);
    }
}
