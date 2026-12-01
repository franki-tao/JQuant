package jquant;

import jquant.currencies.ExchangeRateManager;
import jquant.patterns.Singleton;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Amount of cash in a given currency.
 *
 * <p>Port of QuantLib {@code ql/money.{hpp,cpp}}. The non-member arithmetic
 * operators are provided as methods; {@code +}, {@code -}, {@code *} and
 * {@code /} cannot be overloaded in Java.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/money.hpp
 */
public class Money {
    private double value_ = 0.0;
    private Currency currency_ = new Currency();

    public Money() {
    }

    public Money(Currency currency, double value) {
        value_ = value;
        currency_ = currency;
    }

    public Money(double value, Currency currency) {
        value_ = value;
        currency_ = currency;
    }

    public Currency currency() {
        return currency_;
    }

    public double value() {
        return value_;
    }

    public Money rounded() {
        return new Money(currency_.rounding().value(value_), currency_);
    }

    /** Official {@code Money::operator+()}. */
    public Money plus() {
        return this;
    }

    /** Official {@code Money::operator-()}. */
    public Money negated() {
        return new Money(-value_, currency_);
    }

    /** Official {@code Money::operator+=(const Money&)}. */
    public Money addAssign(final Money m) {
        final ConversionType conversionType = Settings.instance().conversionType();
        if (currency_.equals(m.currency_)) {
            value_ += m.value_;
        } else if (conversionType == ConversionType.BaseCurrencyConversion) {
            convertToBase(this);
            Money tmp = m;
            convertToBase(tmp);
            addAssign(tmp);
        } else if (conversionType == ConversionType.AutomatedConversion) {
            Money tmp = m;
            convertTo(tmp, currency_);
            addAssign(tmp);
        } else {
            QL_FAIL("currency mismatch and no conversion specified");
        }
        return this;
    }

    /** Official {@code Money::operator-=}. */
    public Money subtractAssign(final Money m) {
        return addAssign(m.negated());
    }

    /** Official {@code Money::operator*=}. */
    public Money multiplyAssign(double x) {
        value_ *= x;
        return this;
    }

    /** Official {@code Money::operator/=}. */
    public Money divideAssign(double x) {
        value_ /= x;
        return this;
    }

    /** Official {@code operator+(const Money&, const Money&)}. */
    public static Money plus(final Money m1, final Money m2) {
        Money tmp = m1;
        tmp.addAssign(m2);
        return tmp;
    }

    /** Official {@code operator-(const Money&, const Money&)}. */
    public static Money minus(final Money m1, final Money m2) {
        Money tmp = m1;
        tmp.subtractAssign(m2);
        return tmp;
    }

    /** Official {@code operator*(const Money&, Decimal)}. */
    public static Money multiply(final Money m, double x) {
        Money tmp = m;
        tmp.multiplyAssign(x);
        return tmp;
    }

    /** Official {@code operator/(const Money&, Decimal)}. */
    public static Money divide(final Money m, double x) {
        Money tmp = m;
        tmp.divideAssign(x);
        return tmp;
    }

    /** Official {@code operator/(const Money&, const Money&)}. */
    public static double ratio(final Money m1, final Money m2) {
        return apply(m1, m2, (x, y) -> x / y);
    }

    /** Official {@code operator==}. */
    public static boolean equal(final Money m1, final Money m2) {
        return apply(m1, m2, (x, y) -> x == y);
    }

    /** Official {@code operator<}. */
    public static boolean lessThan(final Money m1, final Money m2) {
        return apply(m1, m2, (x, y) -> x < y);
    }

    /** Official {@code operator<=}. */
    public static boolean lessThanOrEqual(final Money m1, final Money m2) {
        return apply(m1, m2, (x, y) -> x <= y);
    }

    /** Official {@code close(const Money&, const Money&, Size n)}. */
    public static boolean close(final Money m1, final Money m2, int n) {
        return apply(m1, m2, (x, y) -> jquant.math.MathUtils.close(x, y, n));
    }

    /** Official {@code close(const Money&, const Money&)} (n = 42). */
    public static boolean close(final Money m1, final Money m2) {
        return apply(m1, m2, jquant.math.MathUtils::close);
    }

    /** Official {@code close_enough(const Money&, const Money&, Size n)}. */
    public static boolean closeEnough(final Money m1, final Money m2, int n) {
        return apply(m1, m2, (x, y) -> jquant.math.MathUtils.close_enough(x, y, n));
    }

    /** Official {@code close_enough(const Money&, const Money&)} (n = 42). */
    public static boolean closeEnough(final Money m1, final Money m2) {
        return apply(m1, m2, jquant.math.MathUtils::close_enough);
    }

    /** Official {@code operator<<(std::ostream&, const Money&)}. */
    @Override
    public String toString() {
        return rounded().value() + " " + currency().code();
    }

    private interface MoneyFunction<T> {
        T apply(double x, double y);
    }

    private static <T> T apply(final Money m1, final Money m2,
                               final MoneyFunction<T> f) {
        final ConversionType conversionType = Settings.instance().conversionType();
        if (m1.currency().equals(m2.currency())) {
            return f.apply(m1.value(), m2.value());
        } else if (conversionType == ConversionType.BaseCurrencyConversion) {
            Money tmp1 = m1;
            convertToBase(tmp1);
            Money tmp2 = m2;
            convertToBase(tmp2);
            return f.apply(tmp1.value(), tmp2.value());
        } else if (conversionType == ConversionType.AutomatedConversion) {
            Money tmp = m2;
            convertTo(tmp, m1.currency());
            return f.apply(m1.value(), tmp.value());
        } else {
            QL_FAIL("currency mismatch and no conversion specified");
            return null; // unreachable
        }
    }

    private static void convertTo(Money m, final Currency target) {
        if (!m.currency().equals(target)) {
            ExchangeRate rate = ExchangeRateManager.instance()
                    .lookup(m.currency(), target);
            Money converted = rate.exchange(m).rounded();
            m.value_ = converted.value_;
            m.currency_ = converted.currency_;
        }
    }

    private static void convertToBase(Money m) {
        final Currency baseCurrency = Settings.instance().baseCurrency();
        QL_REQUIRE(!baseCurrency.empty(), "no base currency set");
        convertTo(m, baseCurrency);
    }

    /** Official {@code Money::ConversionType}. */
    public enum ConversionType {
        /** Do not perform conversions. */
        NoConversion,
        /** Convert both operands to the base currency before converting. */
        BaseCurrencyConversion,
        /** Return the result in the currency of the first operand. */
        AutomatedConversion
    }

    /** Per-session settings for the Money class. Official {@code Money::Settings}. */
    public static class Settings implements Singleton<Settings> {
        private static final Settings INSTANCE = new Settings();

        private ConversionType conversionType_ = ConversionType.NoConversion;
        private Currency baseCurrency_ = new Currency();

        private Settings() {
        }

        public static Settings instance() {
            return INSTANCE;
        }

        public ConversionType conversionType() {
            return conversionType_;
        }

        public void setConversionType(ConversionType conversionType) {
            conversionType_ = conversionType;
        }

        public Currency baseCurrency() {
            return baseCurrency_;
        }

        public void setBaseCurrency(Currency baseCurrency) {
            baseCurrency_ = baseCurrency;
        }
    }
}
