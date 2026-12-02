package jquant.instruments;

import jquant.Payoff;
import jquant.Position;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Class for forward type payoffs.
 *
 * <p>Port of official {@code ForwardTypePayoff} in
 * {@code ql/instruments/forward.hpp}. The official {@code operator()} is the
 * Java {@link Payoff#value(double)}.
 */
public class ForwardTypePayoff implements Payoff {

    protected final Position type_;
    protected final double strike_;

    public ForwardTypePayoff(Position type, double strike) {
        QL_REQUIRE(strike >= 0.0, "negative strike given");
        type_ = type;
        strike_ = strike;
    }

    public Position forwardType() {
        return type_;
    }

    public double strike() {
        return strike_;
    }

    //! \name Payoff interface
    //@{
    @Override
    public String name() {
        return "Forward";
    }

    @Override
    public String description() {
        return name() + ", " + strike() + " strike";
    }

    @Override
    public double value(double price) {
        switch (type_) {
            case Long:
                return (price - strike_);
            case Short:
                return (strike_ - price);
            default:
                QL_FAIL("unknown/illegal position type");
        }
        return Double.NaN;
    }
    //@}
}
