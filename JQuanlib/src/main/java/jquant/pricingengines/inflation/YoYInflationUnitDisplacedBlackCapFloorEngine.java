package jquant.pricingengines.inflation;

import jquant.Handle;
import jquant.Option;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;

/**
 * Unit-Displaced-Black-formula YoY inflation cap/floor engine
 * (standalone, i.e. no coupon pricer).
 *
 * <p>Port of {@code YoYInflationUnitDisplacedBlackCapFloorEngine} from
 * {@code ql/pricingengines/inflation/inflationcapfloorengines.hpp/.cpp}.
 */
public class YoYInflationUnitDisplacedBlackCapFloorEngine
        extends YoYInflationCapFloorEngine {

    public YoYInflationUnitDisplacedBlackCapFloorEngine(
            YoYInflationIndex index,
            Handle<YoYOptionletVolatilitySurface> volatility,
            Handle<YieldTermStructure> nominalTermStructure) {
        super(index, volatility, nominalTermStructure);
    }

    @Override
    protected double optionletImpl(Option.Type type,
                                   double strike,
                                   double forward,
                                   double stdDev,
                                   double d) {
        // could use displacement parameter in blackFormula but this is clearer
        return BlackFormula.blackFormula(type, strike + 1.0, forward + 1.0,
                stdDev, d, 0.0);
    }
}
