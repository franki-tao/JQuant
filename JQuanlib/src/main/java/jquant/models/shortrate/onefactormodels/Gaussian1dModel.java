package jquant.models.shortrate.onefactormodels;

import jquant.Handle;
import jquant.Option;
import jquant.RelinkableHandle;
import jquant.Settings;
import jquant.StochasticProcess1D;
import jquant.cashflows.OvernightIndexedCoupon;
import jquant.indexes.IborIndex;
import jquant.indexes.SwapIndex;
import jquant.instruments.VanillaSwap;
import jquant.math.Array;
import jquant.math.ErrorFunction;
import jquant.math.interpolations.CubicInterpolation;
import jquant.models.TermStructureConsistentModel;
import jquant.patterns.LazyObject;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.M_SQRT2;
import static jquant.math.MathUtils.M_SQRTPI;
import static jquant.math.MathUtils.QL_EPSILON;

//! One factor interest rate model interface class
/*! The only methods that must be implemented by subclasses
    are the numeraire and zerobond methods for an input array
    of state variable values. The variable \f$ y \f$ is understood
    to be the standardized (zero mean, unit variance) version
    of the model's original state variable \f$ x \f$.

    \warning the variance of the state process conditional on
    \f$ x(t)=x \f$ must be independent of the value of \f$ x \f$

    <p>Ported from QuantLib {@code ql/models/shortrate/onefactormodels/gaussian1dmodel.hpp/.cpp}.
*/
public abstract class Gaussian1dModel extends LazyObject implements TermStructureConsistentModel {

    private static final double M_SQRT1_2 = 0.7071067811865475244008443621048490392848359376887;

    private final Handle<YieldTermStructure> termStructure_;

    protected StochasticProcess1D stateProcess_;
    protected Date evaluationDate_ = new Date();
    protected boolean enforcesTodaysHistoricFixings_ = false;

    // It is of great importance for performance reasons to cache underlying
    // swaps generated from indexes. In addition the indexes may only be given
    // as templates for the conventions with the tenor replaced by the actual
    // one later on.
    private static final class CachedSwapKey {
        final String indexName;
        final int fixingSerial;
        final int tenorLength;
        final Object tenorUnits;

        CachedSwapKey(final SwapIndex index, final Date fixing, final Period tenor) {
            indexName = index.name();
            fixingSerial = fixing.serialNumber();
            tenorLength = tenor.length();
            tenorUnits = tenor.units();
        }

        @Override
        public boolean equals(final Object o) {
            if (this == o)
                return true;
            if (!(o instanceof CachedSwapKey other))
                return false;
            return fixingSerial == other.fixingSerial
                    && tenorLength == other.tenorLength
                    && Objects.equals(indexName, other.indexName)
                    && Objects.equals(tenorUnits, other.tenorUnits);
        }

        @Override
        public int hashCode() {
            return Objects.hash(indexName, fixingSerial, tenorLength, tenorUnits);
        }
    }

    private final Map<CachedSwapKey, VanillaSwap> swapCache_ = new HashMap<>();

    // we let derived classes register with the termstructure
    protected Gaussian1dModel(final Handle<YieldTermStructure> yieldTermStructure) {
        termStructure_ = yieldTermStructure;
        registerWith(Settings.instance.evaluationDate());
    }

    @Override
    public Handle<YieldTermStructure> termStructure() {
        return termStructure_;
    }

    public StochasticProcess1D stateProcess() {
        QL_REQUIRE(stateProcess_ != null, "state process not set");
        return stateProcess_;
    }

    protected abstract double numeraireImpl(double t, double y, final Handle<YieldTermStructure> yts);

    protected abstract double zerobondImpl(double T, double t, double y,
                                           final Handle<YieldTermStructure> yts);

    @Override
    protected void performCalculations() {
        evaluationDate_ = Settings.instance.evaluationDate().Date();
        enforcesTodaysHistoricFixings_ =
                Settings.instance.enforcesTodaysHistoricFixings();
    }

    protected void generateArguments() {
        calculate();
        notifyObservers();
    }

    private static Handle<YieldTermStructure> emptyHandle() {
        return new RelinkableHandle<>();
    }

    private static boolean empty(final Handle<YieldTermStructure> h) {
        return h == null || h.empty();
    }

