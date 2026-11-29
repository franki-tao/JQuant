package jquant.termstructures;

/**
 * Alternatives ways of determining the pillar date of a bootstrap helper.
 *
 * <p>Port of the {@code Pillar} struct in
 * {@code ql/termstructures/bootstraphelper.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/bootstraphelper.hpp
 */
public final class Pillar {
    private Pillar() {
    }

    public enum Choice {
        /** instrument's maturity date */
        MaturityDate,
        /** last date relevant for instrument pricing */
        LastRelevantDate,
        /** custom choice */
        CustomDate
    }
}
