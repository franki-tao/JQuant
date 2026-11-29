package jquant.pricingengines.inflation;

import jquant.Handle;
import jquant.Option;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.pricingengines.BlackFormula;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;

/**
 * Black-formula YoY inflation cap/floor engine (standalone, i.e. no
 * coupon pricer).
 *
 * <p>Port of {@code YoYInflationBlackCapFloorEngine} from
 * {@code ql/pricingengines/inflation/inflationcapfloorengines.hpp/.cpp}.
 */
public class YoYInflationBlackCapFloorEngine
        extends YoYInflationCapFloorEngine {

    public YoYInflationBlackCapFloorEngine(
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
        return BlackFormula.blackFormula(type, strike, forward, stdDev, d, 0.0);
    }
}
