package jquant.instruments;

import jquant.time.Date;

/**
 * Callability leaving to the holder the possibility to convert.
 *
 * <p>Port of {@code SoftCallability} from
 * {@code ql/instruments/bonds/convertiblebonds.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/convertiblebonds.hpp
 */
public class SoftCallability extends Callability {
    private final double trigger_;

    public SoftCallability(Bond.Price price, Date date, double trigger) {
        super(price, Callability.Type.Call, date);
        trigger_ = trigger;
    }

    public double trigger() {
        return trigger_;
    }
}
