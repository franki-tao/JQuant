package jquant.termstructures.volatility;

import jquant.Option;
import jquant.math.Function;
import jquant.math.distributions.CumulativeNormalDistribution;
import jquant.math.distributions.InverseCumulativeNormal;
import jquant.math.solvers1d.Brent;
import jquant.termstructures.SmileSection;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.QL_MAX_INTEGER;
import static jquant.math.MathUtils.QL_MAX_REAL;
import static jquant.pricingengines.BlackFormula.blackFormulaImpliedStdDev;
import static jquant.termstructures.volatility.Sarb.VolatilityType.ShiftedLognormal;

/**
 * Arbitrage-free smile section using a C^1 inter- and extrapolation method
 * proposed by Kahale.
 *
 * <p>Ported from QuantLib
 * {@code ql/termstructures/volatility/kahalesmilesection.hpp}. Only shifted
 * lognormal source sections are supported. Exponential extrapolation for high
 * strikes can be used alternatively to avoid a too slowly decreasing call
 * price function.
 *
 * <p>Numerical constants are the official ones, still experimental:
 * {@code FMAX = QL_MAX_REAL}, {@code SMAX = 5.0}, {@code ACC = 1e-12},
 * {@code EPS = QL_EPSILON}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/volatility/kahalesmilesection.hpp
 */
public class KahaleSmileSection extends SmileSection {

    private static final double QL_KAHALE_FMAX = QL_MAX_REAL;
    private static final double QL_KAHALE_SMAX = 5.0;
    private static final double QL_KAHALE_ACC = 1.0e-12;
    private static final double QL_KAHALE_EPS = jquant.math.MathUtils.QL_EPSILON;

    private static final CumulativeNormalDistribution NORMAL = new CumulativeNormalDistribution();
    private static final InverseCumulativeNormal INV_NORMAL = new InverseCumulativeNormal();

    /** Helper class where we do not want virtual functions. */
    private static class cFunction {
        private final double f_;
        private final double s_;
        private final double a_;
        private final double b_;
        private final boolean exponential_;

        cFunction(double f, double s, double a, double b) {
            f_ = f;
            s_ = s;
            a_ = a;
            b_ = b;
            exponential_ = false;
        }

        cFunction(double a, double b) {
            f_ = 0.0;
            s_ = 0.0;
            a_ = a;
            b_ = b;
            exponential_ = true;
        }

        double value(double k) {
            if (exponential_)
                return Math.exp(-a_ * k + b_);
            if (s_ < jquant.math.MathUtils.QL_EPSILON)
                return Math.max(f_ - k, 0.0) + a_ * k + b_;
            double d1 = Math.log(f_ / k) / s_ + s_ / 2.0;
            double d2 = d1 - s_;
            return f_ * NORMAL.value(d1) - k * NORMAL.value(d2) + a_ * k + b_;
        }
    }

    private static class aHelper implements Function {
        private final double k0_, k1_, c0_, c1_, c0p_, c1p_;
        private double s_, f_, b_;

        aHelper(double k0, double k1, double c0, double c1, double c0p, double c1p) {
            k0_ = k0;
            k1_ = k1;
            c0_ = c0;
            c1_ = c1;
            c0p_ = c0p;
            c1p_ = c1p;
        }

        @Override
        public double value(double a) {
            double d20 = INV_NORMAL.value(-c0p_ + a);
            double d21 = INV_NORMAL.value(-c1p_ + a);
            double alpha = (d20 - d21) / (Math.log(k0_) - Math.log(k1_));
            double beta = d20 - alpha * Math.log(k0_);
            s_ = -1.0 / alpha;
            f_ = Math.exp(s_ * (beta + s_ / 2.0));
            QL_REQUIRE(f_ < QL_KAHALE_FMAX, "dummy"); // this is caught
            cFunction cTmp = new cFunction(f_, s_, a, 0.0);
            b_ = c0_ - cTmp.value(k0_);
            cFunction c = new cFunction(f_, s_, a, b_);
            return c.value(k1_) - c1_;
        }
    }

    private static class sHelper implements Function {
        private final double k0_, c0_, c0p_;
        private double f_;

        sHelper(double k0, double c0, double c0p) {
            k0_ = k0;
            c0_ = c0;
            c0p_ = c0p;
        }

