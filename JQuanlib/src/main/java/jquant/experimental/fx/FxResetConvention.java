package jquant.experimental.fx;

import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.TimeUnit;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Convention for creating FX-reset observations from accrual dates.
 *
 * <p>A non-empty calendar is required when the convention is used directly
 * with a non-zero fixing lag. Instruments may resolve an empty calendar to an
 * appropriate schedule calendar.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/fxresetcashflows.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.hpp
 */
public class FxResetConvention {
    private final int fixingDays_;
    private final Calendar fixingCalendar_;

    public FxResetConvention() {
        this(0, null);
    }

    public FxResetConvention(int fixingDays, Calendar fixingCalendar) {
        fixingDays_ = fixingDays;
        fixingCalendar_ = fixingCalendar == null ? new EmptyCalendar() : fixingCalendar;
    }

    /** Derive the fixing observation associated with an FX value date. */
    public FxReset reset(final Date valueDate) {
        QL_REQUIRE(valueDate != null && valueDate.serialNumber() != 0,
                "null FX reset value date");
        QL_REQUIRE(fixingDays_ == 0 || !fixingCalendar_.empty(),
                "an FX reset fixing calendar is required when fixing days are non-zero");
        Date fixingDate = fixingDays_ == 0
                ? valueDate.copy()
                : fixingCalendar_.advance(valueDate, -fixingDays_, TimeUnit.DAYS);
        return new FxReset(fixingDate, valueDate);
    }

    /** Derive the FX spot value date associated with a fixing date. */
    public Date valueDate(final Date fixingDate) {
        QL_REQUIRE(fixingDate != null && fixingDate.serialNumber() != 0,
                "null FX fixing date");
        QL_REQUIRE(fixingDays_ == 0 || !fixingCalendar_.empty(),
                "an FX reset fixing calendar is required when fixing days are non-zero");
        return fixingDays_ == 0
                ? fixingDate.copy()
                : fixingCalendar_.advance(fixingDate, fixingDays_, TimeUnit.DAYS);
    }

    public int fixingDays() {
        return fixingDays_;
    }

    public Calendar fixingCalendar() {
        return fixingCalendar_;
    }

    /** Official {@code Calendar()} placeholder: an empty calendar. */
    static final class EmptyCalendar extends Calendar {
    }
}
