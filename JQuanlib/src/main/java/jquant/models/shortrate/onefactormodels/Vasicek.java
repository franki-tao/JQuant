package jquant.models.shortrate.onefactormodels;

import jquant.Option;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.PositiveConstraint;
import jquant.models.ConstantParameter;
import jquant.models.Parameter;
import jquant.models.shortrate.OneFactorAffineModel;
import jquant.models.shortrate.OneFactorModel;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.processes.OrnsteinUhlenbeckProcess;

import java.util.HashSet;
import java.util.Set;

import static jquant.math.MathUtils.QL_EPSILON;
import static jquant.pricingengines.BlackFormula.blackFormula;

//! %Vasicek model class
/*! This class implements the Vasicek model defined by
    \f[
        dr_t = a(b - r_t)dt + \sigma dW_t ,
    \f]
    where \f$ a \f$, \f$ b \f$ and \f$ \sigma \f$ are constants;
    a risk premium \f$ \lambda \f$ can also be specified.

    \ingroup shortrate
*/
public class Vasicek extends OneFactorAffineModel {
    //! Short-rate dynamics in the %Vasicek model
    /*! The short-rate follows an Ornstein-Uhlenbeck process with mean
        \f$ b \f$.
    */
    private static class Dynamics extends OneFactorModel.ShortRateDynamics {
        private double b_;

        public Dynamics(double a, double b, double sigma, double r0) {
            super(new OrnsteinUhlenbeckProcess(a, sigma, r0, -b));
            b_ = b;
        }

        @Override
        public double variable(double t, double r) {
            return r - b_;
        }

        @Override
        public double shortRate(double t, double x) {
            return x + b_;
        }
    }

    protected double r0_;
    protected Parameter a_;
    protected Parameter b_;
    protected Parameter sigma_;
    protected Parameter lambda_;
    private final Set<Observer> observers_ = new HashSet<>();
    private final Set<Observable> registeredObservables_ = new HashSet<>();

    /**
     * 构造函数
     *
     * @param r0     0.05
     * @param a      0.1
     * @param b      0.05
     * @param sigma  0.01
     */
    public Vasicek(double r0, double a, double b, double sigma) {
        this(r0, a, b, sigma, 0.0);
    }

    /**
     * 构造函数
     *
     * @param r0     0.05
     * @param a      0.1
     * @param b      0.05
     * @param sigma  0.01
     * @param lambda 0.0
     */
    public Vasicek(double r0, double a, double b, double sigma, double lambda) {
        super(4);
        r0_ = r0;
        // Official binds the parameters by reference; Java rebinding a field
        // would leave the placeholders in arguments_.  Store the concrete
        // parameters there as well, as HestonModel does, so that params(),
        // setParams() and the calibration see them.
        arguments_.set(0, a_ = new ConstantParameter(a, new PositiveConstraint()));
        arguments_.set(1, b_ = new ConstantParameter(b, new NoConstraint()));
        arguments_.set(2, sigma_ = new ConstantParameter(sigma, new PositiveConstraint()));
        arguments_.set(3, lambda_ = new ConstantParameter(lambda, new NoConstraint()));
    }

    // (1 - exp(-x))/x, accurate for small x as well
    private static double oneMinusExpOverX(double x) {
        return x == 0.0 ? 1.0 : -Math.expm1(-x) / x;
    }

