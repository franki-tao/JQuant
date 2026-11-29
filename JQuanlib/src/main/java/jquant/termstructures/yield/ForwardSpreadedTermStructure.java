package jquant.termstructures.yield;

import jquant.Compounding;
import jquant.Handle;
import jquant.Quote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Frequency;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Term structure with an added spread on the instantaneous forward rate.
 *
 * <p>Port of {@code ForwardSpreadedTermStructure} from
 * {@code ql/termstructures/yield/forwardspreadedtermstructure.hpp}. It is the
 * analogue of the official
 * {@code RelativeDerivedYieldTermStructure<ZeroYieldStructure>} specialisation;
 * Java has no multiple inheritance, so the zero-yield discounting rule is
 * implemented directly here.
 *
 * <p>The structure remains linked to the original curve and to the spread
 * quote; changes in either are reflected here.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/forwardspreadedtermstructure.hpp
 */
public class ForwardSpreadedTermStructure extends RelativeDerivedYieldTermStructure {
    private final Handle<Quote> spread_;

    public ForwardSpreadedTermStructure(Handle<YieldTermStructure> originalCurve,
                                        Handle<Quote> spread) {
        super(originalCurve);
        QL_REQUIRE(spread != null, "null spread handle");
        spread_ = spread;
        // Official registers with the handle itself, so that relinking the
        // spread is observed as well as changes in the current quote.
        registerWith(spread_.get());
    }

    /** ZeroYieldStructure implementation. */
    protected double zeroYieldImpl(double t) {
        return originalCurve_.currentLink()
                .zeroRate(t, Compounding.Continuous, Frequency.NO_FREQUENCY, true)
                .rate() + spread_.getValue().value();
    }

    @Override
    protected double discountImpl(double t) {
        if (t == 0.0)
            return 1.0;

        double r = zeroYieldImpl(t);
        return Math.exp(-r * t);
    }
}
