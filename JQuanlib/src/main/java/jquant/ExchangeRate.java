package jquant;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Exchange rate between two currencies.
 *
 * <p>Port of QuantLib {@code ql/exchangerate.{hpp,cpp}}. The rate
 * {@code r} follows the convention that a unit of the source is worth
 * {@code r} units of the target.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/exchangerate.hpp
 */
public class ExchangeRate {

    /** Official {@code ExchangeRate::Type}. */
    public enum Type {
        /** Given directly by the user. */
        Direct,
        /** Derived from exchange rates between other currencies. */
        Derived
    }

    private Currency source_ = new Currency();
    private Currency target_ = new Currency();
    /** Official {@code Null<Decimal>()}. */
    private double rate_ = Double.NaN;
    private Type type_ = Type.Direct;
    private ExchangeRate chainFirst_;
    private ExchangeRate chainSecond_;

    public ExchangeRate() {
    }

    public ExchangeRate(Currency source, Currency target, double rate) {
        source_ = source;
        target_ = target;
        rate_ = rate;
    }

    public Currency source() {
        return source_;
    }

    public Currency target() {
        return target_;
    }

    public Type type() {
        return type_;
    }

    public double rate() {
        return rate_;
    }

    /** Official {@code ExchangeRate::exchange}. */
    public Money exchange(final Money amount) {
        switch (type_) {
            case Direct:
                if (amount.currency().equals(source_))
                    return new Money(amount.value() * rate_, target_);
                else if (amount.currency().equals(target_))
                    return new Money(amount.value() / rate_, source_);
                else
                    QL_FAIL("exchange rate not applicable");
            case Derived:
                if (amount.currency().equals(chainFirst_.source())
                        || amount.currency().equals(chainFirst_.target()))
                    return chainSecond_.exchange(
                            chainFirst_.exchange(amount));
                else if (amount.currency().equals(chainSecond_.source())
                        || amount.currency().equals(chainSecond_.target()))
                    return chainFirst_.exchange(
                            chainSecond_.exchange(amount));
                else
                    QL_FAIL("exchange rate not applicable");
            default:
                QL_FAIL("unknown exchange-rate type");
        }
        return null; // unreachable
    }

    /** Official {@code ExchangeRate::chain}. */
    public static ExchangeRate chain(final ExchangeRate r1,
                                     final ExchangeRate r2) {
        ExchangeRate result = new ExchangeRate();
        result.type_ = Type.Derived;
        // Official copies the two rates into the chain.
        result.chainFirst_ = copy(r1);
        result.chainSecond_ = copy(r2);
        if (r1.source_.equals(r2.source_)) {
            result.source_ = r1.target_;
            result.target_ = r2.target_;
            result.rate_ = r2.rate_ / r1.rate_;
        } else if (r1.source_.equals(r2.target_)) {
            result.source_ = r1.target_;
            result.target_ = r2.source_;
            result.rate_ = 1.0 / (r1.rate_ * r2.rate_);
        } else if (r1.target_.equals(r2.source_)) {
            result.source_ = r1.source_;
            result.target_ = r2.target_;
            result.rate_ = r1.rate_ * r2.rate_;
        } else if (r1.target_.equals(r2.target_)) {
            result.source_ = r1.source_;
            result.target_ = r2.source_;
            result.rate_ = r1.rate_ / r2.rate_;
        } else {
            QL_FAIL("exchange rates not chainable");
        }
        return result;
    }

    private static ExchangeRate copy(final ExchangeRate r) {
        ExchangeRate result = new ExchangeRate();
        result.source_ = r.source_;
        result.target_ = r.target_;
        result.rate_ = r.rate_;
        result.type_ = r.type_;
        result.chainFirst_ = r.chainFirst_;
        result.chainSecond_ = r.chainSecond_;
        return result;
    }
}
