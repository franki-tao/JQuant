package jquant.cashflows;

import jquant.Handle;
import jquant.Option;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;

/**
 * Unit-Displaced-Black-formula pricer for capped/floored YoY inflation
 * coupons.
 *
 * <p>Port of {@code UnitDisplacedBlackYoYInflationCouponPricer} from
 * {@code ql/cashflows/inflationcouponpricer.hpp/.cpp}.
 */
public class UnitDisplacedBlackYoYInflationCouponPricer
        extends YoYInflationCouponPricer {

    public UnitDisplacedBlackYoYInflationCouponPricer() {
        super();
    }

    public UnitDisplacedBlackYoYInflationCouponPricer(
            Handle<YieldTermStructure> nominalTermStructure) {
        super(nominalTermStructure);
    }

    public UnitDisplacedBlackYoYInflationCouponPricer(
            Handle<YoYOptionletVolatilitySurface> capletVol,
            Handle<YieldTermStructure> nominalTermStructure) {
        super(capletVol, nominalTermStructure);
    }

    @Override
    protected double optionletPriceImp(Option.Type optionType,
                                       double strike,
                                       double forward,
                                       double stdDev) {
        return BlackFormula.blackFormula(optionType, strike + 1.0,
                forward + 1.0, stdDev, 1.0, 0.0);
    }
}
