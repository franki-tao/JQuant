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

/**
 * Default-probability term structure based on interpolation of hazard rates.
 *
 * <p>Port of {@code ql/termstructures/credit/interpolatedhazardratecurve.hpp}.
 * The official class is a template over the interpolator; the CDS tests use
 * {@link BackwardFlat}, which is the default here.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/credit/interpolatedhazardratecurve.hpp
 */
public class InterpolatedHazardRateCurve extends HazardRateStructure {
    private final List<Date> dates_;
    private List<Double> times_;
    private final List<Double> data_;
    private final Interpolator interpolator_;
    private Interpolation interpolation_;

    public InterpolatedHazardRateCurve(List<Date> dates,
                                       List<Double> hazardRates,
                                       DayCounter dayCounter) {
        this(dates, hazardRates, dayCounter, new NullCalendar());
    }

    public InterpolatedHazardRateCurve(List<Date> dates,
                                       List<Double> hazardRates,
                                       DayCounter dayCounter,
                                       Calendar calendar) {
        this(dates, hazardRates, dayCounter, calendar,
                new ArrayList<>(), new ArrayList<>(), new BackwardFlat());
    }

    public InterpolatedHazardRateCurve(List<Date> dates,
                                       List<Double> hazardRates,
                                       DayCounter dayCounter,
                                       Interpolator interpolator) {
        this(dates, hazardRates, dayCounter, new NullCalendar(),
                new ArrayList<>(), new ArrayList<>(), interpolator);
    }

    public InterpolatedHazardRateCurve(List<Date> dates,
                                       List<Double> hazardRates,
                                       DayCounter dayCounter,
                                       Calendar calendar,
                                       Interpolator interpolator) {
        this(dates, hazardRates, dayCounter, calendar,
                new ArrayList<>(), new ArrayList<>(), interpolator);
    }

    public InterpolatedHazardRateCurve(List<Date> dates,
                                       List<Double> hazardRates,
                                       DayCounter dayCounter,
                                       Calendar calendar,
                                       List<Handle<Quote>> jumps,
                                       List<Date> jumpDates,
                                       Interpolator interpolator) {
        super(dates.get(0), calendar, dayCounter, jumps, jumpDates);
        dates_ = new ArrayList<>(dates.size());
        for (Date date : dates)
            dates_.add(date.copy());
        data_ = new ArrayList<>(hazardRates);
        interpolator_ = interpolator;
        initialize();
    }

    @Override
    public Date maxDate() {
        return dates_.get(dates_.size() - 1).copy();
    }

    public List<Double> times() {
        return new ArrayList<>(times_);
    }

    public List<Date> dates() {
        return new ArrayList<>(dates_);
    }

    public List<Double> data() {
        return new ArrayList<>(data_);
    }

    public List<Double> hazardRates() {
        return new ArrayList<>(data_);
    }

    @Override
    protected double hazardRateImpl(double t) {
        if (t <= times_.get(times_.size() - 1))
            return interpolation_.value(t, true);
        // flat hazard rate extrapolation
        return data_.get(data_.size() - 1);
    }

    @Override
    protected double survivalProbabilityImpl(double t) {
        if (t == 0.0)
            return 1.0;

        double integral;
        if (t <= times_.get(times_.size() - 1)) {
            integral = interpolation_.primitive(t, true);
        } else {
            // flat hazard rate extrapolation
            double lastTime = times_.get(times_.size() - 1);
            integral = interpolation_.primitive(lastTime, true)
                    + data_.get(data_.size() - 1) * (t - lastTime);
        }
        return Math.exp(-integral);
    }

    private void initialize() {
        QL_REQUIRE(dates_.size() >= interpolator_.getRequiredPoints(),
                "not enough input dates given");
        QL_REQUIRE(data_.size() == dates_.size(),
                "dates/data count mismatch");

        for (double hazardRate : data_)
            QL_REQUIRE(hazardRate >= 0.0, "negative hazard rate");

        setupTimes();
        interpolation_ = interpolator_.interpolate(
                CommonUtil.toArray(times_), CommonUtil.toArray(data_));
    }

    private void setupTimes() {
        Date referenceDate = dates_.get(0);
        times_ = CommonUtil.ArrayInit(dates_.size());
        times_.set(0, dayCounter().yearFraction(referenceDate, dates_.get(0),
                new Date(), new Date()));
        for (int i = 1; i < dates_.size(); i++) {
            QL_REQUIRE(TimeUtils.greater(dates_.get(i), dates_.get(i - 1)),
                    "dates not sorted: " + dates_.get(i) + " passed after "
                            + dates_.get(i - 1));
            times_.set(i, dayCounter().yearFraction(referenceDate, dates_.get(i),
                    new Date(), new Date()));
            QL_REQUIRE(!jquant.math.MathUtils.close(times_.get(i), times_.get(i - 1)),
                    "two passed dates (" + dates_.get(i - 1) + " and "
                            + dates_.get(i) + ") correspond to the same time "
                            + "under this curve's day count convention ("
                            + dayCounter() + ")");
        }
    }
}
