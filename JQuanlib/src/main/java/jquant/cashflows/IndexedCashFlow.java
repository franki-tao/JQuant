package jquant.cashflows;

import jquant.CashFlow;
import jquant.Index;
import jquant.patterns.AcyclicVisitor;
import jquant.time.Date;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Cash flow dependent on an index ratio (not a coupon: no accruals).
 *
 * <p>Port of {@code IndexedCashFlow} from
 * {@code ql/cashflows/indexedcashflow.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/indexedcashflow.hpp
 */
public class IndexedCashFlow extends CashFlow {
    private final double notional_;
    private final Index index_;
    private final Date baseDate_, fixingDate_, paymentDate_;
    private final boolean growthOnly_;
    protected double amount_;

    public IndexedCashFlow(double notional,
                           Index index,
                           Date baseDate,
                           Date fixingDate,
                           Date paymentDate,
                           boolean growthOnly) {
        QL_REQUIRE(index != null, "no index provided");
        this.notional_ = notional;
        this.index_ = index;
        this.baseDate_ = baseDate.copy();
        this.fixingDate_ = fixingDate.copy();
        this.paymentDate_ = paymentDate.copy();
        this.growthOnly_ = growthOnly;
        registerWith(index_);
    }

    @Override
    public Date date() {
        return paymentDate_.copy();
    }

    @Override
    public Date exCouponDate() {
        return new Date();
    }

    public double notional() {
        return notional_;
    }

    public Date baseDate() {
        return baseDate_.copy();
    }

    public Date fixingDate() {
        return fixingDate_.copy();
    }

    public Index index() {
        return index_;
    }

    public boolean growthOnly() {
        return growthOnly_;
    }

    public double baseFixing() {
        return index_.fixing(baseDate(), false);
    }

    public double indexFixing() {
        return index_.fixing(fixingDate_, false);
    }

    @Override
    public double amount() {
        calculate();
        return amount_;
    }

    @Override
    public void performCalculations() {
        double I0 = baseFixing();
        double I1 = indexFixing();

        if (growthOnly_)
            amount_ = notional() * (I1 / I0 - 1.0);
        else
            amount_ = notional() * (I1 / I0);
    }

    @Override
    public void accept(AcyclicVisitor v) {
    }
}