    // The two functions
    //   phi(x) = (exp(-x) - 1 + x)/x^2
    //   h(x)   = (4 exp(-x) - exp(-2x) - 3 + 2x)/x^3
    // appear in the exponent of A. Their closed forms cancel
    // catastrophically for small x, so we use the Taylor series
    //   phi(x) = sum_k (k+3) p_k
    //   h(x)   = sum_k (2^(k+3) - 4) p_k
    // with p_k = (-x)^k/(k+3)!, which converges quickly and
    // without significant cancellation for |x| < 1.
    private static double[] phiAndH(double x) {
        double phi, h;
        if (Math.abs(x) < 1.0) {
            double p = 1.0 / 6.0;
            double twoPower = 8.0;
            phi = h = 0.0;
            for (int k = 0; k < 40; ++k) {
                final double hTerm = (twoPower - 4.0) * p;
                phi += (k + 3.0) * p;
                h += hTerm;
                if (Math.abs(hTerm) <= QL_EPSILON * Math.abs(h))
                    break;
                p *= -x / (k + 4.0);
                twoPower *= 2.0;
            }
        } else {
            final double e1 = Math.expm1(-x);
            final double e2 = Math.expm1(-2.0 * x);
            phi = (e1 + x) / (x * x);
            h = (4.0 * e1 - e2 + 2.0 * x) / (x * x * x);
        }
        return new double[]{phi, h};
    }

    @Override
    public double discountBondOption(Option.Type type, double strike, double maturity, double bondMaturity) {
        double v;
        if (Math.abs(maturity) < QL_EPSILON) {
            v = 0.0;
        } else {
            // 0.5*(1 - exp(-2*a*maturity))/a
            final double variance = maturity * oneMinusExpOverX(2.0 * a() * maturity);
            v = sigma() * B(maturity, bondMaturity) * Math.sqrt(variance);
        }
        double f = discountBond(0.0, bondMaturity, r0_);
        double k = discountBond(0.0, maturity, r0_) * strike;

        return blackFormula(type, k, f, v, 1.0, 0);
    }

    @Override
    public double discountBondOption(Option.Type type, double strike, double maturity,
                                     double bondStart, double bondMaturity) {
        return discountBondOption(type, strike, maturity, bondMaturity);
    }

    public OneFactorModel.ShortRateDynamics dynamics() {
        return new Dynamics(a(), b(), sigma(), r0_);
    }

    public double a() {
        return a_.value(0.0);
    }

    public double b() {
        return b_.value(0.0);
    }

    public double lambda() {
        return lambda_.value(0.0);
    }

    public double sigma() {
        return sigma_.value(0.0);
    }

    public double r0() {
        return r0_;
    }

    @Override
    protected void generateArguments() {
    }

    @Override
    public void registerObserver(Observer o) {
        observers_.add(o);
    }

    @Override
    public void unregisterObserver(Observer o) {
        observers_.remove(o);
    }

    @Override
    public void notifyObservers() {
        if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
            ObservableSettings.getInstance().registerDeferred(observers_);
        } else {
            for (Observer observer : Set.copyOf(observers_)) {
                observer.update();
            }
        }
    }

    @Override
    public void registerWith(Observable observable) {
        if (observable != null) {
            observable.registerObserver(this);
            registeredObservables_.add(observable);
        }
    }

    @Override
    public void unregisterWith(Observable observable) {
        if (observable != null) {
            observable.unregisterObserver(this);
            registeredObservables_.remove(observable);
        }
    }

    @Override
    public void unregisterWithAll() {
        for (Observable observable : registeredObservables_) {
            observable.unregisterObserver(this);
        }
        registeredObservables_.clear();
    }

    @Override
    protected double A(double t, double T) {
        // A(t,T) = exp((b + lambda*sigma/a - sigma^2/(2a^2))*(B - tau)
        //               - sigma^2*B^2/(4a))
        // rewritten as exp(-(a*b + lambda*sigma)*tau^2*phi(a*tau)
        //                  + sigma^2*tau^3*h(a*tau)/4),
        // which is free of cancellation and has the correct limit
        // for a -> 0.
        final double tau = T - t;
        final double sigma2 = sigma() * sigma();
        final double[] phiAndH = phiAndH(a() * tau);
        return Math.exp(-(a() * b() + lambda() * sigma()) * tau * tau * phiAndH[0]
                + 0.25 * sigma2 * tau * tau * tau * phiAndH[1]);
    }

    @Override
    protected double B(double t, double T) {
        final double tau = T - t;
        return tau * oneMinusExpOverX(a() * tau);
    }
}
