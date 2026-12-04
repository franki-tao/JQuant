package jquant.models.shortrate.onefactormodels;

import jquant.Handle;
import jquant.Lattice;
import jquant.Option;
import jquant.TimeGrid;
import jquant.math.Array;
import jquant.math.distributions.NonCentralCumulativeChiSquareDistribution;
import jquant.methods.lattices.TrinomialTree;
import jquant.models.Parameter;
import jquant.models.TermStructureConsistentModel;
import jquant.models.TermStructureFittingParameter;
import jquant.models.shortrate.OneFactorModel;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Frequency;

import static jquant.Compounding.Continuous;
import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.QL_EPSILON;

//! Extended Cox-Ingersoll-Ross model class.
/*! This class implements the extended Cox-Ingersoll-Ross model
    defined by
    \f[
        r(t) = \varphi(t)+y(t)
    \f]
    where \f$ \varphi(t) \f$ is the deterministic time-dependent
    parameter used for term-structure fitting and \f$ y_t \f$ is a standard CIR process.

    \bug this class was not tested enough to guarantee
         its functionality.

    \ingroup shortrate
*/
public class ExtendedCoxIngersollRoss extends CoxIngersollRoss
        implements TermStructureConsistentModel {

    //! Short-rate dynamics in the extended Cox-Ingersoll-Ross model
    /*! The short-rate is here
        \f[
            r(t) = \varphi(t) + y(t)
        \f]
        where \f$ \varphi(t) \f$ is the deterministic time-dependent
        parameter used for term-structure fitting and \f$ y_t \f$ is a standard CIR process
        with dynamics
        \f[
            dy(t)=k(\theta-y(t))dt+\sigma \sqrt{y(t)}dW(t)
        \f]
    */
    private static class Dynamics extends CoxIngersollRoss.Dynamics {
        private final Parameter phi_;

        Dynamics(Parameter phi, double theta, double k, double sigma, double x0) {
            super(theta, k, sigma, x0);
            phi_ = phi;
        }

        @Override
        public double variable(double t, double r) {
            return r - phi_.value(t);
        }

        @Override
        public double shortRate(double t, double y) {
            return y + phi_.value(t);
        }
    }

    //! Analytical term-structure fitting parameter \f$ \varphi(t) \f$.
    /*! \f$ \varphi(t) \f$ is analytically defined by
        \f[
            \varphi(t) = f(t) -
                         \frac{2k\theta(e^{th}-1)}{2h+(k+h)(e^{th}-1)} -
                         \frac{4 x_0 h^2 e^{th}}{(2h+(k+h)(e^{th}-1))^1},
        \f]
        where \f$ f(t) \f$ is the instantaneous forward rate at \f$ t \f$
        and \f$ h = \sqrt{k^2 + 2\sigma^2} \f$.
    */
    private static class FittingParameter extends TermStructureFittingParameter {
        private static class Impl extends Parameter.Impl {
            private final Handle<YieldTermStructure> termStructure_;
            private final double theta_, k_, sigma_, x0_;

            Impl(Handle<YieldTermStructure> termStructure,
                 double theta, double k, double sigma, double x0) {
                termStructure_ = termStructure;
                theta_ = theta;
                k_ = k;
                sigma_ = sigma;
                x0_ = x0;
            }

            @Override
            public double value(final Array ignored, double t) {
                double forwardRate = termStructure_.getValue()
                        .forwardRate(t, t, Continuous, Frequency.NO_FREQUENCY, false).rate();
                double h = Math.sqrt(k_ * k_ + 2.0 * sigma_ * sigma_);
                double expth = Math.exp(t * h);
                double temp = 2.0 * h + (k_ + h) * (expth - 1.0);
                return forwardRate
                        - 2.0 * k_ * theta_ * (expth - 1.0) / temp
                        - x0_ * 4.0 * h * h * expth / (temp * temp);
            }
        }

        FittingParameter(final Handle<YieldTermStructure> termStructure,
                         double theta, double k, double sigma, double x0) {
            super(new Impl(termStructure, theta, k, sigma, x0));
        }
    }

    private Parameter phi_;
    private final Handle<YieldTermStructure> termStructure_;

    public ExtendedCoxIngersollRoss(final Handle<YieldTermStructure> termStructure) {
        this(termStructure, 0.1, 0.1, 0.1, 0.05, true);
    }

    public ExtendedCoxIngersollRoss(final Handle<YieldTermStructure> termStructure,
                                    double theta, double k, double sigma, double x0) {
        this(termStructure, theta, k, sigma, x0, true);
    }

    public ExtendedCoxIngersollRoss(final Handle<YieldTermStructure> termStructure,
                                    double theta, double k, double sigma, double x0,
                                    boolean withFellerConstraint) {
        super(x0, theta, k, sigma, withFellerConstraint);
        termStructure_ = termStructure;
        ExtendedCoxIngersollRoss.this.generateArguments();
        registerWith(termStructure.get());
    }

    @Override
    public Lattice tree(final TimeGrid grid) {
        TermStructureFittingParameter phi = new TermStructureFittingParameter(termStructure());
        Dynamics numericDynamics = new Dynamics(phi, theta(), k(), sigma(), x0());

        TrinomialTree trinomial = new TrinomialTree(
                numericDynamics.process(), grid, true);

        TermStructureFittingParameter.NumericalImpl impl =
                (TermStructureFittingParameter.NumericalImpl) phi.implementation();

        return new ShortRateTree(trinomial, numericDynamics, impl, grid);
    }

    @Override
    public OneFactorModel.ShortRateDynamics dynamics() {
        return new Dynamics(phi_, theta(), k(), sigma(), x0());
    }

    @Override
    protected double A(double t, double s) {
        double pt = termStructure().currentLink().discount(t, false);
        double ps = termStructure().currentLink().discount(s, false);
        return super.A(t, s) * Math.exp(B(t, s) * phi_.value(t))
                * (ps * super.A(0.0, t) * Math.exp(-B(0.0, t) * x0()))
                / (pt * super.A(0.0, s) * Math.exp(-B(0.0, s) * x0()));
    }

    @Override
    public double discountBondOption(Option.Type type, double strike,
                                     double t, double s) {
        QL_REQUIRE(strike > 0.0, "strike must be positive");

        double discountT = termStructure().currentLink().discount(t, false);
        double discountS = termStructure().currentLink().discount(s, false);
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
        double r0 = termStructure().currentLink()
                .forwardRate(0.0, 0.0, Continuous, Frequency.NO_FREQUENCY, false).rate();
        double b = B(t, s);

        double rho = 2.0 * h / (sigma2 * (Math.exp(h * t) - 1.0));
        double psi = (k() + h) / sigma2;

        double df = 4.0 * k() * theta() / sigma2;
        double ncps = 2.0 * rho * rho * (r0 - phi_.value(0.0)) * Math.exp(h * t)
                / (rho + psi + b);
        double ncpt = 2.0 * rho * rho * (r0 - phi_.value(0.0)) * Math.exp(h * t)
                / (rho + psi);

        NonCentralCumulativeChiSquareDistribution chis =
                new NonCentralCumulativeChiSquareDistribution(df, ncps);
        NonCentralCumulativeChiSquareDistribution chit =
                new NonCentralCumulativeChiSquareDistribution(df, ncpt);

        double discountShift =
                (discountT * super.A(0.0, s) * Math.exp(-B(0.0, s) * x0()))
                        / (discountS * super.A(0.0, t) * Math.exp(-B(0.0, t) * x0()));

        double z = (Math.log(super.A(t, s) / strike) - Math.log(discountShift)) / b;
        double call = discountS * chis.value(2.0 * z * (rho + psi + b))
                - strike * discountT * chit.value(2.0 * z * (rho + psi));
        if (type == Option.Type.Call)
            return call;
        else
            return call - discountS + strike * discountT;
    }

    @Override
    protected void generateArguments() {
        phi_ = new FittingParameter(termStructure(), theta(), k(), sigma(), x0());
    }

    @Override
    public Handle<YieldTermStructure> termStructure() {
        return termStructure_;
    }
}
