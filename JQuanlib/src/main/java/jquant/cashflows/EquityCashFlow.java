package jquant.cashflows;

import jquant.CashFlow;
import jquant.indexes.EquityIndex;
import jquant.time.Date;

import java.util.List;

/**
 * Cash flow dependent on the return of an equity index.
 *
 * <p>Port of official {@code EquityCashFlow} and the namespace-level
 * {@code setCouponPricer} helper in
 * {@code ql/cashflows/equitycashflow.{hpp,cpp}}.
 *
 * <p>The official {@code EquityQuantoCashFlowPricer} and
 * {@code QuantoTermStructure} are intentionally not ported: the total-return
 * swap suite never attaches a quanto pricer, and a stub could alter default
 * pricing.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/equitycashflow.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/equitycashflow.cpp
 */
public class EquityCashFlow extends IndexedCashFlow {

    private EquityCashFlowPricer pricer_;

    public EquityCashFlow(double notional,
                          EquityIndex index,
                          Date baseDate,
                          Date fixingDate,
                          Date paymentDate) {
        this(notional, index, baseDate, fixingDate, paymentDate, true);
    }

    public EquityCashFlow(double notional,
                          EquityIndex index,
                          Date baseDate,
                          Date fixingDate,
                          Date paymentDate,
                          boolean growthOnly) {
        super(notional, index, baseDate, fixingDate, paymentDate, growthOnly);
    }

    //! \name CashFlow interface
    //@{
    @Override
    public double amount() {
        if (pricer_ == null)
            return super.amount();
        pricer_.initialize(this);
        return notional() * pricer_.price();
    }
    //@}

    public void setPricer(final EquityCashFlowPricer pricer) {
        if (pricer_ != null)
            unregisterWith(pricer_);
        pricer_ = pricer;
        if (pricer_ != null)
            registerWith(pricer_);
        update();
    }

    public EquityCashFlowPricer pricer() {
        return pricer_;
    }

    /**
     * Official namespace-level {@code setCouponPricer(const Leg&,
     * const ext::shared_ptr<EquityCashFlowPricer>&)}.
     */
    public static void setCouponPricer(final List<CashFlow> leg,
                                       final EquityCashFlowPricer pricer) {
        for (CashFlow cashFlow : leg) {
            if (cashFlow instanceof EquityCashFlow equityCashFlow)
                equityCashFlow.setPricer(pricer);
        }
    }
}