    private static boolean emptyDate(final Date d) {
        return d == null || TimeUtils.equals(d, new Date());
    }

    // retrieve underlying swap from cache if possible, otherwise
    // create it and store it in the cache
    protected VanillaSwap underlyingSwap(final SwapIndex index,
                                         final Date expiry,
                                         final Period tenor) {
        CachedSwapKey k = new CachedSwapKey(index, expiry, tenor);
        VanillaSwap i = swapCache_.get(k);
        if (i == null) {
            VanillaSwap underlying = index.clone(tenor).underlyingSwap(expiry);
            swapCache_.put(k, underlying);
            return underlying;
        }
        return i;
    }

    //! \name Model interface
    //@{
    public double numeraire(final double t,
                            final double y,
                            final Handle<YieldTermStructure> yts) {
        return numeraireImpl(t, y, yts);
    }

    public double numeraire(final double t, final double y) {
        return numeraire(t, y, emptyHandle());
    }

    public double numeraire(final double t) {
        return numeraire(t, 0.0, emptyHandle());
    }

    public double zerobond(final double T,
                           final double t,
                           final double y,
                           final Handle<YieldTermStructure> yts) {
        return zerobondImpl(T, t, y, yts);
    }

    public double zerobond(final double T, final double t, final double y) {
        return zerobond(T, t, y, emptyHandle());
    }

    public double zerobond(final double T, final double t) {
        return zerobond(T, t, 0.0, emptyHandle());
    }

    public double zerobond(final double T) {
        return zerobond(T, 0.0, 0.0, emptyHandle());
    }

    public double numeraire(final Date referenceDate,
                            final double y,
                            final Handle<YieldTermStructure> yts) {
        return numeraire(termStructure_.currentLink().timeFromReference(referenceDate), y, yts);
    }

    public double numeraire(final Date referenceDate, final double y) {
        return numeraire(referenceDate, y, emptyHandle());
    }

    public double numeraire(final Date referenceDate) {
        return numeraire(referenceDate, 0.0, emptyHandle());
    }

    public double zerobond(final Date maturity,
                           final Date referenceDate,
                           final double y,
                           final Handle<YieldTermStructure> yts) {
        return zerobond(termStructure_.currentLink().timeFromReference(maturity),
                !emptyDate(referenceDate)
                        ? termStructure_.currentLink().timeFromReference(referenceDate)
                        : 0.0,
                y, yts);
    }

    public double zerobond(final Date maturity, final Date referenceDate, final double y) {
        return zerobond(maturity, referenceDate, y, emptyHandle());
    }

    public double zerobond(final Date maturity, final Date referenceDate) {
        return zerobond(maturity, referenceDate, 0.0, emptyHandle());
    }

    public double zerobond(final Date maturity) {
        return zerobond(maturity, new Date(), 0.0, emptyHandle());
    }

