package jquant.cashflows;

import jquant.Handle;
import jquant.Option;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;

/**
 * Black-formula pricer for capped/floored YoY inflation coupons.
 *
 * <p>Port of {@code BlackYoYInflationCouponPricer} from
 * {@code ql/cashflows/inflationcouponpricer.hpp/.cpp}.
 */
public class BlackYoYInflationCouponPricer extends YoYInflationCouponPricer {

    public BlackYoYInflationCouponPricer() {
        super();
    }

    public BlackYoYInflationCouponPricer(
            Handle<YieldTermStructure> nominalTermStructure) {
        super(nominalTermStructure);
    }

    public BlackYoYInflationCouponPricer(
            Handle<YoYOptionletVolatilitySurface> capletVol,
            Handle<YieldTermStructure> nominalTermStructure) {
        super(capletVol, nominalTermStructure);
    }

    @Override
    protected double optionletPriceImp(Option.Type optionType,
                                       double strike,
                                       double forward,
                                       double stdDev) {
        return BlackFormula.blackFormula(optionType, strike, forward,
                stdDev, 1.0, 0.0);
    }
}
