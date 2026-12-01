package jquant.experimental.fx;

import jquant.time.Date;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Contractual observation used to reset a cross-currency notional.
 *
 * <p>The fixing date is the date on which the FX rate is observed. The value
 * date is the settlement date of that FX observation and is normally the
 * corresponding accrual-period boundary.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/fxresetcashflows.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.hpp
 */
public class FxReset {
    private final Date fixingDate_;
    private final Date valueDate_;

    public FxReset(Date fixingDate, Date valueDate) {
        fixingDate_ = fixingDate == null ? new Date() : fixingDate.copy();
        valueDate_ = valueDate == null ? new Date() : valueDate.copy();
        QL_REQUIRE(fixingDate_.serialNumber() != 0, "null FX reset fixing date");
        QL_REQUIRE(valueDate_.serialNumber() != 0, "null FX reset value date");
        QL_REQUIRE(fixingDate_.serialNumber() <= valueDate_.serialNumber(),
                "FX reset fixing date (" + fixingDate_
                        + ") cannot be after its value date (" + valueDate_ + ")");
    }

    public Date fixingDate() {
        return fixingDate_.copy();
    }

    public Date valueDate() {
        return valueDate_.copy();
    }
}
