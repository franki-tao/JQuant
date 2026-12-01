package jquant.experimental.fx;

import jquant.CashFlow;

import java.util.List;

/**
 * Utilities for legs containing FX-reset cash flows.
 *
 * <p>Port of the free function {@code setFxResetPricer} in QuantLib
 * {@code ql/experimental/fx/fxresetcashflows.cpp}. Java has no free
 * functions, so the function lives on this class.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.cpp
 */
public final class FxResetCashFlows {
    private FxResetCashFlows() {
    }

    /** Assign an FX-reset pricer to all FX-reset cash flows in a leg. */
    public static void setFxResetPricer(List<CashFlow> leg, FxResetPricer pricer) {
        for (CashFlow cashFlow : leg) {
            if (cashFlow instanceof FxResetCoupon coupon) {
                coupon.setFxResetPricer(pricer);
            } else if (cashFlow instanceof FxResetNotionalExchange exchange) {
                exchange.setFxResetPricer(pricer);
            }
        }
    }
}