        @Override
        public double value(double s) {
            s = Math.max(s, 0.0);
            double d20 = INV_NORMAL.value(-c0p_);
            f_ = k0_ * Math.exp(s * d20 + s * s / 2.0);
            QL_REQUIRE(f_ < QL_KAHALE_FMAX, "dummy"); // this is caught
            cFunction c = new cFunction(f_, s, 0.0, 0.0);
            return c.value(k0_) - c0_;
        }
    }

    private static class sHelper1 implements Function {
        private final double k1_, c0_, c1_, c1p_;
        private double f_, b_;

        sHelper1(double k1, double c0, double c1, double c1p) {
            k1_ = k1;
            c0_ = c0;
            c1_ = c1;
            c1p_ = c1p;
        }

        @Override
        public double value(double s) {
            s = Math.max(s, 0.0);
            double d21 = INV_NORMAL.value(-c1p_);
            f_ = k1_ * Math.exp(s * d21 + s * s / 2.0);
            QL_REQUIRE(f_ < QL_KAHALE_FMAX, "dummy"); // this is caught
            b_ = c0_ - f_;
            cFunction c = new cFunction(f_, s, 0.0, b_);
            return c.value(k1_) - c1_;
        }
    }

    private final SmileSection source_;
    private List<Double> moneynessGrid_;
    private final List<Double> k_ = new ArrayList<>();
    private final List<Double> c_ = new ArrayList<>();
    private double f_;
    private final double gap_;
    private int leftIndex_;
    private int rightIndex_;
    private final List<cFunction> cFunctions_ = new ArrayList<>();
    private final boolean interpolate_;
    private final boolean exponentialExtrapolation_;
    private int forcedLeftIndex_;
    private int forcedRightIndex_;
    private final SmileSectionUtils ssutils_;

    /** Official default arguments. */
    public KahaleSmileSection(final SmileSection source) {
        this(source, Double.NaN, false, false, false, new ArrayList<>(),
                1.0e-5, -1, QL_MAX_INTEGER);
    }

    public KahaleSmileSection(final SmileSection source, final double atm) {
        this(source, atm, false, false, false, new ArrayList<>(),
                1.0e-5, -1, QL_MAX_INTEGER);
    }

    /** Constructor form used by the official Markov functional and its tests. */
    public KahaleSmileSection(final SmileSection source,
                              final double atm,
                              final boolean interpolate,
                              final boolean exponentialExtrapolation,
                              final boolean deleteArbitragePoints,
                              final List<Double> moneynessGrid) {
        this(source, atm, interpolate, exponentialExtrapolation,
                deleteArbitragePoints, moneynessGrid, 1.0e-5, -1,
                QL_MAX_INTEGER);
    }

    public KahaleSmileSection(final SmileSection source,
                              final double atm,
                              final boolean interpolate,
                              final boolean exponentialExtrapolation,
                              final boolean deleteArbitragePoints,
                              final List<Double> moneynessGrid,
                              final double gap,
                              final int forcedLeftIndex,
                              final int forcedRightIndex) {

        super(source.exerciseTime(), source.dayCounter(),
                source.volatilityType(), source.shift());
        source_ = source;
        moneynessGrid_ = new ArrayList<>(moneynessGrid);
        gap_ = gap;
        interpolate_ = interpolate;
        exponentialExtrapolation_ = exponentialExtrapolation;
        forcedLeftIndex_ = forcedLeftIndex;
        forcedRightIndex_ = forcedRightIndex;

        // only shifted lognormal smile sections are supported

        QL_REQUIRE(source.volatilityType() == ShiftedLognormal,
                "KahaleSmileSection only supports shifted lognormal source sections");

        ssutils_ = new SmileSectionUtils(source, moneynessGrid, atm,
                deleteArbitragePoints);

        moneynessGrid_ = ssutils_.moneyGrid();
        k_.addAll(ssutils_.strikeGrid());
        c_.addAll(ssutils_.callPrices());
        f_ = ssutils_.atmLevel();

        // for shifted smile sections we shift the forward and the strikes
        // and do as if we were in a lognormal setting

        for (int i = 0; i < k_.size(); i++) {
            k_.set(i, k_.get(i) + source_.shift());
        }

        f_ += source_.shift();

        compute();
    }

    @Override
    public double minStrike() {
        return -shift();
    }

    @Override
    public double maxStrike() {
        return QL_MAX_REAL;
    }

    @Override
    public double atmLevel() {
        return f_;
    }

    @Override
    public Date exerciseDate() {
        return source_.exerciseDate();
    }

    @Override
    public double exerciseTime() {
        return source_.exerciseTime();
    }

