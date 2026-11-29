package jquant.termstructures.inflation;

import jquant.math.interpolations.impl.Interpolator;
import jquant.math.interpolations.impl.Linear;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Inflation term structure based on interpolated year-on-year rates.
 *
 * <p>Port of {@code InterpolatedYoYInflationCurve} from
 * {@code ql/termstructures/inflation/interpolatedyoyinflationcurve.hpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/interpolatedyoyinflationcurve.hpp
 */
public class InterpolatedYoYInflationCurve extends YoYInflationTermStructure {

    protected final InflationCurveData curve_ = new InflationCurveData();

    public InterpolatedYoYInflationCurve(Date referenceDate,
                                         List<Date> dates,
                                         List<Double> rates,
                                         Frequency frequency,
                                         DayCounter dayCounter,
                                         Seasonality seasonality,
                                         Interpolator interpolator) {
        super(referenceDate,
                dates.isEmpty() ? new Date() : dates.get(0),
                rates.isEmpty() ? 0.0 : rates.get(0),
                frequency, dayCounter, seasonality);
        curve_.interpolator_ = interpolator == null ? new Linear() : interpolator;
        curve_.dates_ = new ArrayList<>(dates);

        QL_REQUIRE(curve_.dates_.size() > 1,
                "too few dates: " + curve_.dates_.size());

        QL_REQUIRE(rates.size() == curve_.dates_.size(),
                "indices/dates count mismatch: " + rates.size() + " vs "
                        + curve_.dates_.size());

        curve_.data_ = new double[rates.size()];
        for (int i = 0; i < rates.size(); i++)
            curve_.data_[i] = rates.get(i);
        for (int i = 1; i < curve_.dates_.size(); i++) {
            // YoY inflation data may be positive or negative but must be
            // greater than -1
            QL_REQUIRE(curve_.data_[i] > -1.0,
                    "year-on-year inflation data < -100 %");
        }

        curve_.setupTimes(curve_.dates_, referenceDate, dayCounter);
        curve_.setupInterpolation();
    }

    public InterpolatedYoYInflationCurve(Date referenceDate,
                                         List<Date> dates,
                                         List<Double> rates,
                                         Frequency frequency,
                                         DayCounter dayCounter) {
        this(referenceDate, dates, rates, frequency, dayCounter, null, new Linear());
    }

    public InterpolatedYoYInflationCurve(Date referenceDate,
                                         List<Date> dates,
                                         List<Double> rates,
                                         Frequency frequency,
                                         DayCounter dayCounter,
                                         Interpolator interpolator) {
        this(referenceDate, dates, rates, frequency, dayCounter, null, interpolator);
    }

    /**
     * Protected version for use when descendants don't want to (or can't)
     * provide the points for interpolation on construction.
     */
    protected InterpolatedYoYInflationCurve(Date referenceDate,
                                            Date baseDate,
                                            double baseYoYRate,
                                            Frequency frequency,
                                            DayCounter dayCounter,
                                            Seasonality seasonality,
                                            Interpolator interpolator) {
        super(referenceDate, baseDate, baseYoYRate, frequency, dayCounter, seasonality);
        curve_.interpolator_ = interpolator == null ? new Linear() : interpolator;
    }

    @Override
    public Date maxDate() {
        if (curve_.maxDate_ != null)
            return curve_.maxDate_;
        return curve_.dates_.get(curve_.dates_.size() - 1);
    }

    @Override
    protected double yoyRateImpl(double t) {
        return curve_.interpolation_.value(t, true);
    }

    public List<Date> dates() {
        return new ArrayList<>(curve_.dates_);
    }

    public List<Double> times() {
        List<Double> result = new ArrayList<>(curve_.times_.length);
        for (double t : curve_.times_)
            result.add(t);
        return result;
    }

    public List<Double> data() {
        List<Double> result = new ArrayList<>(curve_.data_.length);
        for (double d : curve_.data_)
            result.add(d);
        return result;
    }

    public List<Double> rates() {
        return data();
    }

    public List<Map.Entry<Date, Double>> nodes() {
        return curve_.nodes();
    }

    InflationCurveData curveData() {
        return curve_;
    }

    void resetTimes(List<Date> dates) {
        curve_.setupTimes(dates, referenceDate(), dayCounter());
    }

    void setDataFromRates(List<Double> rates) {
        curve_.data_ = new double[rates.size()];
        for (int i = 0; i < rates.size(); i++)
            curve_.data_[i] = rates.get(i);
    }

    void setMaxDate(Date d) {
        curve_.maxDate_ = d;
    }

    void setupInterpolation() {
        curve_.setupInterpolation();
    }

    Interpolator interpolator() {
        return curve_.interpolator_;
    }

    void setInterpolator(Interpolator i) {
        curve_.interpolator_ = i;
    }

    double accuracy() {
        return 1.0e-12;
    }

    @Override
    public String toString() {
        return "InterpolatedYoYInflationCurve[dates=" + curve_.dates_
                + ", data=" + Arrays.toString(curve_.data_) + "]";
    }
}
