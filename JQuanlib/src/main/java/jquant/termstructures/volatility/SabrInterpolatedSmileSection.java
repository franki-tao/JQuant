package jquant.termstructures.volatility;

import jquant.Handle;
import jquant.Quote;
import jquant.math.interpolations.SABRInterpolation;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.OptimizationMethod;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.SmileSection;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.ArrayList;
import java.util.List;

import static jquant.termstructures.volatility.Sarb.VolatilityType.ShiftedLognormal;

/**
 * Smile section interpolating volatilities with a SABR model.
 *
 * <p>Ported from QuantLib
 * {@code ql/termstructures/volatility/sabrinterpolatedsmilesection.hpp}. The
 * official class inherits from both {@link SmileSection} and
 * {@code LazyObject}; Java cannot do that, so the lazy calculation is
 * reproduced locally.
 *
 * <p>Added for the Markov functional SABR smile pretreatment, where it is the
 * only consumer in scope.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/volatility/sabrinterpolatedsmilesection.hpp
 */
public class SabrInterpolatedSmileSection extends SmileSection {

    private Handle<Quote> forward_;
    private Handle<Quote> atmVolatility_;
    private List<Handle<Quote>> volHandles_;
    private final List<Double> strikes_;
    private final List<Double> actualStrikes_;
    private final boolean hasFloatingStrikes_;

    private double forwardValue_;
    private final List<Double> vols_;

    private final double alpha_, beta_, nu_, rho_;
    private final boolean isAlphaFixed_, isBetaFixed_, isNuFixed_, isRhoFixed_;
    private final boolean vegaWeighted_;
    private final EndCriteria endCriteria_;
    private final OptimizationMethod method_;

    private SABRInterpolation sabrInterpolation_;
    private boolean calculated_ = false;

    /** Full constructor with quotes. */
    public SabrInterpolatedSmileSection(
            final Date optionDate,
            final Handle<Quote> forward,
            final List<Double> strikes,
            final boolean hasFloatingStrikes,
            final Handle<Quote> atmVolatility,
            final List<Handle<Quote>> volHandles,
            final double alpha,
            final double beta,
            final double nu,
            final double rho,
            final boolean isAlphaFixed,
            final boolean isBetaFixed,
            final boolean isNuFixed,
            final boolean isRhoFixed,
            final boolean vegaWeighted,
            final EndCriteria endCriteria,
            final OptimizationMethod method,
            final DayCounter dc,
            final double shift) {
        super(optionDate.copy(), dc, new Date(), ShiftedLognormal, shift);
        forward_ = forward;
        atmVolatility_ = atmVolatility;
        volHandles_ = new ArrayList<>(volHandles);
        strikes_ = new ArrayList<>(strikes);
        actualStrikes_ = new ArrayList<>(strikes);
        hasFloatingStrikes_ = hasFloatingStrikes;
        vols_ = new ArrayList<>();
        this.alpha_ = alpha;
        this.beta_ = beta;
        this.nu_ = nu;
        this.rho_ = rho;
        isAlphaFixed_ = isAlphaFixed;
        isBetaFixed_ = isBetaFixed;
        isNuFixed_ = isNuFixed;
        isRhoFixed_ = isRhoFixed;
        vegaWeighted_ = vegaWeighted;
        this.endCriteria_ = endCriteria;
        method_ = method;

        registerWith(forward_.currentLink());
        registerWith(atmVolatility_.currentLink());
        for (Handle<Quote> volHandle : volHandles_)
            registerWith(volHandle.currentLink());
    }

