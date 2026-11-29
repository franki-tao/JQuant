package jquant.cashflows;

import jquant.Handle;
import jquant.Option;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;

/**
 * Bachelier-formula pricer for capped/floored YoY inflation coupons.
 *
 * <p>Port of {@code BachelierYoYInflationCouponPricer} from
 * {@code ql/cashflows/inflationcouponpricer.hpp/.cpp}.
 */
public class BachelierYoYInflationCouponPricer
        extends YoYInflationCouponPricer {

    public BachelierYoYInflationCouponPricer() {
        super();
    }

    public BachelierYoYInflationCouponPricer(
            Handle<YieldTermStructure> nominalTermStructure) {
        super(nominalTermStructure);
    }

    public BachelierYoYInflationCouponPricer(
            Handle<YoYOptionletVolatilitySurface> capletVol,
            Handle<YieldTermStructure> nominalTermStructure) {
        super(capletVol, nominalTermStructure);
    }

    @Override
    protected double optionletPriceImp(Option.Type optionType,
                                       double strike,
                                       double forward,
                                       double stdDev) {
        return BlackFormula.bachelierBlackFormula(optionType, strike, forward,
                stdDev, 1.0);
    }
}
