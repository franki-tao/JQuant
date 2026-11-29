package jquant.termstructures.inflation;

import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Piecewise zero-inflation term structure.
 *
 * <p>Port of {@code PiecewiseZeroInflationCurve<Interpolator, Bootstrap,
 * Traits>} from {@code ql/termstructures/inflation/piecewisezeroinflationcurve.hpp}.
 * The C++ template parameters are constructor arguments in Java: an
 * {@link Interpolator}, an optional {@link InflationGlobalBootstrap} (the
 * default is {@link InflationIterativeBootstrap}) and the zero-inflation
 * traits.  A {@link Supplier} of dates provides the lazy {@code baseDate}
 * constructor.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/piecewisezeroinflationcurve.hpp
 */
public class PiecewiseZeroInflationCurve extends InterpolatedZeroInflationCurve
        implements InflationCurve {

    private final List<InflationBootstrapHelper<?>> instruments_ = new ArrayList<>();
    private final double accuracy_;
    private final Supplier<Date> baseDateFunc_;
    private final InflationIterativeBootstrap bootstrap_;
    private final InflationGlobalBootstrap globalBootstrap_;
    private boolean calculated_ = false;

    public PiecewiseZeroInflationCurve(
            Date referenceDate,
            Date baseDate,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments) {
        this(referenceDate, baseDate, frequency, dayCounter, instruments,
                null, 1.0e-14, new Linear(), null);
    }

    public PiecewiseZeroInflationCurve(
            Date referenceDate,
            Date baseDate,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments,
            Seasonality seasonality) {
        this(referenceDate, baseDate, frequency, dayCounter, instruments,
                seasonality, 1.0e-14, new Linear(), null);
    }

    public PiecewiseZeroInflationCurve(
            Date referenceDate,
            Date baseDate,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments,
            Seasonality seasonality,
            double accuracy,
            Interpolator interpolator) {
        this(referenceDate, baseDate, frequency, dayCounter, instruments,
                seasonality, accuracy, interpolator, null);
    }

    /** Constructor selecting the official {@code GlobalBootstrap}. */
    public PiecewiseZeroInflationCurve(
            Date referenceDate,
            Date baseDate,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments,
            InflationGlobalBootstrap globalBootstrap) {
        this(referenceDate, baseDate, frequency, dayCounter, instruments,
                null, 1.0e-14, new Linear(), globalBootstrap);
    }

    /** Constructor with a lazy base date, as in the official
     *  {@code BaseDateFunc} overload. */
    public PiecewiseZeroInflationCurve(
            Date referenceDate,
            Supplier<Date> baseDateFunc,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments) {
        this(referenceDate, new Date(), frequency, dayCounter, instruments,
                null, 1.0e-14, new Linear(), null, baseDateFunc);
    }

    private PiecewiseZeroInflationCurve(
            Date referenceDate,
            Date baseDate,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments,
            Seasonality seasonality,
            double accuracy,
            Interpolator interpolator,
            InflationGlobalBootstrap globalBootstrap) {
        this(referenceDate, baseDate, frequency, dayCounter, instruments,
                seasonality, accuracy, interpolator, globalBootstrap, null);
    }

    private PiecewiseZeroInflationCurve(
            Date referenceDate,
            Date baseDate,
            Frequency frequency,
            DayCounter dayCounter,
            List<? extends InflationBootstrapHelper<ZeroInflationTermStructure>> instruments,
            Seasonality seasonality,
            double accuracy,
            Interpolator interpolator,
            InflationGlobalBootstrap globalBootstrap,
            Supplier<Date> baseDateFunc) {
        super(referenceDate, baseDate, frequency, dayCounter, seasonality, interpolator);
        QL_REQUIRE(instruments != null, "no bootstrap helpers given");
        instruments_.addAll(instruments);
        accuracy_ = accuracy;
        baseDateFunc_ = baseDateFunc;
        globalBootstrap_ = globalBootstrap;
        bootstrap_ = globalBootstrap == null ? new InflationIterativeBootstrap() : null;
        registerWithHelpers();
        if (globalBootstrap_ != null)
            globalBootstrap_.setup(this);
        else
            bootstrap_.setup(this);
    }

    private void registerWithHelpers() {
        for (InflationBootstrapHelper<?> helper : instruments_) {
            for (jquant.Quote quote : helper.notifications())
                registerWith(quote);
            for (jquant.patterns.Observable observable : helper.notificationObservables())
                registerWith(observable);
        }
    }

    private void calculate() {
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

    /** The lazy-object calculation hook. */
    protected void performCalculations() {
        if (baseDateFunc_ != null)
            baseDate_ = baseDateFunc_.get();
        if (globalBootstrap_ != null)
            globalBootstrap_.calculate();
        else
            bootstrap_.calculate();
    }

    @Override
    public void update() {
        super.update();
        if (calculated_) {
            calculated_ = false;
            notifyObservers();
        }
    }

    @Override
    public Date baseDate() {
        if (baseDateFunc_ != null)
            calculate();
        return super.baseDate();
    }

    @Override
    public Date maxDate() {
        calculate();
        return super.maxDate();
    }

    @Override
    public List<Date> dates() {
        calculate();
        return super.dates();
    }

    @Override
    public List<Double> times() {
        calculate();
        return super.times();
    }

    @Override
    public List<Double> data() {
        calculate();
        return super.data();
    }

    @Override
    public List<Map.Entry<Date, Double>> nodes() {
        calculate();
        return super.nodes();
    }

    @Override
    protected double zeroRateImpl(double t) {
        calculate();
        return super.zeroRateImpl(t);
    }

    @Override
    public InflationTermStructure termStructure() {
        return this;
    }

    @Override
    public List<? extends InflationBootstrapHelper<?>> instruments() {
        return instruments_;
    }

    @Override
    public InflationTraits traits() {
        return new ZeroInflationTraits();
    }

    @Override
    public Interpolator interpolator() {
        return curve_.interpolator_;
    }

    @Override
    public double accuracy() {
        return accuracy_;
    }

    @Override
    public boolean moving() {
        return moving_;
    }

    @Override
    public InflationCurveData curveData() {
        return curve_;
    }

    @Override
    public void rebuildInterpolation(Interpolator interpolator, int size) {
        curve_.rebuildInterpolation(interpolator, size);
    }

    @Override
    public void setCalculatedValue(boolean calculated) {
        calculated_ = calculated;
    }

    @Override
    public boolean calculatedValue() {
        return calculated_;
    }

    @Override
    public Date baseDateValue() {
        return baseDate_;
    }

    @Override
    public void setBaseDateValue(Date d) {
        baseDate_ = d;
    }
}
