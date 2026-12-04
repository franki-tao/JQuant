package jquant.models.shortrate.onefactormodels;

import jquant.Lattice;
import jquant.Option;
import jquant.TimeGrid;
import jquant.math.Array;
import jquant.math.distributions.NonCentralCumulativeChiSquareDistribution;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.PositiveConstraint;
import jquant.math.optimization.impl.ConstraintImpl;
import jquant.methods.lattices.TrinomialTree;
import jquant.models.ConstantParameter;
import jquant.models.Parameter;
import jquant.models.shortrate.OneFactorAffineModel;
import jquant.models.shortrate.OneFactorModel;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.processes.CoxIngersollRossProcess;

import java.util.HashSet;
import java.util.Set;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.QL_EPSILON;

//! Cox-Ingersoll-Ross model class.
/*! This class implements the Cox-Ingersoll-Ross model defined by
    \f[
        dr(t) = k(\theta - r(t))dt + \sigma \sqrt{r(t)} dW(t)
    \f]

    \bug this class was not tested enough to guarantee
         its functionality.

    \ingroup shortrate
*/
public class CoxIngersollRoss extends OneFactorAffineModel {

    //! %Dynamics of the short-rate under the Cox-Ingersoll-Ross model
    /*! The short-rate is simulated directly using the Quadratic Exponential
        discretization scheme as described in Leif Andersen,
        Efficient Simulation of the Heston Stochastic Volatility Model.
    */
    public static class Dynamics extends OneFactorModel.ShortRateDynamics {
        public Dynamics(double theta, double k, double sigma, double x0) {
            super(new CoxIngersollRossProcess(k, sigma, x0, theta));
        }

        @Override
        public double variable(double t, double r) {
            return r;
        }

        @Override
        public double shortRate(double t, double y) {
            return y;
        }
    }

    private static class VolatilityConstraint extends Constraint {
        private static class Impl extends ConstraintImpl {
            private final double k_, theta_;

            Impl(double k, double theta) {
                k_ = k;
                theta_ = theta;
            }

            @Override
            public boolean test(final Array params) {
                double sigma = params.get(0);
                return (sigma > 0.0) && (sigma * sigma < 2.0 * k_ * theta_);
            }
        }

        VolatilityConstraint(double k, double theta) {
            super(new Impl(k, theta));
        }
    }

    protected Parameter theta_;
    protected Parameter k_;
    protected Parameter sigma_;
    protected Parameter r0_;
    private final Set<Observer> observers_ = new HashSet<>();
    private final Set<Observable> registeredObservables_ = new HashSet<>();

    public CoxIngersollRoss(double r0,
                            double theta,
                            double k,
                            double sigma,
                            boolean withFellerConstraint) {
        super(4);
        // Official binds the parameters by reference; store them in
        // arguments_ as HestonModel does so that calibration can see them.
        arguments_.set(0, theta_ = new ConstantParameter(theta, new PositiveConstraint()));
        arguments_.set(1, k_ = new ConstantParameter(k, new PositiveConstraint()));
        if (withFellerConstraint)
            arguments_.set(2, sigma_ = new ConstantParameter(
                    sigma, new VolatilityConstraint(k, theta)));
        else
            arguments_.set(2, sigma_ = new ConstantParameter(
                    sigma, new PositiveConstraint()));
        arguments_.set(3, r0_ = new ConstantParameter(r0, new PositiveConstraint()));
    }

    public CoxIngersollRoss(double r0, double theta, double k, double sigma) {
        this(r0, theta, k, sigma, true);
    }

    public CoxIngersollRoss() {
        this(0.05, 0.1, 0.1, 0.1, true);
    }

    @Override
    public OneFactorModel.ShortRateDynamics dynamics() {
        return new Dynamics(theta(), k(), sigma(), x0());
    }

    @Override
    protected double A(double t, double T) {
        double sigma2 = sigma() * sigma();
        double h = Math.sqrt(k() * k() + 2.0 * sigma2);
        double numerator = 2.0 * h * Math.exp(0.5 * (k() + h) * (T - t));
        double denominator = 2.0 * h + (k() + h) * (Math.exp((T - t) * h) - 1.0);
        double value = Math.log(numerator / denominator) * 2.0 * k() * theta() / sigma2;
        return Math.exp(value);
    }

    @Override
    protected double B(double t, double T) {
        double h = Math.sqrt(k() * k() + 2.0 * sigma() * sigma());
        double temp = Math.exp((T - t) * h) - 1.0;
        double numerator = 2.0 * temp;
        double denominator = 2.0 * h + (k() + h) * temp;
        return numerator / denominator;
    }

    @Override
    public double discountBondOption(Option.Type type, double strike,
                                     double t, double s) {
        QL_REQUIRE(strike > 0.0, "strike must be positive");
        double discountT = discountBond(0.0, t, x0());
        double discountS = discountBond(0.0, s, x0());

        if (t < QL_EPSILON) {
            switch (type) {
                case Call:
                    return Math.max(discountS - strike, 0.0);
                case Put:
                    return Math.max(strike - discountS, 0.0);
                default:
                    QL_FAIL("unsupported option type");
                    return 0.0;
            }
        }

        double sigma2 = sigma() * sigma();
        double h = Math.sqrt(k() * k() + 2.0 * sigma2);
        double b = B(t, s);

        double rho = 2.0 * h / (sigma2 * (Math.exp(h * t) - 1.0));
        double psi = (k() + h) / sigma2;

        double df = 4.0 * k() * theta() / sigma2;
        double ncps = 2.0 * rho * rho * x0() * Math.exp(h * t) / (rho + psi + b);
        double ncpt = 2.0 * rho * rho * x0() * Math.exp(h * t) / (rho + psi);

        NonCentralCumulativeChiSquareDistribution chis =
                new NonCentralCumulativeChiSquareDistribution(df, ncps);
        NonCentralCumulativeChiSquareDistribution chit =
                new NonCentralCumulativeChiSquareDistribution(df, ncpt);

        double z = Math.log(A(t, s) / strike) / b;
        double call = discountS * chis.value(2.0 * z * (rho + psi + b))
                - strike * discountT * chit.value(2.0 * z * (rho + psi));

        if (type == Option.Type.Call)
            return call;
        else
            return call - discountS + strike * discountT;
    }

    @Override
    public Lattice tree(final TimeGrid grid) {
        TrinomialTree trinomial = new TrinomialTree(dynamics().process(), grid, true);
        return new ShortRateTree(trinomial, dynamics(), grid);
    }

    protected double theta() {
        return theta_.value(0.0);
    }

    protected double k() {
        return k_.value(0.0);
    }

    protected double sigma() {
        return sigma_.value(0.0);
    }

    protected double x0() {
        return r0_.value(0.0);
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
}
