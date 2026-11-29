package jquant.cashflows;

import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.patterns.AcyclicVisitor;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Coupon paying the performance of a CPI (zero inflation) index relative to
 * the index value on the base date.
 *
 * <p>Port of {@code CPICoupon} from
 * {@code ql/cashflows/cpicoupon.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/cpicoupon.hpp
 */
public class CPICoupon extends InflationCoupon {
    protected double baseCPI_;
    protected final double fixedRate_;
    protected final CPI.InterpolationType observationInterpolation_;
    protected final Date baseDate_;

    /** Constructor taking the base CPI to be used in the calculations. */
    public CPICoupon(double baseCPI,
                     Date paymentDate,
                     double nominal,
                     Date startDate,
                     Date endDate,
                     ZeroInflationIndex index,
                     Period observationLag,
                     CPI.InterpolationType observationInterpolation,
                     DayCounter dayCounter,
                     double fixedRate,
                     Date refPeriodStart,
                     Date refPeriodEnd,
                     Date exCouponDate) {
        this(baseCPI, new Date(), paymentDate, nominal, startDate, endDate,
                index, observationLag, observationInterpolation, dayCounter,
                fixedRate, refPeriodStart, refPeriodEnd, exCouponDate);
    }

    /** Constructor taking a base date from which the base CPI is retrieved. */
    public CPICoupon(Date baseDate,
                     Date paymentDate,
                     double nominal,
                     Date startDate,
                     Date endDate,
                     ZeroInflationIndex index,
                     Period observationLag,
                     CPI.InterpolationType observationInterpolation,
                     DayCounter dayCounter,
                     double fixedRate,
                     Date refPeriodStart,
                     Date refPeriodEnd,
                     Date exCouponDate) {
        this(Double.NaN, baseDate, paymentDate, nominal, startDate, endDate,
                index, observationLag, observationInterpolation, dayCounter,
                fixedRate, refPeriodStart, refPeriodEnd, exCouponDate);
    }

    /**
     * Constructor taking both a base CPI and a base date; the base CPI wins
     * when both are given.
     */
    public CPICoupon(double baseCPI,
                     Date baseDate,
                     Date paymentDate,
                     double nominal,
                     Date startDate,
                     Date endDate,
                     ZeroInflationIndex index,
                     Period observationLag,
                     CPI.InterpolationType observationInterpolation,
                     DayCounter dayCounter,
                     double fixedRate,
                     Date refPeriodStart,
                     Date refPeriodEnd,
                     Date exCouponDate) {
        super(paymentDate, nominal, startDate, endDate, 0, index,
                observationLag, dayCounter, refPeriodStart, refPeriodEnd,
                exCouponDate);
        this.baseCPI_ = baseCPI;
        this.fixedRate_ = fixedRate;
        this.observationInterpolation_ = observationInterpolation;
        this.baseDate_ = baseDate == null ? new Date() : baseDate.copy();

        QL_REQUIRE(index_ != null, "no index provided");
        QL_REQUIRE(!Double.isNaN(baseCPI_) || !isEmpty(baseDate_),
                "baseCPI and baseDate can not be both null, provide a valid "
                        + "baseCPI or baseDate");
        QL_REQUIRE(Double.isNaN(baseCPI_) || Math.abs(baseCPI_) > 1e-16,
                "|baseCPI_| < 1e-16, future divide-by-zero problem");
    }

    private static boolean isEmpty(Date d) {
        return d == null || d.serialNumber() == 0;
    }

    public double fixedRate() {
        return fixedRate_;
    }

    public double baseCPI() {
        return baseCPI_;
    }

    public Date baseDate() {
        return baseDate_.copy();
    }

    public CPI.InterpolationType observationInterpolation() {
        return observationInterpolation_;
    }

    public ZeroInflationIndex cpiIndex() {
        return (ZeroInflationIndex) index_;
    }

    @Override
    public double accruedAmount(Date d) {
        if (jquant.time.TimeUtils.leq(d, accrualStartDate_)
                || jquant.time.TimeUtils.greater(d, paymentDate_)) {
            return 0.0;
        } else {
            QL_REQUIRE(pricer_ instanceof CPICouponPricer,
                    "pricer not set or of wrong type");
            CPICouponPricer pricer = (CPICouponPricer) pricer_;
            pricer.initialize(this);
            return nominal() * pricer.accruedRate(d) * accruedPeriod(d);
        }
    }

    /** The index value observed (with a lag) at the end date. */
    @Override
    public double indexFixing() {
        return CPI.laggedFixing(cpiIndex(), accrualEndDate(),
                observationLag(), observationInterpolation());
    }

    /** Ratio between the index fixing at the passed date and the base CPI. */
    public double indexRatio(Date d) {
        double i0 = baseCPI();

        if (Double.isNaN(i0))
            i0 = CPI.laggedFixing(cpiIndex(),
                    baseDate().add(observationLag()), observationLag(),
                    observationInterpolation());

        double i1 = CPI.laggedFixing(cpiIndex(), d, observationLag(),
                observationInterpolation());

        return i1 / i0;
    }

    /** The ratio between the end index fixing and the base CPI. */
    public double adjustedIndexGrowth() {
        return rate() / fixedRate_;
    }

    @Override
    protected boolean checkPricerImpl(InflationCouponPricer pricer) {
        return pricer instanceof CPICouponPricer;
    }

    @Override
    public void accept(AcyclicVisitor v) {
    }
}
