package jquant.instruments;

import jquant.CashFlow;

import java.util.List;

/**
 * Concrete year-on-year inflation collar.
 *
 * <p>Port of {@code YoYInflationCollar} from
 * {@code ql/instruments/inflationcapfloor.hpp}.
 */
public class YoYInflationCollar extends YoYInflationCapFloor {

    public YoYInflationCollar(List<CashFlow> yoyLeg,
                              List<Double> capRates,
                              List<Double> floorRates) {
        super(Type.Collar, yoyLeg, capRates, floorRates);
    }
}
