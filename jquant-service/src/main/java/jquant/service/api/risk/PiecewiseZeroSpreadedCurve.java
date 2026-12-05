package jquant.service.api.risk;

import jquant.Compounding;
import jquant.Handle;
import jquant.InterestRate;
import jquant.math.Interpolation;
import jquant.math.interpolations.LinearInterpolation;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Service-local piecewise continuous-zero spreaded curve (DON-83).
 *
 * <p>Mirrors QuantLib {@code InterpolatedPiecewiseZeroSpreadedTermStructure}
 * and existing {@code ZeroSpreadedTermStructure} arithmetic, with one
 * accepted refinement: {@link #maxDate()} returns the <em>base</em> curve
 * max date (not {@code min(base, last key)}), because spreads are already
 * flat outside the key grid.
 *
 * <p>Not a JQuanlib port — lives under the workbench risk package only.
 */
public final class PiecewiseZeroSpreadedCurve extends YieldTermStructure {

    private final Handle<YieldTermStructure> base_;
    private final Date[] dates_;
    private final double[] spreads_;
    private final double[] times_;
    private final double[] spreadValues_;
    private final Compounding comp_;
    private final Frequency freq_;
    private Interpolation interpolator_;

    public PiecewiseZeroSpreadedCurve(
            Handle<YieldTermStructure> base,
            Date[] keyDates,
            double[] spreads) {
        this(base, keyDates, spreads, Compounding.Continuous, Frequency.NO_FREQUENCY);
    }

    public PiecewiseZeroSpreadedCurve(
            Handle<YieldTermStructure> base,
            Date[] keyDates,
            double[] spreads,
            Compounding comp,
            Frequency freq) {
        // Same pattern as ZeroSpreadedTermStructure: forward date/day-count
        // accessors to the base curve; parent dayCounter may be null.
        super((DayCounter) null);
        QL_REQUIRE(base != null, "null base curve handle");
        QL_REQUIRE(keyDates != null && keyDates.length > 0, "no key dates given");
        QL_REQUIRE(spreads != null && spreads.length == keyDates.length,
                "spread and date arrays have different sizes");
        base_ = base;
        dates_ = keyDates.clone();
        spreads_ = spreads.clone();
        times_ = new double[dates_.length];
        spreadValues_ = new double[dates_.length];
        comp_ = comp;
        freq_ = freq;
        registerWith(base_.get());
        // Build times + interpolation before the first discount call.
        update();
    }

    @Override
    public DayCounter dayCounter() {
        return base_.currentLink().dayCounter();
    }

    @Override
    public Date referenceDate() {
        return base_.currentLink().referenceDate();
    }

    @Override
    public Calendar calendar() {
        return base_.currentLink().calendar();
    }

    @Override
    public int settlementDays() {
        return base_.currentLink().settlementDays();
    }

    /**
     * Refinement vs official QuantLib: do not clip to the last key date.
     * Spreads are flat outside the grid, so instruments that price on the
     * unbumped curve must still price here.
     */
    @Override
    public Date maxDate() {
        return base_.currentLink().maxDate();
    }

    @Override
    public void update() {
        if (!base_.empty()) {
            updateInterpolation();
            if (base_.currentLink().allowsExtrapolation()) {
                enableExtrapolation();
            } else {
                disableExtrapolation();
            }
        }
        notifyObservers();
    }

    @Override
    protected double discountImpl(double t) {
        if (t == 0.0) {
            return 1.0;
        }
        return Math.exp(-zeroYieldImpl(t) * t);
    }

    private double zeroYieldImpl(double t) {
        double spread = calcSpread(t);
        InterestRate zeroRate = base_.currentLink()
                .zeroRate(t, comp_, freq_, true);
        InterestRate spreadedRate = new InterestRate(
                zeroRate.rate() + spread,
                zeroRate.dayCounter(),
                zeroRate.compounding(),
                zeroRate.frequency());
        return spreadedRate.equivalentRate(
                Compounding.Continuous, Frequency.NO_FREQUENCY, t).rate();
    }

    /** Flat before first key and after last key; linear in between. */
    private double calcSpread(double t) {
        if (t <= times_[0]) {
            return spreadValues_[0];
        }
        if (t >= times_[times_.length - 1]) {
            return spreadValues_[spreadValues_.length - 1];
        }
        return interpolator_.value(t, true);
    }

    private void updateInterpolation() {
        for (int i = 0; i < dates_.length; i++) {
            times_[i] = timeFromReference(dates_[i]);
            spreadValues_[i] = spreads_[i];
        }
        // Recreate so LinearInterpolationImpl binds the current arrays.
        interpolator_ = new LinearInterpolation(times_, spreadValues_);
    }
}
