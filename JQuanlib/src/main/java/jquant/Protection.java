package jquant;

/**
 * Protection side of a credit-default swap.
 *
 * <p>Port of {@code ql/default.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/default.hpp
 */
public final class Protection {

    private Protection() {
    }

    public enum Side {
        Buyer,
        Seller
    }
}