    @Override
    public DayCounter dayCounter() {
        return source_.dayCounter();
    }

    @Override
    public Date referenceDate() {
        return source_.referenceDate();
    }

    @Override
    public Sarb.VolatilityType volatilityType() {
        return source_.volatilityType();
    }

    @Override
    public double shift() {
        return source_.shift();
    }

    public double leftCoreStrike() {
        return k_.get(leftIndex_);
    }

    public double rightCoreStrike() {
        return k_.get(rightIndex_);
    }

    public int[] coreIndices() {
        return new int[]{leftIndex_, rightIndex_};
    }

    @Override
    public double optionPrice(double strike, Option.Type type, double discount) {
        // option prices are directly available, so implement this function
        // rather than use smileSection
        // standard implementation
        double shiftedStrike = Math.max(strike + shift(), QL_KAHALE_EPS);
        int i = index(shiftedStrike);
        if (interpolate_ ||
                (i == 0 || i == rightIndex_ - leftIndex_ + 1))
            return discount *
                    (type == Option.Type.Call
                            ? cFunctions_.get(i).value(shiftedStrike)
                            : cFunctions_.get(i).value(shiftedStrike) + shiftedStrike - f_);
        else
            return source_.optionPrice(strike, type, discount);
    }

    @Override
    protected double volatilityImpl(double strike) {
        double shiftedStrike = Math.max(strike + shift(), QL_KAHALE_EPS);
        int i = index(shiftedStrike);
        if (!interpolate_ &&
                !(i == 0 || i == rightIndex_ - leftIndex_ + 1))
            return source_.volatility(strike);
        double c = cFunctions_.get(i).value(shiftedStrike);
        double vol = 0.0;
        try {
            Option.Type type = shiftedStrike >= f_ ? Option.Type.Call : Option.Type.Put;
            vol = blackFormulaImpliedStdDev(
                    type, shiftedStrike, f_,
                    type == Option.Type.Put ? strike - f_ + c : c,
                    1.0, 0.0, Double.NaN, 1.0e-6, 100) /
                    Math.sqrt(exerciseTime());
        } catch (RuntimeException ignored) {
        }
        return vol;
    }

    private int index(double strike) {
        int i = upperBound(k_, strike) - leftIndex_;
        return Math.max(
                Math.min(i, rightIndex_ - leftIndex_ + 1), 0);
    }

