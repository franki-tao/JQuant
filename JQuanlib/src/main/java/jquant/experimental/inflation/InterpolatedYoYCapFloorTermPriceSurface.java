package jquant.experimental.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.instruments.YoYInflationCapFloor;
import jquant.math.Function;
import jquant.math.Interpolation;
import jquant.math.Matrix;
import jquant.math.interpolations.CubicInterpolation;
import jquant.math.interpolations.Interpolation2D;
import jquant.math.interpolations.Interpolator2D;
import jquant.math.interpolations.impl.Bicubic;
import jquant.math.interpolations.impl.Cubic;
import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.math.solvers1d.Brent;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.PiecewiseYoYInflationCurve;
import jquant.termstructures.inflation.YearOnYearInflationSwapHelper;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.termstructures.inflation.Inflation.inflationPeriod;

/**
 * Interpolated YoY cap and floor term-price surface.
 *
 * <p>Port of {@code InterpolatedYoYCapFloorTermPriceSurface} from
 * {@code ql/experimental/inflation/yoycapfloortermpricesurface.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/yoycapfloortermpricesurface.hpp
 */
public class InterpolatedYoYCapFloorTermPriceSurface
        extends YoYCapFloorTermPriceSurface {

    // data for surfaces and curve
    private final List<Double> cStrikesB_ = new ArrayList<>();
    private final List<Double> fStrikesB_ = new ArrayList<>();
    private Matrix cPriceB_;
    private Matrix fPriceB_;
    private Interpolation2D capPrice_;
    private Interpolation2D floorPrice_;
    private Interpolation2D floorPrice2_;
    private final Interpolator2D interpolator2d_;
    private Interpolation atmYoYSwapRateCurve_;
    private final Interpolator interpolator1d_;

    public InterpolatedYoYCapFloorTermPriceSurface(
            int fixingDays,
            Period yyLag,
            YoYInflationIndex yii,
            CPI.InterpolationType interpolation,
            Handle<YieldTermStructure> nominal,
            DayCounter dc,
            Calendar cal,
            BusinessDayConvention bdc,
            List<Double> cStrikes,
            List<Double> fStrikes,
            List<Period> cfMaturities,
            Matrix cPrice,
            Matrix fPrice) {
        this(fixingDays, yyLag, yii, interpolation, nominal, dc, cal, bdc,
                cStrikes, fStrikes, cfMaturities, cPrice, fPrice,
                new Bicubic(), defaultCubic());
    }

    public InterpolatedYoYCapFloorTermPriceSurface(
            int fixingDays,
            Period yyLag,
            YoYInflationIndex yii,
            CPI.InterpolationType interpolation,
            Handle<YieldTermStructure> nominal,
            DayCounter dc,
            Calendar cal,
            BusinessDayConvention bdc,
            List<Double> cStrikes,
            List<Double> fStrikes,
            List<Period> cfMaturities,
            Matrix cPrice,
            Matrix fPrice,
            Interpolator2D interpolator2d,
            Interpolator interpolator1d) {
        super(fixingDays, yyLag, yii, interpolation, nominal, dc, cal, bdc,
                cStrikes, fStrikes, cfMaturities, cPrice, fPrice);
        interpolator2d_ = interpolator2d;
        interpolator1d_ = interpolator1d;
        performCalculations();
    }

    private static Interpolator defaultCubic() {
        return new Cubic(CubicInterpolation.DerivativeApprox.Kruger, false,
                CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0,
                CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0);
    }

    @Override
    public Date maxDate() {
        return yoy_.maxDate();
    }

    @Override
    public Date baseDate() {
        return yoy_.baseDate();
    }

    @Override
    public TimeRates atmYoYSwapTimeRates() {
        return atmYoYSwapTimeRates_;
    }

    @Override
    public DateRates atmYoYSwapDateRates() {
        return atmYoYSwapDateRates_;
    }

    @Override
    public YoYInflationTermStructure YoYTS() {
        return yoy_;
    }

    @Override
    public double price(Date d, double k) {
        double atm = atmYoYSwapRate(d);
        return k > atm ? capPrice(d, k) : floorPrice(d, k);
    }

    @Override
    public double capPrice(Date d, double k) {
        double t = timeFromReference(d);
        return capPrice_.value(t, k, false);
    }

    @Override
    public double floorPrice(Date d, double k) {
        double t = timeFromReference(d);
        return floorPrice_.value(t, k, false);
    }

    @Override
    public double atmYoYSwapRate(Date d, boolean extrapolate) {
        return atmYoYSwapRateCurve_.value(timeFromReference(d), extrapolate);
    }

    @Override
    public double atmYoYRate(Date d, Period obsLag, boolean extrapolate) {
        // work in terms of maturity-of-instruments so ask for rate with
        // observation lag
        Period p = TimeUtils.equals(obsLag,
                new Period(-1, TimeUnit.DAYS)) ? observationLag() : obsLag;
        return yoy_.yoyRate(d.substract(p), extrapolate);
    }

    public void update() {
        notifyObservers();
    }

    /** Lazy-object calculation hook, as in the official class. */
    public void performCalculations() {
        // calculate all the useful things
        // ... first the intersection of the cap and floor surfs
        intersect();

        // ... then the yoy term structure, which requires instruments
        // and a bootstrap
        calculateYoYTermStructure();
    }

    private final TimeRates atmYoYSwapTimeRates_ = new TimeRates();
    private final DateRates atmYoYSwapDateRates_ = new DateRates();
    private YoYInflationTermStructure yoy_;

    /** Intersection of cap and floor price surfaces at given strikes. */
    private void intersect() {
        final double maxSearchRange = 0.0201;
        final double maxExtrapolationMaturity = 5.01;
        final double searchStep = 0.0050;
        final double intrinsicValueAddOn = 0.001;

        boolean[] validMaturity = new boolean[cfMaturities_.size()];

        cfMaturityTimes_.clear();
        for (int i = 0; i < cfMaturities_.size(); i++) {
            cfMaturityTimes_.add(timeFromReference(
                    yoyOptionDateFromTenor(cfMaturities_.get(i))));
        }

        double[] times = new double[cfMaturityTimes_.size()];
        for (int i = 0; i < times.length; i++)
            times[i] = cfMaturityTimes_.get(i);
        double[] cStrikes = new double[cStrikes_.size()];
        for (int i = 0; i < cStrikes.length; i++)
            cStrikes[i] = cStrikes_.get(i);
        double[] fStrikes = new double[fStrikes_.size()];
        for (int i = 0; i < fStrikes.length; i++)
            fStrikes[i] = fStrikes_.get(i);

        capPrice_ = interpolator2d_.interpolate(times, cStrikes,
                matrixToArray(cPrice_));
        capPrice_.enableExtrapolation();

        floorPrice_ = interpolator2d_.interpolate(times, fStrikes,
                matrixToArray(fPrice_));
        floorPrice_.enableExtrapolation();

        atmYoYSwapDateRates_.first.clear();
        atmYoYSwapDateRates_.second.clear();
        atmYoYSwapTimeRates_.first.clear();
        atmYoYSwapTimeRates_.second.clear();
        Brent solver = new Brent();
        double solverTolerance = 1e-7;
        double lo, hi, guess;
        double[] minSwapRateIntersection =
                new double[cfMaturityTimes_.size()];
        double[] maxSwapRateIntersection =
                new double[cfMaturityTimes_.size()];
        List<Double> tmpSwapMaturities = new ArrayList<>();
        List<Double> tmpSwapRates = new ArrayList<>();

        for (int i = 0; i < cfMaturities_.size(); i++) {
            double t = cfMaturityTimes_.get(i);
            // determine the sum of discount factors
            int numYears = (int) Math.round(t);
            double sumDiscount = 0.0;
            for (int j = 0; j < numYears; ++j)
                sumDiscount += nominalTS_.currentLink().discount(j + 1.0);
            // determine the minimum value of the ATM swap point
            double tmpMinSwapRateIntersection = -1.e10;
            double tmpMaxSwapRateIntersection = 1.e10;
            for (int j = 0; j < fStrikes_.size(); ++j) {
                double price = floorPrice_.value(t, fStrikes_.get(j), false);
                double minSwapRate = fStrikes_.get(j)
                        - price / (sumDiscount * 10000);
                if (minSwapRate > tmpMinSwapRateIntersection)
                    tmpMinSwapRateIntersection = minSwapRate;
            }
            for (int j = 0; j < cStrikes_.size(); ++j) {
                double price = capPrice_.value(t, cStrikes_.get(j), false);
                double maxSwapRate = cStrikes_.get(j)
                        + price / (sumDiscount * 10000);
                if (maxSwapRate < tmpMaxSwapRateIntersection)
                    tmpMaxSwapRateIntersection = maxSwapRate;
            }
            maxSwapRateIntersection[i] = tmpMaxSwapRateIntersection;
            minSwapRateIntersection[i] = tmpMinSwapRateIntersection;

            // find the interval where the intersection lies
            boolean trialsExceeded = false;
            int numTrials = (int) (maxSearchRange / searchStep);
            if (floorPrice_.value(t,
                    fStrikes_.get(fStrikes_.size() - 1), false)
                    > capPrice_.value(t,
                    fStrikes_.get(fStrikes_.size() - 1), false)) {
                int counter = 1;
                boolean stop = false;
                double strike = 0.0;
                while (!stop) {
                    strike = fStrikes_.get(fStrikes_.size() - 1)
                            - counter * searchStep;
                    if (floorPrice_.value(t, strike, false)
                            < capPrice_.value(t, strike, false))
                        stop = true;
                    counter++;
                    if (counter == numTrials + 1) {
                        if (!stop) {
                            stop = true;
                            trialsExceeded = true;
                        }
                    }
                }
                lo = strike;
                hi = strike + searchStep;
            } else {
                int counter = 1;
                boolean stop = false;
                double strike = 0.0;
                while (!stop) {
                    strike = fStrikes_.get(fStrikes_.size() - 1)
                            + counter * searchStep;
                    if (floorPrice_.value(t, strike, false)
                            > capPrice_.value(t, strike, false))
                        stop = true;
                    counter++;
                    if (counter == numTrials + 1) {
                        if (!stop) {
                            stop = true;
                            trialsExceeded = true;
                        }
                    }
                }
                lo = strike - searchStep;
                hi = strike;
            }

            guess = (hi + lo) / 2.0;
            double kI = -999.999;

            if (!trialsExceeded) {
                try {
                    kI = solver.solve(new ObjectiveFunction(t, capPrice_,
                                    floorPrice_),
                            solverTolerance, guess, lo, hi);
                } catch (RuntimeException e) {
                    QL_FAIL("cap/floor intersection finding failed at t = "
                            + t + ", error msg: " + e.getMessage());
                }
                // error message if kI is economically nonsensical (only if
                // t is large)
                if (kI <= minSwapRateIntersection[i]) {
                    if (t > maxExtrapolationMaturity)
                        QL_FAIL("cap/floor intersection finding failed at"
                                + " t = " + t + ", error msg: intersection"
                                + " value is below the arbitrage free lower"
                                + " bound " + minSwapRateIntersection[i]);
                } else {
                    tmpSwapMaturities.add(t);
                    tmpSwapRates.add(kI);
                    validMaturity[i] = true;
                }
            } else {
                // error message if t is too large
                if (t > maxExtrapolationMaturity)
                    QL_FAIL("cap/floor intersection finding failed at t = "
                            + t + ", error msg: no interection found inside"
                            + " the admissible range");
            }
        }

        // extrapolation of swap rates if necessary
        int counter = 0;
        for (int i = 0; i < cfMaturities_.size(); ++i) {
            if (!validMaturity[i]) {
                atmYoYSwapDateRates_.first.add(
                        referenceDate().add(cfMaturities_.get(i)));
                atmYoYSwapTimeRates_.first.add(timeFromReference(
                        referenceDate().add(cfMaturities_.get(i))));
                // Heuristic: overwrite the swap rate with a value that
                // guarantees that the intrinsic value of all options is
                // lower than the price
                double newSwapRate = minSwapRateIntersection[i]
                        + intrinsicValueAddOn;
                if (newSwapRate > maxSwapRateIntersection[i])
                    newSwapRate = 0.5 * (minSwapRateIntersection[i]
                            + maxSwapRateIntersection[i]);
                atmYoYSwapTimeRates_.second.add(newSwapRate);
                atmYoYSwapDateRates_.second.add(newSwapRate);
            } else {
                atmYoYSwapTimeRates_.first.add(tmpSwapMaturities.get(counter));
                atmYoYSwapTimeRates_.second.add(tmpSwapRates.get(counter));
                atmYoYSwapDateRates_.first.add(
                        yoyOptionDateFromTenor(cfMaturities_.get(counter)));
                atmYoYSwapDateRates_.second.add(tmpSwapRates.get(counter));
                counter++;
            }
        }

        // create the swap curve using the factory
        atmYoYSwapRateCurve_ = interpolator1d_.interpolate(
                toArray(atmYoYSwapTimeRates_.first),
                toArray(atmYoYSwapTimeRates_.second));
    }

    private static double[][] matrixToArray(Matrix m) {
        double[][] result = new double[m.rows()][m.cols()];
        for (int i = 0; i < m.rows(); i++)
            for (int j = 0; j < m.cols(); j++)
                result[i][j] = m.get(i, j);
        return result;
    }

    private static double[] toArray(List<Double> values) {
        double[] result = new double[values.size()];
        for (int i = 0; i < result.length; i++)
            result[i] = values.get(i);
        return result;
    }

    /** Objective function for the cap/floor intersection. */
    private static class ObjectiveFunction implements Function {
        private final double t_;
        private final Interpolation2D a_, b_; // work on references

        ObjectiveFunction(double t, Interpolation2D a, Interpolation2D b) {
            t_ = t;
            a_ = a;
            b_ = b;
        }

        @Override
        public double value(double guess) {
            // allow extrapolation because the overlap is typically
            // insufficient; looking for a zero
            return a_.value(t_, guess, true) - b_.value(t_, guess, true);
        }
    }

    /** Mess of making it, i.e. create instruments from quotes and bootstrap. */
    private void calculateYoYTermStructure() {
        // which yoy-swap points to use in building the yoy-fwd curve?
        // for now pick every year
        int nYears = (int) Math.round(timeFromReference(
                referenceDate().add(cfMaturities_.get(
                        cfMaturities_.size() - 1))));

        List<YearOnYearInflationSwapHelper> YYhelpers = new ArrayList<>();
        for (int i = 1; i <= nYears; i++) {
            Date maturity = nominalTS_.currentLink().referenceDate()
                    .add(new Period(i, TimeUnit.YEARS));
            Handle<Quote> quote = new Handle<>(
                    new SimpleQuote(atmYoYSwapRate(maturity)), true);
            YearOnYearInflationSwapHelper anInstrument =
                    new YearOnYearInflationSwapHelper(quote,
                            observationLag(), maturity,
                            calendar(), bdc_, dayCounter(), yoyIndex(),
                            indexIsInterpolated()
                                    ? CPI.InterpolationType.Linear
                                    : CPI.InterpolationType.Flat,
                            nominalTS_);
            YYhelpers.add(anInstrument);
        }

        Date baseDate = inflationPeriod(
                nominalTS_.currentLink().referenceDate()
                        .substract(observationLag()),
                yoyIndex().frequency()).first;
        // usually this base rate is known; however for the data to be
        // self-consistent we pick this as the end of the curve
        double baseYoYRate = atmYoYSwapRate(referenceDate());

        // Linear is OK because we have every year
        PiecewiseYoYInflationCurve pYITS = new PiecewiseYoYInflationCurve(
                nominalTS_.currentLink().referenceDate(), baseDate,
                baseYoYRate, yoyIndex().frequency(), dayCounter(), YYhelpers);
        // force the bootstrap, as the official recalculate()
        pYITS.dates();
        yoy_ = pYITS; // store

        // check that helpers are repriced
        final double eps = 1e-5;
        for (int i = 0; i < YYhelpers.size(); i++) {
            double original = atmYoYSwapRate(yoyOptionDateFromTenor(
                    new Period(i + 1, TimeUnit.YEARS)));
            QL_REQUIRE(Math.abs(YYhelpers.get(i).impliedQuote() - original)
                            < eps,
                    "could not reprice helper " + i
                            + ", data " + original
                            + ", implied quote "
                            + YYhelpers.get(i).impliedQuote());
        }
    }
}
