package jquant.instruments;

import jquant.CashFlow;

import java.util.List;

/**
 * Concrete year-on-year inflation floor.
 *
 * <p>Port of {@code YoYInflationFloor} from
 * {@code ql/instruments/inflationcapfloor.hpp}.
 */
public class YoYInflationFloor extends YoYInflationCapFloor {

    public YoYInflationFloor(List<CashFlow> yoyLeg,
                             List<Double> exerciseRates) {
        super(Type.Floor, yoyLeg, List.of(), exerciseRates);
    }
}
