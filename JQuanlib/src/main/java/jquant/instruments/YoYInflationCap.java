package jquant.instruments;

import jquant.CashFlow;

import java.util.List;

/**
 * Concrete year-on-year inflation cap.
 *
 * <p>Port of {@code YoYInflationCap} from
 * {@code ql/instruments/inflationcapfloor.hpp}.
 */
public class YoYInflationCap extends YoYInflationCapFloor {

    public YoYInflationCap(List<CashFlow> yoyLeg,
                           List<Double> exerciseRates) {
        super(Type.Cap, yoyLeg, exerciseRates, List.of());
    }
}
