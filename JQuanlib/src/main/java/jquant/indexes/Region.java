package jquant.indexes;

/**
 * Region class, used for inflation applicability.
 *
 * <p>Port of {@code ql/indexes/region.hpp/.cpp}. Equality is by name, as in
 * the official {@code operator==}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/region.hpp
 */
public class Region {
    protected static final class Data {
        public final String name;
        public final String code;

        Data(String name, String code) {
            this.name = name;
            this.code = code;
        }
    }

    protected Data data_;

    protected Region() {
    }

    protected Region(String name, String code) {
        data_ = new Data(name, code);
    }

    public String name() {
        return data_.name;
    }

    public String code() {
        return data_.code;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other)
            return true;
        if (!(other instanceof Region))
            return false;
        return name().equals(((Region) other).name());
    }

    @Override
    public int hashCode() {
        return name().hashCode();
    }
}