    private void compute() {

        int[] afIdx = ssutils_.arbitragefreeIndices();
        leftIndex_ = afIdx[0];
        rightIndex_ = afIdx[1];

        cFunctions_.clear();
        for (int i = 0; i < rightIndex_ - leftIndex_ + 2; i++)
            cFunctions_.add(null);

        // extrapolation in the leftmost interval

        Brent brent = new Brent();
        boolean success;
        double secl = 0.0;

        do {
            success = true;
            try {
                double k1 = k_.get(leftIndex_);
                double c1 = c_.get(leftIndex_);
                double c0 = c_.get(0);
                secl = (c_.get(leftIndex_) - c_.get(0)) / (k_.get(leftIndex_) - k_.get(0));
                double sec = (c_.get(leftIndex_ + 1) - c_.get(leftIndex_)) /
                        (k_.get(leftIndex_ + 1) - k_.get(leftIndex_));
                double c1p;
                if (interpolate_)
                    c1p = (secl + sec) / 2;
                else {
                    c1p = -source_.digitalOptionPrice(k1 - source_.shift() + gap_ / 2.0,
                            Option.Type.Call, 1.0, gap_);
                    QL_REQUIRE(secl < c1p && c1p <= 0.0, "dummy");
                    // can not extrapolate so throw exception which is caught
                    // below
                }
                sHelper1 sh1 = new sHelper1(k1, c0, c1, c1p);
                double s = brent.solve(sh1, QL_KAHALE_ACC, 0.20, 0.00,
                        QL_KAHALE_SMAX); // numerical parameters
                // hardcoded here
                sh1.value(s);
                cFunction cFct1 = new cFunction(sh1.f_, s, 0.0, sh1.b_);
                cFunctions_.set(0, cFct1);
                // sanity check - in rare cases we can get digitials
                // which are not monotonic or greater than 1.0
                // due to numerical effects. Move to the next index in
                // these cases.
                double dig = digitalOptionPrice((k1 - source_.shift()) / 2.0,
                        Option.Type.Call, 1.0, gap_);
                QL_REQUIRE(dig >= -c1p && dig <= 1.0, "dummy");
                if (leftIndex_ < forcedLeftIndex_) {
                    leftIndex_++;
                    success = false;
                }
            } catch (RuntimeException e) {
                leftIndex_++;
                success = false;
            }
        } while (!success && leftIndex_ < rightIndex_);

        QL_REQUIRE(
                leftIndex_ < rightIndex_,
                "can not extrapolate to left, right index of af region reached ("
                        + rightIndex_ + ")");

        // interpolation

        double cp0 = 0.0, cp1 = 0.0;

        if (interpolate_) {

            for (int i = leftIndex_; i < rightIndex_; i++) {
                double k0 = k_.get(i);
                double k1 = k_.get(i + 1);
                double c0 = c_.get(i);
                double c1 = c_.get(i + 1);
                double sec = (c_.get(i + 1) - c_.get(i)) / (k_.get(i + 1) - k_.get(i));
                if (i == leftIndex_)
                    cp0 = leftIndex_ > 0 ? (secl + sec) / 2.0 : sec;
                double secr;
                if (i == rightIndex_ - 1)
                    secr = 0.0;
                else
                    secr = (c_.get(i + 2) - c_.get(i + 1)) / (k_.get(i + 2) - k_.get(i + 1));
                cp1 = (sec + secr) / 2.0;
                aHelper ah = new aHelper(k0, k1, c0, c1, cp0, cp1);
                double a = 0.0;
                boolean valid = false;
                try {
                    a = brent.solve(
                            ah, QL_KAHALE_ACC, 0.5 * (cp1 + (1.0 + cp0)),
                            cp1 + QL_KAHALE_EPS, 1.0 + cp0 - QL_KAHALE_EPS);
                    // numerical parameters hardcoded here
                    valid = true;
                } catch (RuntimeException e) {
                    // delete the right point of the interval where we try to
                    // interpolate
                    moneynessGrid_.remove(i + 1);
                    k_.remove(i + 1);
                    c_.remove(i + 1);
                    cFunctions_.remove(i + 1);
                    rightIndex_--;
                    i--;
                }
                if (valid) {
                    ah.value(a);
                    cFunction cFct = new cFunction(ah.f_, ah.s_, a, ah.b_);
                    cFunctions_.set(leftIndex_ > 0 ? i - leftIndex_ + 1 : 0, cFct);
                    cp0 = cp1;
                }
            }
        }

        // extrapolation of right wing

        do {
            success = true;
            try {
                double k0 = k_.get(rightIndex_);
                double c0 = c_.get(rightIndex_);
                double cp0Right;
                if (interpolate_)
                    cp0Right = 0.5 * (c_.get(rightIndex_) - c_.get(rightIndex_ - 1)) /
                            (k_.get(rightIndex_) - k_.get(rightIndex_ - 1));
                else {
                    cp0Right = -source_.digitalOptionPrice(
                            k0 - shift() - gap_ / 2.0, Option.Type.Call, 1.0, gap_);
                }
                cFunction cFct;
                if (exponentialExtrapolation_) {
                    QL_REQUIRE(-cp0Right / c0 > 0.0, "dummy"); // this is caught
                    // below
                    cFct = new cFunction(
                            -cp0Right / c0, Math.log(c0) - cp0Right / c0 * k0);
                } else {
                    sHelper sh = new sHelper(k0, c0, cp0Right);
                    double s;
                    s = brent.solve(sh, QL_KAHALE_ACC, 0.20, 0.0,
                            QL_KAHALE_SMAX); // numerical parameters
                    // hardcoded here
                    sh.value(s);
                    cFct = new cFunction(sh.f_, s, 0.0, 0.0);
                }
                cFunctions_.set(rightIndex_ - leftIndex_ + 1, cFct);
            } catch (RuntimeException e) {
                rightIndex_--;
                success = false;
            }
            if (rightIndex_ > forcedRightIndex_) {
                rightIndex_--;
                success = false;
            }
        } while (!success && rightIndex_ > leftIndex_);

        QL_REQUIRE(
                leftIndex_ < rightIndex_,
                "can not extrapolate to right, left index of af region reached ("
                        + leftIndex_ + ")");
    }

    /** {@code std::upper_bound}: first index whose value is greater than x. */
    private static int upperBound(final List<Double> values, final double x) {
        int lo = 0, hi = values.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (values.get(mid) <= x)
                lo = mid + 1;
            else
                hi = mid;
        }
        return lo;
    }
}