    public double zerobondOption(final Option.Type type,
                                 final Date expiry,
                                 final Date valueDate,
                                 final Date maturity,
                                 final double strike,
                                 final Date referenceDate,
                                 final double y,
                                 final Handle<YieldTermStructure> yts,
                                 final double yStdDevs,
                                 final int yGridPoints,
                                 final boolean extrapolatePayoff,
                                 final boolean flatPayoffExtrapolation) {
        calculate();

        double fixingTime = termStructure_.currentLink().timeFromReference(expiry);
        double referenceTime = emptyDate(referenceDate)
                ? 0.0
                : termStructure_.currentLink().timeFromReference(referenceDate);

        Array yg = yGrid(yStdDevs, yGridPoints, fixingTime, referenceTime, y);
        Array z = yGrid(yStdDevs, yGridPoints);

        Array p = new Array(yg.size(), 0.0);

        for (int i = 0; i < yg.size(); i++) {
            double expValDsc = zerobond(valueDate, expiry, yg.get(i), yts);
            double discount = zerobond(maturity, expiry, yg.get(i), yts) / expValDsc;
            p.set(i, Math.max((type == Option.Type.Call ? 1.0 : -1.0)
                            * (discount - strike), 0.0)
                    / numeraire(fixingTime, yg.get(i), yts) * expValDsc);
        }

        double[] zValues = z.toArray();
        double[] pValues = p.toArray();
        CubicInterpolation payoff =
                new CubicInterpolation(zValues, pValues,
                        CubicInterpolation.DerivativeApprox.Spline, true,
                        CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                        CubicInterpolation.BoundaryCondition.Lagrange, 0.0);

        double price = 0.0;
        for (int i = 0; i < z.size() - 1; i++) {
            price += gaussianShiftedPolynomialIntegral(
                    0.0, payoff.cCoefficients().get(i), payoff.bCoefficients().get(i),
                    payoff.aCoefficients().get(i), p.get(i), z.get(i), z.get(i), z.get(i + 1));
        }
        if (extrapolatePayoff) {
            if (flatPayoffExtrapolation) {
                price += gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(z.size() - 2), z.get(z.size() - 2),
                        z.get(z.size() - 1), 100.0);
                price += gaussianShiftedPolynomialIntegral(0.0, 0.0, 0.0, 0.0, p.get(0),
                        z.get(0), -100.0, z.get(0));
            } else {
                if (type == Option.Type.Call)
                    price += gaussianShiftedPolynomialIntegral(
                            0.0, payoff.cCoefficients().get(z.size() - 2),
                            payoff.bCoefficients().get(z.size() - 2),
                            payoff.aCoefficients().get(z.size() - 2), p.get(z.size() - 2),
                            z.get(z.size() - 2), z.get(z.size() - 1), 100.0);
                if (type == Option.Type.Put)
                    price += gaussianShiftedPolynomialIntegral(
                            0.0, payoff.cCoefficients().get(0), payoff.bCoefficients().get(0),
                            payoff.aCoefficients().get(0), p.get(0), z.get(0), -100.0, z.get(0));
            }
        }

