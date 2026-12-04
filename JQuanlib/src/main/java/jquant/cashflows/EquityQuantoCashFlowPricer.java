package jquant.cashflows;

import jquant.Handle;
import jquant.Quote;
import jquant.indexes.EquityIndex;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.equityfx.BlackVolTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.QuantoTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;
import jquant.time.daycounters.Actual365Fixed;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Quanto equity cash-flow pricer.
 *
 * <p>Port of official {@code EquityQuantoCashFlowPricer} in
 * {@code ql/cashflows/equitycashflow.{hpp,cpp}}. The official class inherits
 * from {@code EquityCashFlowPricer}; in Java that base class already supplies
 * the observer/observable behaviour.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/equitycashflow.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/equitycashflow.cpp
 */
public class EquityQuantoCashFlowPricer extends EquityCashFlowPricer {

    private final Handle<YieldTermStructure> quantoCurrencyTermStructure_;
    private final Handle<BlackVolTermStructure> equityVolatility_;
    private final Handle<BlackVolTermStructure> fxVolatility_;
    private final Handle<Quote> correlation_;

    public EquityQuantoCashFlowPricer(
            Handle<YieldTermStructure> quantoCurrencyTermStructure,
            Handle<BlackVolTermStructure> equityVolatility,
            Handle<BlackVolTermStructure> fxVolatility,
            Handle<Quote> correlation) {
        quantoCurrencyTermStructure_ = quantoCurrencyTermStructure;
        equityVolatility_ = equityVolatility;
        fxVolatility_ = fxVolatility;
        correlation_ = correlation;
        registerWith(quantoCurrencyTermStructure_.get());
        registerWith(equityVolatility_.get());
        registerWith(fxVolatility_.get());
        registerWith(correlation_.get());
    }

    @Override
    public void initialize(final EquityCashFlow cashFlow) {
        if (!(cashFlow.index() instanceof EquityIndex))
            QL_FAIL("Equity index required.");
        index_ = (EquityIndex) cashFlow.index();

        baseDate_ = cashFlow.baseDate();
        fixingDate_ = cashFlow.fixingDate();
        QL_REQUIRE(TimeUtils.geq(fixingDate_, baseDate_),
                "Fixing date cannot fall before base date.");
        growthOnlyPayoff_ = cashFlow.growthOnly();

        QL_REQUIRE(!quantoCurrencyTermStructure_.empty(),
                "Quanto currency term structure handle cannot be empty.");
        QL_REQUIRE(!equityVolatility_.empty(),
                "Equity volatility term structure handle cannot be empty.");
        QL_REQUIRE(!fxVolatility_.empty(),
                "FX volatility term structure handle cannot be empty.");
        QL_REQUIRE(!correlation_.empty(), "Correlation handle cannot be empty.");

        QL_REQUIRE(TimeUtils.equals(quantoCurrencyTermStructure_.currentLink().referenceDate(),
                                equityVolatility_.currentLink().referenceDate()) &&
                        TimeUtils.equals(equityVolatility_.currentLink().referenceDate(),
                                fxVolatility_.currentLink().referenceDate()),
                "Quanto currency term structure, equity and FX volatility need to have the same "
                        + "reference date.");
    }

    @Override
    public double price() {
        double strike = index_.fixing(fixingDate_, false);
        Handle<YieldTermStructure> dividendHandle =
                configureDividendHandle(index_.equityDividendCurve());

        Handle<YieldTermStructure> quantoTermStructure =
                new Handle<>(new QuantoTermStructure(
                        dividendHandle,
                        quantoCurrencyTermStructure_,
                        index_.equityInterestRateCurve(),
                        equityVolatility_,
                        strike,
                        fxVolatility_,
                        1.0,
                        correlation_.currentLink().value()), true);
        EquityIndex quantoIndex =
                index_.clone(quantoCurrencyTermStructure_, quantoTermStructure,
                        index_.spot());

        double i0 = quantoIndex.fixing(baseDate_, false);
        double i1 = quantoIndex.fixing(fixingDate_, false);

        if (growthOnlyPayoff_)
            return i1 / i0 - 1.0;
        return i1 / i0;
    }

    /**
     * Official anonymous-namespace helper: an empty dividend handle is
     * replaced by a flat zero curve on the null calendar.
     */
    private static Handle<YieldTermStructure> configureDividendHandle(
            final Handle<YieldTermStructure> dividendHandle) {
        if (dividendHandle.empty()) {
            YieldTermStructure flatTs = new FlatForward(0, new NullCalendar(),
                    new Handle<>(new SimpleQuote(0.0), true),
                    new Actual365Fixed());
            return new Handle<>(flatTs, true);
        }
        return dividendHandle;
    }
}
