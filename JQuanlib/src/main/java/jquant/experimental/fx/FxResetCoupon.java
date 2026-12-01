package jquant.experimental.fx;

import jquant.cashflows.FloatingRateCoupon;
import jquant.cashflows.FloatingRateCouponPricer;
import jquant.patterns.AcyclicVisitor;
import jquant.patterns.Visitor;
import jquant.time.Date;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Floating-rate coupon of an FX-resetting leg.
 *
 * <p>Wraps an underlying floating-rate coupon and rescales its amounts by the
 * FX-reset notional. Delegating preserves the underlying's accrual logic, e.g.
 * the partial-period compounding of an overnight-indexed coupon.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/fxresetcashflows.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.cpp
 */
public class FxResetCoupon extends FloatingRateCoupon {
    private final FloatingRateCoupon underlying_;
    private final double constantLegNotional_;
    private final FxReset fxReset_;
    private FxResetPricer fxResetPricer_;

    public FxResetCoupon(final FloatingRateCoupon underlying,
                         double constantLegNotional,
                         FxReset fxReset) {
        super(underlying.date(),
                underlying.nominal(),
                underlying.accrualStartDate(),
                underlying.accrualEndDate(),
                underlying.fixingDays(),
                underlying.index(),
                underlying.gearing(),
                underlying.spread(),
                underlying.referencePeriodStart(),
                underlying.referencePeriodEnd(),
                underlying.dayCounter(),
                underlying.isInArrears(),
                underlying.exCouponDate(),
                underlying.fixingConvention());
        underlying_ = underlying;
        constantLegNotional_ = constantLegNotional;
        fxReset_ = fxReset;
        QL_REQUIRE(underlying_.nominal() != 0.0,
                "underlying coupon nominal cannot be zero");
        registerWith(underlying_);
    }

    @Override
    public double nominal() {
        QL_REQUIRE(fxResetPricer_ != null,
                "no FX reset pricer set; the coupon nominal is available only "
                        + "after assigning an FX reset pricer");
        return constantLegNotional_ * fxResetPricer_.fxRate(fxReset_);
    }

    @Override
    public double rate() {
        calculate();
        return rate_;
    }

    @Override
    public double amount() {
        calculate();
        return underlying_.amount() * nominalScale();
    }

    @Override
    public double accruedAmount(final Date d) {
        calculate();
        return underlying_.accruedAmount(d) * nominalScale();
    }

    @Override
    public Date fixingDate() {
        return underlying_.fixingDate();
    }

    @Override
    public double indexFixing() {
        return underlying_.indexFixing();
    }

    @Override
    public void setPricer(final FloatingRateCouponPricer pricer) {
        underlying_.setPricer(pricer);
        super.setPricer(pricer);
    }

    public FloatingRateCoupon underlying() {
        return underlying_;
    }

    public double constantLegNotional() {
        return constantLegNotional_;
    }

    public FxReset fxReset() {
        return fxReset_;
    }

    public Date fxResetDate() {
        return fxReset_.fixingDate();
    }

    public Date fxResetValueDate() {
        return fxReset_.valueDate();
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

    @Override
    public void deepUpdate() {
        update();
        underlying_.deepUpdate();
    }

    @Override
    public void performCalculations() {
        rate_ = underlying_.rate();
    }

    @Override
    public void accept(AcyclicVisitor v) {
        if (v instanceof Visitor) {
            try {
                @SuppressWarnings("unchecked")
                Visitor<FxResetCoupon> vv = (Visitor<FxResetCoupon>) v;
                vv.visit(this);
            } catch (ClassCastException e) {
                super.accept(v);
            }
        } else {
            super.accept(v);
        }
    }

    private double nominalScale() {
        return nominal() / underlying_.nominal();
    }
}