        return numeraire(referenceTime, y, yts) * price;
    }

    public double zerobondOption(final Option.Type type,
                                 final Date expiry,
                                 final Date valueDate,
                                 final Date maturity,
                                 final double strike,
                                 final Date referenceDate,
                                 final double y,
                                 final Handle<YieldTermStructure> yts) {
        return zerobondOption(type, expiry, valueDate, maturity, strike,
                referenceDate, y, yts, 7.0, 64, true, false);
    }

    public double zerobondOption(final Option.Type type,
                                 final Date expiry,
                                 final Date valueDate,
                                 final Date maturity,
                                 final double strike,
                                 final Date referenceDate,
                                 final double y) {
        return zerobondOption(type, expiry, valueDate, maturity, strike,
                referenceDate, y, emptyHandle());
    }

    public double zerobondOption(final Option.Type type,
                                 final Date expiry,
                                 final Date valueDate,
                                 final Date maturity,
                                 final double strike) {
        return zerobondOption(type, expiry, valueDate, maturity, strike,
                new Date(), 0.0, emptyHandle());
    }

    public double forwardRate(final Date fixing,
                              final Date referenceDate,
                              final double y,
                              final IborIndex iborIdx) {
        QL_REQUIRE(iborIdx != null, "no ibor index given");

        calculate();

        if (TimeUtils.leq(fixing,
                evaluationDate_.add(enforcesTodaysHistoricFixings_ ? 0 : -1)))
            return iborIdx.fixing(fixing, false);

        Handle<YieldTermStructure> yts = iborIdx.forwardingTermStructure();

        Date valueDate = iborIdx.valueDate(fixing);
        Date endDate = iborIdx.maturityDate(valueDate);
        double dcf = iborIdx.dayCounter().yearFraction(valueDate, endDate);

        return (zerobond(valueDate, referenceDate, y, yts)
                - zerobond(endDate, referenceDate, y, yts))
                / (dcf * zerobond(endDate, referenceDate, y, yts));
    }

    public double forwardRate(final Date fixing, final Date referenceDate, final double y) {
        return forwardRate(fixing, referenceDate, y, null);
    }

    public double compoundedRate(final OvernightIndexedCoupon coupon,
                                 final Date referenceDate,
                                 final double y,
                                 final Handle<YieldTermStructure> yts) {
        calculate();

        final boolean observationShift =
                coupon.applyObservationShift() && coupon.fixingDays() > 0;
        final java.util.List<Date> rateDates =
                observationShift ? coupon.valueDates() : coupon.interestDates();
        final Date rateStart = rateDates.get(0);
        final Date rateEnd = rateDates.get(rateDates.size() - 1);
        final double rateAccrualTime =
                coupon.index().dayCounter().yearFraction(rateStart, rateEnd);
        final Handle<YieldTermStructure> projectionCurve =
                empty(yts) ? termStructure_ : yts;
        final double compounding =
                TimeUtils.less(rateStart, referenceDate)
                        ? projectionCurve.currentLink().discount(rateStart, true)
                        / projectionCurve.currentLink().discount(referenceDate, true)
                        : zerobond(rateStart, referenceDate, y, yts);
        return (compounding / zerobond(rateEnd, referenceDate, y, yts) - 1.0)
                / rateAccrualTime;
    }

    public double compoundedRate(final OvernightIndexedCoupon coupon,
                                 final Date referenceDate,
                                 final double y) {
        return compoundedRate(coupon, referenceDate, y, emptyHandle());
    }

    public double swapRate(final Date fixing,
                           final Period tenor,
                           final Date referenceDate,
                           final double y,
                           final SwapIndex swapIdx) {
        QL_REQUIRE(swapIdx != null, "no swap index given");

        calculate();

        if (TimeUtils.leq(fixing,
                evaluationDate_.add(enforcesTodaysHistoricFixings_ ? 0 : -1)))
            return swapIdx.fixing(fixing, false);

        Handle<YieldTermStructure> ytsf = swapIdx.iborIndex().forwardingTermStructure();
        Handle<YieldTermStructure> ytsd = swapIdx.discountingTermStructure();

        VanillaSwap underlying = underlyingSwap(swapIdx, fixing, tenor);

        jquant.time.Schedule sched = underlying.fixedSchedule();
        // Java has no OvernightIndexedSwapIndex; the floating schedule is the
        // right one for the (non-OIS) swap indexes used here.
        jquant.time.Schedule floatSched = underlying.floatingSchedule();

        double annuity = swapAnnuity(fixing, tenor, referenceDate, y, swapIdx);
        double floatleg = 0.0;
        if (empty(ytsf) && empty(ytsd)) { // simple 100-formula can be used only
                                          // in one curve setup
            floatleg = (zerobond(sched.dates().get(0), referenceDate, y)
                    - zerobond(sched.calendar().adjust(sched.dates().get(sched.dates().size() - 1),
                            underlying.paymentConvention()),
                    referenceDate, y));
        } else {
            for (int i = 1; i < floatSched.size(); i++) {
                floatleg += (zerobond(floatSched.date(i - 1), referenceDate, y, ytsf)
                        / zerobond(floatSched.date(i), referenceDate, y, ytsf) - 1.0)
                        * zerobond(floatSched.calendar().adjust(floatSched.date(i),
                                underlying.paymentConvention()),
                        referenceDate, y, ytsd);
            }
        }
        return floatleg / annuity;
    }

    public double swapRate(final Date fixing, final Period tenor,
                           final Date referenceDate, final double y) {
        return swapRate(fixing, tenor, referenceDate, y, null);
    }

    public double swapAnnuity(final Date fixing,
                              final Period tenor,
                              final Date referenceDate,
                              final double y,
                              final SwapIndex swapIdx) {
        QL_REQUIRE(swapIdx != null, "no swap index given");

        calculate();

        Handle<YieldTermStructure> ytsd = swapIdx.discountingTermStructure();

        VanillaSwap underlying = underlyingSwap(swapIdx, fixing, tenor);

        jquant.time.Schedule sched = underlying.fixedSchedule();

        double annuity = 0.0;
        for (int j = 1; j < sched.size(); j++) {
            annuity += zerobond(sched.calendar().adjust(sched.date(j),
                            underlying.paymentConvention()),
                    referenceDate, y, ytsd)
                    * swapIdx.dayCounter().yearFraction(sched.date(j - 1), sched.date(j));
        }
        return annuity;
    }

    public double swapAnnuity(final Date fixing, final Period tenor,
                              final Date referenceDate, final double y) {
        return swapAnnuity(fixing, tenor, referenceDate, y, null);
    }

    /*! Computes the integral
    \f[ {2\pi}^{-0.5} \int_{a}^{b} p(x) \exp{-0.5*x*x} \mathrm{d}x \f]
    with
    \f[ p(x) = ax^4+bx^3+cx^2+dx+e \f].
    */
    public static double gaussianPolynomialIntegral(
            final double a, final double b, final double c, final double d,
            final double e, final double y0, final double y1) {
        final double aa = 4.0 * a, ba = 2.0 * M_SQRT2 * b, ca = 2.0 * c,
                da = M_SQRT2 * d;
        final double x0 = y0 * M_SQRT1_2, x1 = y1 * M_SQRT1_2;
        final ErrorFunction erf = new ErrorFunction();
        return (0.125 * (3.0 * aa + 2.0 * ca + 4.0 * e) * erf.value(x1)
                - 1.0 / (4.0 * M_SQRTPI) * Math.exp(-x1 * x1)
                * (2.0 * aa * x1 * x1 * x1 + 3.0 * aa * x1
                + 2.0 * ba * (x1 * x1 + 1.0) + 2.0 * ca * x1 + 2.0 * da))
                - (0.125 * (3.0 * aa + 2.0 * ca + 4.0 * e) * erf.value(x0)
                - 1.0 / (4.0 * M_SQRTPI) * Math.exp(-x0 * x0)
                * (2.0 * aa * x0 * x0 * x0 + 3.0 * aa * x0
                + 2.0 * ba * (x0 * x0 + 1.0) + 2.0 * ca * x0 + 2.0 * da));
    }

    /*! Computes the integral
    \f[ {2\pi}^{-0.5} \int_{a}^{b} p(x) \exp{-0.5*x*x} \mathrm{d}x \f]
    with
    \f[ p(x) = a(x-h)^4+b(x-h)^3+c(x-h)^2+d(x-h)+e \f].
    */
    public static double gaussianShiftedPolynomialIntegral(
            final double a, final double b, final double c, final double d,
            final double e, final double h, final double x0, final double x1) {
        return gaussianPolynomialIntegral(
                a, -4.0 * a * h + b, 6.0 * a * h * h - 3.0 * b * h + c,
                -4.0 * a * h * h * h + 3.0 * b * h * h - 2.0 * c * h + d,
                a * h * h * h * h - b * h * h * h + c * h * h - d * h + e, x0, x1);
    }

    /*! Generates a grid of values for the standardized state variable \f$ y \f$
       at time \f$ T \f$ conditional on \f$ y(t)=y \f$, covering yStdDevs
       standard deviations consisting of 2*gridPoints+1 points */
    public Array yGrid(final double stdDevs, final int gridPoints,
                       final double T, final double t, final double y) {
        // we use that the standard deviation is independent of $x$ here !
        QL_REQUIRE(stateProcess_ != null, "state process not set");

        Array result = new Array(2 * gridPoints + 1, 0.0);

        double x_t, e_0_t, e_t_T, stdDev_0_t, stdDev_t_T;
        double stdDev_0_T = stateProcess_.stdDeviation(0.0, 0.0, T);
        double e_0_T = stateProcess_.expectation(0.0, 0.0, T);

        if (t < QL_EPSILON) {
            stdDev_t_T = stdDev_0_T;
            e_t_T = e_0_T;
        } else {
            stdDev_0_t = stateProcess_.stdDeviation(0.0, 0.0, t);
            stdDev_t_T = stateProcess_.stdDeviation(t, 0.0, T - t);
            e_0_t = stateProcess_.expectation(0.0, 0.0, t);
            x_t = y * stdDev_0_t + e_0_t;
            e_t_T = stateProcess_.expectation(t, x_t, T - t);
        }

        double h = stdDevs / ((double) gridPoints);

        for (int j = -gridPoints; j <= gridPoints; j++) {
            result.set(j + gridPoints,
                    (e_t_T + stdDev_t_T * ((double) j) * h - e_0_T) / stdDev_0_T);
        }

        return result;
    }

    public Array yGrid(final double stdDevs, final int gridPoints) {
        return yGrid(stdDevs, gridPoints, 1.0, 0.0, 0.0);
    }

    public Array yGrid(final double stdDevs, final int gridPoints,
                       final double T, final double t) {
        return yGrid(stdDevs, gridPoints, T, t, 0.0);
    }
}
