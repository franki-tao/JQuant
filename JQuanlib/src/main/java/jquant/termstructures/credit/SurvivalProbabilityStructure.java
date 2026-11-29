package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;

import java.util.List;

/**
 * Survival-probability term structure.
 *
 * <p>Adapter to {@link DefaultProbabilityTermStructure} allowing derived
 * classes to implement only {@link #survivalProbabilityImpl(double)}.
 * Hazard rates and default densities are calculated from survival
 * probabilities.
 *
 * <p>Port of {@code ql/termstructures/credit/survivalprobabilitystructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/survivalprobabilitystructure.hpp
 */
public abstract class SurvivalProbabilityStructure
        extends DefaultProbabilityTermStructure {

    public SurvivalProbabilityStructure() {
        super();
    }

    public SurvivalProbabilityStructure(DayCounter dayCounter) {
        super(dayCounter);
    }

    public SurvivalProbabilityStructure(DayCounter dayCounter,
                                        List<Handle<Quote>> jumps,
                                        List<Date> jumpDates) {
        super(dayCounter, jumps, jumpDates);
    }

    public SurvivalProbabilityStructure(Date referenceDate,
                                        Calendar cal,
                                        DayCounter dayCounter) {
        super(referenceDate, cal, dayCounter);
    }

    public SurvivalProbabilityStructure(Date referenceDate,
                                        Calendar cal,
                                        DayCounter dayCounter,
                                        List<Handle<Quote>> jumps,
                                        List<Date> jumpDates) {
        super(referenceDate, cal, dayCounter, jumps, jumpDates);
    }

    public SurvivalProbabilityStructure(int settlementDays,
                                        Calendar cal,
                                        DayCounter dayCounter,
                                        List<Handle<Quote>> jumps,
                                        List<Date> jumpDates) {
        super(settlementDays, cal, dayCounter, jumps, jumpDates);
    }

    /**
     * Instantaneous default density at a given time, implemented in terms of
     * the survival probability as {@code p(t) = -d/dt S(t)}.  As in the
     * official class this uses numerical differentiation.
     */
    @Override
    protected double defaultDensityImpl(double t) {
        double dt = 0.0001;
        double t1 = Math.max(t - dt, 0.0);
        double t2 = t + dt;

        double p1 = survivalProbabilityImpl(t1);
        double p2 = survivalProbabilityImpl(t2);

        return (p1 - p2) / (t2 - t1);
    }
}
