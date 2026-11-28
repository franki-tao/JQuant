package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.math.Function;
import jquant.math.integrals.GaussChebyshevIntegration;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.calendars.NullCalendar;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Hazard-rate term structure.
 *
 * <p>Adapter to {@link DefaultProbabilityTermStructure} allowing derived
 * classes to implement only {@link #hazardRateImpl(double)}. Survival and
 * default probabilities are calculated from hazard rates, which are defined
 * with annual frequency and continuous compounding.
 *
 * <p>Port of {@code ql/termstructures/credit/hazardratestructure.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/hazardratestructure.hpp
 */
public abstract class HazardRateStructure extends DefaultProbabilityTermStructure {
    private static final GaussChebyshevIntegration integral =
            new GaussChebyshevIntegration(48);

    public HazardRateStructure() {
        super();
    }

    public HazardRateStructure(DayCounter dayCounter) {
        super(dayCounter);
    }

    public HazardRateStructure(DayCounter dayCounter,
                               List<Handle<Quote>> jumps,
                               List<Date> jumpDates) {
        super(dayCounter, jumps, jumpDates);
    }

    public HazardRateStructure(Date referenceDate,
                               Calendar cal,
                               DayCounter dayCounter,
                               List<Handle<Quote>> jumps,
                               List<Date> jumpDates) {
        super(referenceDate, cal != null ? cal : new NullCalendar(),
                dayCounter, jumps, jumpDates);
    }

    public HazardRateStructure(Date referenceDate,
                               Calendar cal,
                               DayCounter dayCounter) {
        this(referenceDate, cal, dayCounter, new ArrayList<>(), new ArrayList<>());
    }

    public HazardRateStructure(int settlementDays,
                               Calendar cal,
                               DayCounter dayCounter,
                               List<Handle<Quote>> jumps,
                               List<Date> jumpDates) {
        super(settlementDays, cal, dayCounter, jumps, jumpDates);
    }

    @Override
    protected double hazardRateImpl(double t) {
        QL_FAIL("hazardRateImpl() must be implemented by a class derived from "
                + "HazardRateStructure");
        return 0.0;
    }

    @Override
    protected double survivalProbabilityImpl(double t) {
        // The Gauss-Chebyshev quadratures integrate over [-1,1], hence the
        // remapping (and the Jacobian term t/2).
        Function remapped = x -> hazardRateImpl((x + 1.0) * t / 2.0);
        return Math.exp(-integral.value(remapped) * t / 2.0);
    }

    @Override
    protected double defaultDensityImpl(double t) {
        return hazardRateImpl(t) * survivalProbabilityImpl(t);
    }
}
