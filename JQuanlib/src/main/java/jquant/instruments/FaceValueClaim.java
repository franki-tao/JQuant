package jquant.instruments;

import jquant.time.Date;

/**
 * Claim on a notional.
 *
 * <p>Port of {@code FaceValueClaim} from {@code ql/instruments/claim.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/claim.cpp
 */
public class FaceValueClaim extends Claim {
    @Override
    public double amount(Date defaultDate, double notional, double recoveryRate) {
        return notional * (1.0 - recoveryRate);
    }
}
