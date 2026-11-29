package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.math.CommonUtil;
import jquant.math.Interpolation;
import jquant.math.interpolations.impl.BackwardFlat;
import jquant.math.interpolations.impl.Interpolator;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close;

/**
 * Default-probability term structure based on interpolation of survival
 * probabilities.
 *
 * <p>Port of
 * {@code ql/termstructures/credit/interpolatedsurvivalprobabilitycurve.hpp}.
 * The official class is a template over the interpolator; {@link BackwardFlat}
 * is used by the no-interpolator constructor, following the existing
 * {@link InterpolatedHazardRateCurve} port.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/interpolatedsurvivalprobabilitycurve.hpp
 */
public class InterpolatedSurvivalProbabilityCurve
        extends SurvivalProbabilityStructure {
    private final List<Date> dates_;
    private double[] times_;
    private final double[] data_;
    private final Interpolator interpolator_;
    private Interpolation interpolation_;

    public InterpolatedSurvivalProbabilityCurve(List<Date> dates,
                                                List<Double> probabilities,
                                                DayCounter dayCounter) {
        this(dates, probabilities, dayCounter, new NullCalendar());
    }

    public InterpolatedSurvivalProbabilityCurve(List<Date> dates,
                                                List<Double> probabilities,
                                                DayCounter dayCounter,
                                                Calendar calendar) {
        this(dates, probabilities, dayCounter, calendar,
                new ArrayList<>(), new ArrayList<>(), new BackwardFlat());
    }

    public InterpolatedSurvivalProbabilityCurve(List<Date> dates,
                                                List<Double> probabilities,
                                                DayCounter dayCounter,
                                                Interpolator interpolator) {
        this(dates, probabilities, dayCounter, new NullCalendar(),
                new ArrayList<>(), new ArrayList<>(), interpolator);
    }

    public InterpolatedSurvivalProbabilityCurve(List<Date> dates,
                                                List<Double> probabilities,
                                                DayCounter dayCounter,
                                                Calendar calendar,
                                                Interpolator interpolator) {
        this(dates, probabilities, dayCounter, calendar,
                new ArrayList<>(), new ArrayList<>(), interpolator);
    }

    public InterpolatedSurvivalProbabilityCurve(List<Date> dates,
                                                List<Double> probabilities,
                                                DayCounter dayCounter,
                                                Calendar calendar,
                                                List<Handle<Quote>> jumps,
                                                List<Date> jumpDates,
                                                Interpolator interpolator) {
        super(dates.get(0), calendar, dayCounter, jumps, jumpDates);
        dates_ = new ArrayList<>(dates.size());
        for (Date date : dates)
            dates_.add(date.copy());
        data_ = CommonUtil.toArray(probabilities);
        interpolator_ = interpolator;
        initialize();
    }

    @Override
    public Date maxDate() {
        return dates_.get(dates_.size() - 1).copy();
    }

    public List<Double> times() {
        List<Double> result = new ArrayList<>(times_.length);
        for (double time : times_)
            result.add(time);
        return result;
    }

    public List<Date> dates() {
        return new ArrayList<>(dates_);
    }

    public List<Double> data() {
        List<Double> result = new ArrayList<>(data_.length);
        for (double value : data_)
            result.add(value);
        return result;
    }

    public List<Double> survivalProbabilities() {
        return data();
    }

    @Override
    protected double survivalProbabilityImpl(double t) {
        if (t <= times_[times_.length - 1])
            return interpolation_.value(t, true);

        // flat hazard rate extrapolation
        double tMax = times_[times_.length - 1];
        double sMax = data_[data_.length - 1];
        double hazardMax = -interpolation_.derivative(tMax, false) / sMax;
        return sMax * Math.exp(-hazardMax * (t - tMax));
    }

    @Override
    protected double defaultDensityImpl(double t) {
        if (t <= times_[times_.length - 1])
            return -interpolation_.derivative(t, true);

        // flat hazard rate extrapolation
        double tMax = times_[times_.length - 1];
        double sMax = data_[data_.length - 1];
        double hazardMax = -interpolation_.derivative(tMax, false) / sMax;
        return sMax * hazardMax * Math.exp(-hazardMax * (t - tMax));
    }

    private void initialize() {
        QL_REQUIRE(dates_.size() >= interpolator_.getRequiredPoints(),
                "not enough input dates given");
        QL_REQUIRE(data_.length == dates_.size(),
                "dates/data count mismatch");
        QL_REQUIRE(data_[0] == 1.0,
                "the first probability must be == 1.0 "
                        + "to flag the corresponding date as reference date");

        setupTimes();

        for (int i = 1; i < dates_.size(); ++i) {
            QL_REQUIRE(data_[i] > 0.0, "negative probability");
            QL_REQUIRE(data_[i] <= data_[i - 1],
                    "negative hazard rate implied by the survival "
                            + "probability " + data_[i] + " at " + dates_.get(i)
                            + " (t=" + times_[i] + ") after the survival "
                            + "probability " + data_[i - 1] + " at "
                            + dates_.get(i - 1) + " (t=" + times_[i - 1] + ")");
        }

        interpolation_ = interpolator_.interpolate(times_, data_);
    }

    private void setupTimes() {
        Date referenceDate = dates_.get(0);
        times_ = new double[dates_.size()];
        times_[0] = dayCounter().yearFraction(referenceDate, dates_.get(0),
                new Date(), new Date());
        for (int i = 1; i < dates_.size(); i++) {
            QL_REQUIRE(TimeUtils.greater(dates_.get(i), dates_.get(i - 1)),
                    "dates not sorted: " + dates_.get(i) + " passed after "
                            + dates_.get(i - 1));
            times_[i] = dayCounter().yearFraction(referenceDate,
                    dates_.get(i), new Date(), new Date());
            QL_REQUIRE(!close(times_[i], times_[i - 1]),
                    "two passed dates (" + dates_.get(i - 1) + " and "
                            + dates_.get(i) + ") correspond to the same time "
                            + "under this curve's day count convention ("
                            + dayCounter() + ")");
        }
    }
}
