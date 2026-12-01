package jquant.experimental.fx;

import jquant.CashFlow;
import jquant.time.Date;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Netted notional exchange of an FX-resetting leg.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/fxresetcashflows.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.cpp
 */
public class FxResetNotionalExchange extends CashFlow {
    private final Date paymentDate_;
    private final double constantLegNotional_;
    private final Optional<FxReset> previousReset_;
    private final Optional<FxReset> currentReset_;
    private FxResetPricer fxResetPricer_;

    public FxResetNotionalExchange(final Date paymentDate,
                                   double constantLegNotional,
                                   Optional<FxReset> previousReset,
                                   Optional<FxReset> currentReset) {
        paymentDate_ = paymentDate == null ? new Date() : paymentDate.copy();
        constantLegNotional_ = constantLegNotional;
        previousReset_ = previousReset == null ? Optional.empty() : previousReset;
        currentReset_ = currentReset == null ? Optional.empty() : currentReset;
        QL_REQUIRE(paymentDate_.serialNumber() != 0, "null payment date");
        QL_REQUIRE(previousReset_.isPresent() || currentReset_.isPresent(),
                "at least one of the reset dates must be given");
    }

    @Override
    public Date date() {
        return paymentDate_.copy();
    }

    @Override
    public double amount() {
        QL_REQUIRE(fxResetPricer_ != null,
                "no FX reset pricer set; the exchange amount is available only "
                        + "after assigning an FX reset pricer");
        double amount = 0.0;
        if (previousReset_.isPresent())
            amount += constantLegNotional_ * fxResetPricer_.fxRate(previousReset_.get());
        if (currentReset_.isPresent())
            amount -= constantLegNotional_ * fxResetPricer_.fxRate(currentReset_.get());
        return amount;
    }

    @Override
    public Date exCouponDate() {
        return new Date();
    }

    @Override
    public void performCalculations() {
        // The amount is computed on demand from the FX-reset pricer.
    }

    @Override
    public void accept(jquant.patterns.AcyclicVisitor v) {
        // Nothing to visit; mirrors other simple cash flows.
    }

    public double constantLegNotional() {
        return constantLegNotional_;
    }

    public Optional<FxReset> previousReset() {
        return previousReset_;
    }

    public Optional<FxReset> currentReset() {
        return currentReset_;
    }

    public FxResetPricer fxResetPricer() {
        return fxResetPricer_;
    }

    public void setFxResetPricer(final FxResetPricer pricer) {
        if (fxResetPricer_ != null)
            unregisterWith(fxResetPricer_);
        fxResetPricer_ = pricer;
        if (fxResetPricer_ != null)
            registerWith(fxResetPricer_);
        update();
    }

}
