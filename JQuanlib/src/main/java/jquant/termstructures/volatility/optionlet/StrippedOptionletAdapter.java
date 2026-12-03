package jquant.termstructures.volatility.optionlet;

import jquant.math.interpolations.CubicInterpolation;
import jquant.math.interpolations.LinearInterpolation;
import jquant.termstructures.SmileSection;
import jquant.termstructures.volatility.Sarb;
import jquant.termstructures.volatility.Sarb.VolatilityType;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.daycounters.Actual365Fixed;

import java.util.List;

/**
 * Adapter class for turning a StrippedOptionletBase object into an
 * OptionletVolatilityStructure.
 *
 * <p>Ported from QuantLib
 * {@code ql/termstructures/volatility/optionlet/strippedoptionletadapter.{hpp,cpp}}.
 *
 * <p>In the official implementation this class inherits from both
 * {@code OptionletVolatilityStructure} and {@code LazyObject}. Java has
 * single inheritance, so the lazy recalculation performed by
 * {@code performCalculations()} is reproduced here explicitly through
 * {@link #calculate()}.
 */
public class StrippedOptionletAdapter extends OptionletVolatilityStructure {

    private final StrippedOptionletBase optionletStripper_;
    private final int nInterpolations_;
    private final LinearInterpolation[] strikeInterpolations_;
    private boolean calculated_ = false;

    public StrippedOptionletAdapter(StrippedOptionletBase s) {
        super(s.settlementDays(), s.calendar(), s.businessDayConvention(),
                s.dayCounter());
        optionletStripper_ = s;
        nInterpolations_ = s.optionletMaturities();
        strikeInterpolations_ = new LinearInterpolation[nInterpolations_];
        registerWith(optionletStripper_);
    }

    @Override
    public Date maxDate() {
        return optionletStripper_.optionletFixingDates()
                .get(optionletStripper_.optionletFixingDates().size() - 1);
    }

    @Override
    public double minStrike() {
        return optionletStripper_.optionletStrikes(0).get(0);
    }

    @Override
    public double maxStrike() {
        List<Double> strikes = optionletStripper_.optionletStrikes(0);
        return strikes.get(strikes.size() - 1);
    }

    @Override
    public void update() {
        super.update();
        calculated_ = false;
    }

    /** Mirrors the official {@code Observer::deepUpdate()}. */
    public void deepUpdate() {
        optionletStripper_.update();
        update();
    }

    /** Mirrors the official {@code LazyObject::calculate()}. */
    public void calculate() {
        if (!calculated_) {
            calculated_ = true;
            try {
                performCalculations();
            } catch (RuntimeException e) {
                calculated_ = false;
                throw e;
            }
        }
    }

    /** Mirrors the official {@code LazyObject::performCalculations()}. */
    protected void performCalculations() {
        for (int i = 0; i < nInterpolations_; ++i) {
            List<Double> optionletStrikes = optionletStripper_.optionletStrikes(i);
            List<Double> optionletVolatilities =
                    optionletStripper_.optionletVolatilities(i);
            strikeInterpolations_[i] = new LinearInterpolation(
                    toArray(optionletStrikes), toArray(optionletVolatilities));
        }
    }

    @Override
    protected SmileSection smileSectionImpl(double t) {
        double[] optionletStrikes =
                toArray(optionletStripper_.optionletStrikes(0));
        double[] stddevs = new double[optionletStrikes.length];
        for (int i = 0; i < optionletStrikes.length; ++i)
            stddevs[i] = volatilityImpl(t, optionletStrikes[i]) * Math.sqrt(t);
        CubicInterpolation.BoundaryCondition bc =
                optionletStrikes.length >= 4
                        ? CubicInterpolation.BoundaryCondition.Lagrange
                        : CubicInterpolation.BoundaryCondition.SecondDerivative;
        return new CubicInterpolatedSmileSection(t, optionletStrikes, stddevs,
                Double.NaN, new Actual365Fixed(), volatilityType(),
                displacement(), bc);
    }

    @Override
    protected double volatilityImpl(double length, double strike) {
        calculate();

        double[] vol = new double[nInterpolations_];
        for (int i = 0; i < nInterpolations_; ++i)
            vol[i] = strikeInterpolations_[i].value(strike, true);

        double[] optionletTimes = optionletStripper_.optionletFixingTimes();
        LinearInterpolation timeInterpolator =
                new LinearInterpolation(optionletTimes, vol);
        return timeInterpolator.value(length, true);
    }

    @Override
    public Sarb.VolatilityType volatilityType() {
        return optionletStripper_.volatilityType();
    }

    @Override
    public double displacement() {
        return optionletStripper_.displacement();
    }

    public StrippedOptionletBase optionletStripper() {
        return optionletStripper_;
    }

    private static double[] toArray(List<Double> values) {
        double[] result = new double[values.size()];
        for (int i = 0; i < values.size(); ++i)
            result[i] = values.get(i);
        return result;
    }

    /**
     * The official adapter returns
     * {@code InterpolatedSmileSection<Cubic>}; JQuant's
     * {@link jquant.termstructures.volatility.InterpolatedSmileSection} is
     * linear-only, so the cubic variant needed here is reproduced locally
     * (plain standard deviations, cubic spline, clamped at zero volatility).
     */
    private static class CubicInterpolatedSmileSection extends SmileSection {

        private final double exerciseTimeSquareRoot_;
        private final double[] strikes_;
        private final double[] vols_;
        private final double atmLevel_;
        private final CubicInterpolation interpolation_;

        CubicInterpolatedSmileSection(double expiryTime,
                                      double[] strikes,
                                      double[] stdDevs,
                                      double atmLevel,
                                      DayCounter dc,
                                      VolatilityType type,
                                      double shift,
                                      CubicInterpolation.BoundaryCondition bc) {
            super(expiryTime, dc, type, shift);
            exerciseTimeSquareRoot_ = Math.sqrt(exerciseTime());
            strikes_ = strikes.clone();
            vols_ = new double[stdDevs.length];
            for (int i = 0; i < stdDevs.length; ++i)
                vols_[i] = stdDevs[i] / exerciseTimeSquareRoot_;
            atmLevel_ = atmLevel;
            interpolation_ = new CubicInterpolation(strikes_, vols_,
                    CubicInterpolation.DerivativeApprox.Spline, false,
                    bc, 0.0, bc, 0.0);
        }

        @Override
        public double minStrike() {
            return strikes_[0];
        }

        @Override
        public double maxStrike() {
            return strikes_[strikes_.length - 1];
        }

        @Override
        public double atmLevel() {
            return atmLevel_;
        }

        @Override
        protected double varianceImpl(double strike) {
            double v = volatilityImpl(strike);
            return v * v * exerciseTime();
        }

        @Override
        protected double volatilityImpl(double strike) {
            return Math.max(interpolation_.value(strike, true), 0.0);
        }
    }
}
