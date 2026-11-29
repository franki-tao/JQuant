package jquant.cashflows;

import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Period;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.MONTHS;

/**
 * Cash flow paying the performance of a CPI (zero inflation) index. It is
 * not a coupon, i.e. it has no accruals.
 *
 * <p>Port of {@code CPICashFlow} from
 * {@code ql/cashflows/cpicoupon.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/cpicoupon.hpp
 */
public class CPICashFlow extends IndexedCashFlow {
    private final double baseFixing_;
    private final Date observationDate_;
    private final Period observationLag_;
    private final CPI.InterpolationType interpolation_;
    private final Frequency frequency_;

    public CPICashFlow(double notional,
                       ZeroInflationIndex index,
                       Date baseDate,
                       double baseFixing,
                       Date observationDate,
                       Period observationLag,
                       CPI.InterpolationType interpolation,
                       Date paymentDate,
                       boolean growthOnly) {
        super(notional, index, baseDate,
                observationDate.substract(observationLag), paymentDate,
                growthOnly);
        this.baseFixing_ = baseFixing;
        this.observationDate_ = observationDate.copy();
        this.observationLag_ = observationLag;
        this.interpolation_ = interpolation;
        this.frequency_ = index == null ? Frequency.NO_FREQUENCY
                : index.frequency();
        QL_REQUIRE(index != null, "no index provided");
        QL_REQUIRE(!Double.isNaN(baseFixing_) || !isEmpty(baseDate),
                "baseCPI and baseDate can not be both null, provide a valid "
                        + "baseCPI or baseDate");
        QL_REQUIRE(Double.isNaN(baseFixing_) || Math.abs(baseFixing_) > 1e-16,
                "|baseCPI_| < 1e-16, future divide-by-zero problem");
    }

    private static boolean isEmpty(Date d) {
        return d == null || d.serialNumber() == 0;
    }

    @Override
    public Date baseDate() {
        Date base = super.baseDate();
        if (!isEmpty(base))
            return base;
        QL_FAIL("no base date specified");
        return base;
    }

    @Override
    public double baseFixing() {
        if (!Double.isNaN(baseFixing_))
            return baseFixing_;
        return CPI.laggedFixing(cpiIndex(), baseDate(),
                new Period(0, MONTHS), interpolation_);
    }

    public Date observationDate() {
        return observationDate_.copy();
    }

    public Period observationLag() {
        return observationLag_;
    }

    public CPI.InterpolationType interpolation() {
        return interpolation_;
    }

    public Frequency frequency() {
        return frequency_;
    }

    public ZeroInflationIndex cpiIndex() {
        return (ZeroInflationIndex) index();
    }

    @Override
    public double indexFixing() {
        return CPI.laggedFixing(cpiIndex(), observationDate_,
                observationLag_, interpolation_);
    }
}
