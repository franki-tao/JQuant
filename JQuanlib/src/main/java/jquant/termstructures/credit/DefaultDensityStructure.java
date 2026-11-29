package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.math.Function;
import jquant.math.integrals.GaussChebyshevIntegration;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.List;

/**
 * Default-density term structure.
 *
 * <p>Adapter to {@link DefaultProbabilityTermStructure} allowing derived
 * classes to implement only {@link #defaultDensityImpl(double)}.
 * Survival/default probabilities and hazard rates are calculated from
 * default densities.
 *
 * <p>Port of {@code ql/termstructures/credit/defaultdensitystructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/defaultdensitystructure.hpp
 */
public abstract class DefaultDensityStructure
        extends DefaultProbabilityTermStructure {
    private static final GaussChebyshevIntegration integral =
            new GaussChebyshevIntegration(48);

    public DefaultDensityStructure() {
        super();
    }

    public DefaultDensityStructure(DayCounter dayCounter) {
        super(dayCounter);
    }

    public DefaultDensityStructure(DayCounter dayCounter,
                                   List<Handle<Quote>> jumps,
                                   List<Date> jumpDates) {
        super(dayCounter, jumps, jumpDates);
    }

    public DefaultDensityStructure(Date referenceDate,
                                   Calendar cal,
                                   DayCounter dayCounter) {
        super(referenceDate, cal, dayCounter);
    }

    public DefaultDensityStructure(Date referenceDate,
                                   Calendar cal,
                                   DayCounter dayCounter,
                                   List<Handle<Quote>> jumps,
                                   List<Date> jumpDates) {
        super(referenceDate, cal, dayCounter, jumps, jumpDates);
    }

    public DefaultDensityStructure(int settlementDays,
                                   Calendar cal,
                                   DayCounter dayCounter,
                                   List<Handle<Quote>> jumps,
                                   List<Date> jumpDates) {
        super(settlementDays, cal, dayCounter, jumps, jumpDates);
    }

    /**
     * Survival probability, implemented in terms of the default density as
     * {@code S(t) = 1 - integral(0, t) p(tau) dtau}.  The Gauss-Chebyshev
     * quadratures integrate over [-1,1], hence the remapping (and the
     * Jacobian term t/2).
     */
    @Override
    protected double survivalProbabilityImpl(double t) {
        Function remapped = x -> defaultDensityImpl((x + 1.0) * t / 2.0);
        double p = 1.0 - integral.value(remapped) * t / 2.0;
        // QL_ENSURE(P >= 0.0, "negative survival probability");
        return Math.max(p, 0.0);
    }
}
