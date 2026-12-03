package jquant.indexes;

import jquant.Currency;
import jquant.Handle;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.calendars.Australia;
import jquant.time.daycounters.Actual365Fixed;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Bbsw index, fixed by AFMA.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/ibor/bbsw.hpp
 */
public class Bbsw extends IborIndex {
    public Bbsw(Period tenor) {
        this(tenor, null);
    }

    public Bbsw(Period tenor, Handle<YieldTermStructure> h) {
        super("Bbsw", tenor,
                0, // settlement days
                aud(), new Australia(),
                BusinessDayConvention.HALF_MONTH_MODIFIED_FOLLOWING, true,
                new Actual365Fixed(), h);
        QL_REQUIRE(tenor.units() != TimeUnit.DAYS,
                "for daily tenors (" + tenor
                        + ") dedicated DailyTenor constructor must be used");
    }

    private static Currency aud() {
        return Currencies.aud();
    }
}