    /** No-quotes constructor: the official default arguments are expanded. */
    public SabrInterpolatedSmileSection(
            final Date optionDate,
            final double forward,
            final List<Double> strikes,
            final boolean hasFloatingStrikes,
            final double atmVolatility,
            final List<Double> vols,
            final double alpha,
            final double beta,
            final double nu,
            final double rho,
            final boolean isAlphaFixed,
            final boolean isBetaFixed,
            final boolean isNuFixed,
            final boolean isRhoFixed,
            final boolean vegaWeighted,
            final EndCriteria endCriteria,
            final OptimizationMethod method,
            final DayCounter dc,
            final double shift) {
        this(optionDate,
                new Handle<>(new SimpleQuote(forward), true),
                strikes, hasFloatingStrikes,
                new Handle<>(new SimpleQuote(atmVolatility), true),
                simpleHandleList(vols),
                alpha, beta, nu, rho,
                isAlphaFixed, isBetaFixed, isNuFixed, isRhoFixed,
                vegaWeighted, endCriteria, method, dc, shift);
    }

    private static List<Handle<Quote>> simpleHandleList(final List<Double> values) {
        List<Handle<Quote>> handles = new ArrayList<>(values.size());
        for (double value : values)
            handles.add(new Handle<>(new SimpleQuote(value), true));
        return handles;
    }

    @Override
    public void update() {
        calculated_ = false;
        super.update();
    }

    private void calculate() {
        if (!calculated_) {
            performCalculations();
            calculated_ = true;
        }
    }

    private void performCalculations() {
        forwardValue_ = forward_.currentLink().value();
        vols_.clear();
        actualStrikes_.clear();
        // we populate the volatilities, skipping the invalid ones
        for (int i = 0; i < volHandles_.size(); i++) {
            if (volHandles_.get(i).currentLink().isValid()) {
                if (hasFloatingStrikes_) {
                    actualStrikes_.add(forwardValue_ + strikes_.get(i));
                    vols_.add(atmVolatility_.currentLink().value()
                            + volHandles_.get(i).currentLink().value());
                } else {
                    actualStrikes_.add(strikes_.get(i));
                    vols_.add(volHandles_.get(i).currentLink().value());
                }
            }
        }
        // we are recreating the sabrinterpolation object unconditionally to
        // avoid iterator invalidation
        createInterpolation();
        sabrInterpolation_.update();
    }

    private void createInterpolation() {
        double[] x = new double[actualStrikes_.size()];
        double[] y = new double[vols_.size()];
        for (int i = 0; i < x.length; i++) {
            x[i] = actualStrikes_.get(i);
            y[i] = vols_.get(i);
        }
        sabrInterpolation_ = new SABRInterpolation(
                x, y, exerciseTime(), forwardValue_,
                alpha_, beta_, nu_, rho_,
                isAlphaFixed_, isBetaFixed_, isNuFixed_, isRhoFixed_,
                vegaWeighted_, endCriteria_, method_, 0.0020, false, 50,
                shift(), ShiftedLognormal);
    }

    @Override
    public double minStrike() {
        calculate();
        return actualStrikes_.get(0);
    }

    @Override
    public double maxStrike() {
        calculate();
        return actualStrikes_.get(actualStrikes_.size() - 1);
    }

    @Override
    public double atmLevel() {
        calculate();
        return forwardValue_;
    }

    @Override
    protected double varianceImpl(double strike) {
        calculate();
        double v = sabrInterpolation_.value(strike, true);
        return v * v * exerciseTime();
    }

    @Override
    protected double volatilityImpl(double strike) {
        calculate();
        return sabrInterpolation_.value(strike, true);
    }

    public double alpha() {
        calculate();
        return sabrInterpolation_.alpha();
    }

    public double beta() {
        calculate();
        return sabrInterpolation_.beta();
    }

    public double nu() {
        calculate();
        return sabrInterpolation_.nu();
    }

    public double rho() {
        calculate();
        return sabrInterpolation_.rho();
    }

    public double rmsError() {
        calculate();
        return sabrInterpolation_.rmsError();
    }

    public double maxError() {
        calculate();
        return sabrInterpolation_.maxError();
    }

    public EndCriteria.Type endCriteria() {
        calculate();
        return sabrInterpolation_.endCriteria();
    }
}
