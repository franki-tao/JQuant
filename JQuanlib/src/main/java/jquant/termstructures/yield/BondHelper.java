package jquant.termstructures.yield;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.instruments.Bond;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.termstructures.YieldTermStructure;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Bond helper for curve bootstrap.
 *
 * <p>Official {@code BondHelper}. The constructor deliberately makes a
 * <b>slice copy</b> of the passed bond onto the {@link Bond} base
 * ({@code make_shared<Bond>(*bond)}): the helper owns a plain {@code Bond}
 * whose cash flows are shared with the original instrument. The original bond
 * is never used or re-priced by the helper, so callers may set their own
 * pricing engine on it.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/bondhelpers.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/bondhelpers.cpp
 */
public class BondHelper extends RateHelper {

    private final Bond bond_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private final Bond.Price.Type priceType_;

    public BondHelper(Handle<Quote> price, Bond bond) {
        this(price, bond, Bond.Price.Type.CLEAN);
    }

    public BondHelper(Handle<Quote> price, Bond bond,
                      Bond.Price.Type priceType) {
        super(price);
        bond_ = new Bond(bond);
        priceType_ = priceType;

        // the bond's last cashflow date, which can be later than
        // bond's maturity date because of adjustment
        latestRelevantDate_ = bond_.cashflows()
                .get(bond_.cashflows().size() - 1).date().copy();
        earliestDate_ = bond_.nextCashFlowDate();
        // Java RateHelper has no separate latestDate; the pillar is the last
        // cash flow, as in the other bond helper.
        pillarDate_ = latestRelevantDate_.copy();
        maturityDate_ = latestRelevantDate_.copy();

        bond_.setPricingEngine(
                new DiscountingBondEngine(termStructureHandle_));
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // do not set the relinkable handle as an observer -
        // force recalculation when needed
        termStructureHandle_.linkTo(termStructure, false);
        super.setTermStructure(termStructure);
    }

    @Override
    public double impliedQuote() {
        QL_REQUIRE(termStructure_ != null, "term structure not set");
        // we didn't register as observers - force calculation
        bond_.recalculate();

        switch (priceType_) {
            case CLEAN:
                return bond_.cleanPrice();

            case DIRTY:
                return bond_.dirtyPrice();

            default:
                QL_FAIL("This price type isn't implemented.");
        }
        return Double.NaN;
    }

    public Bond bond() {
        return bond_;
    }

    public Bond.Price.Type priceType() {
        return priceType_;
    }
}
