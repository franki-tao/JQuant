package jquant.indexes.inflation;

import jquant.Currency;
import jquant.Handle;
import jquant.Settings;
import jquant.TimeSeries;
import jquant.indexes.Region;
import jquant.termstructures.inflation.Inflation;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.MONTHS;
import static jquant.time.TimeUnit.YEARS;

/**
 * Base class for year-on-year inflation indices.
 *
 * <p>These may be quoted indices published on, say, Bloomberg, or can be
 * defined as the ratio of an index at different time points.
 *
 * <p>Port of {@code YoYInflationIndex} from
 * {@code ql/indexes/inflationindex.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.cpp
 */
public class YoYInflationIndex extends InflationIndex {

    /**
     * Indexes no longer interpolate; coupons do.  Kept for the official
     * deprecated interface and always false.
     */
    protected boolean interpolated_ = false;

    private final boolean ratio_;
    private final ZeroInflationIndex underlyingIndex_;
    private final Handle<YoYInflationTermStructure> yoyInflation_;

    /**
     * Constructor for year-on-year indices defined as a ratio.
     *
     * <p>An index built with this constructor won't store past fixings of its
     * own; they will be calculated as a ratio from the past fixings stored in
     * the underlying index.
     */
    public YoYInflationIndex(ZeroInflationIndex underlyingIndex,
                             Handle<YoYInflationTermStructure> ts) {
        super("YYR_" + underlyingIndex.familyName(),
                underlyingIndex.region(),
                underlyingIndex.revised(),
                underlyingIndex.frequency(),
                underlyingIndex.availabilityLag(),
                underlyingIndex.currency());
        this.ratio_ = true;
        this.underlyingIndex_ = underlyingIndex;
        this.yoyInflation_ = ts == null ? new Handle<>(null, false) : ts;
        registerWith(underlyingIndex_);
        registerWith(yoyInflation_.get());
    }

    /** Constructor for quoted year-on-year indices. */
    public YoYInflationIndex(String familyName,
                             Region region,
                             boolean revised,
                             Frequency frequency,
                             Period availabilityLag,
                             Currency currency,
                             Handle<YoYInflationTermStructure> ts) {
        super(familyName, region, revised, frequency, availabilityLag, currency);
        this.ratio_ = false;
        this.underlyingIndex_ = null;
        this.yoyInflation_ = ts == null ? new Handle<>(null, false) : ts;
        registerWith(yoyInflation_.get());
    }

    public YoYInflationIndex(String familyName,
                             Region region,
                             boolean revised,
                             Frequency frequency,
                             Period availabilityLag,
                             Currency currency) {
        this(familyName, region, revised, frequency, availabilityLag, currency, null);
    }

    /**
     * The forecastTodaysFixing parameter (required by the Index interface)
     * is currently ignored.
     */
    @Override
    public double fixing(Date fixingDate, boolean forecastTodaysFixing) {
        if (needsForecast(fixingDate)) {
            return forecastFixing(fixingDate);
        } else {
            return pastFixing(fixingDate);
        }
    }

    public Date lastFixingDate() {
        if (ratio()) {
            return underlyingIndex_.lastFixingDate();
        } else {
            TimeSeries<Double> fixings = timeSeries();
            QL_REQUIRE(!fixings.empty(), "no fixings stored for " + name());
            // attribute fixing to first day of the underlying period
            return Inflation.inflationPeriod(fixings.lastDate(), frequency_).first;
        }
    }

    /** Indexes no longer interpolate; coupons do. */
    public boolean interpolated() {
        return interpolated_;
    }

    public boolean ratio() {
        return ratio_;
    }

    public ZeroInflationIndex underlyingIndex() {
        return underlyingIndex_;
    }

    public Handle<YoYInflationTermStructure> yoyInflationTermStructure() {
        return yoyInflation_;
    }

    public YoYInflationIndex clone(Handle<YoYInflationTermStructure> h) {
        if (ratio_) {
            return new YoYInflationIndex(underlyingIndex_, h);
        } else {
            return new YoYInflationIndex(familyName_, region_, revised_,
                    frequency_, availabilityLag_, currency_, h);
        }
    }

    public boolean needsForecast(Date fixingDate) {
        Date today = Settings.instance.evaluationDate().Date();

        Inflation.InflationPeriod fixingPeriod =
                Inflation.inflationPeriod(fixingDate, frequency_);
        Date latestNeededDate = fixingPeriod.first;

        if (ratio()) {
            return underlyingIndex_.needsForecast(latestNeededDate);
        } else {
            Inflation.InflationPeriod latestPossibleHistoricalFixingPeriod =
                    Inflation.inflationPeriod(today.substract(availabilityLag_),
                            frequency_);

            if (TimeUtils.less(latestNeededDate,
                    latestPossibleHistoricalFixingPeriod.first)) {
                // the fixing date is well before the availability lag, so
                // we know that fixings must be provided.
                return false;
            } else if (TimeUtils.greater(latestNeededDate,
                    latestPossibleHistoricalFixingPeriod.second)) {
                // the fixing can't be available yet
                return true;
            } else {
                // we're not sure, but the fixing might be there so we check.
                Double f = timeSeries().getValue(latestNeededDate);
                return f == null;
            }
        }
    }

    @Override
    public double pastFixing(Date fixingDate) {
        if (ratio()) {
            CPI.InterpolationType interpolationType = interpolated_
                    ? CPI.InterpolationType.Linear : CPI.InterpolationType.Flat;

            double pastFixing = CPI.laggedFixing(underlyingIndex_, fixingDate,
                    new Period(0, MONTHS), interpolationType);
            double previousFixing = CPI.laggedFixing(underlyingIndex_,
                    fixingDate.substract(new Period(1, YEARS)),
                    new Period(0, MONTHS), interpolationType);

            return pastFixing / previousFixing - 1.0;
        } else {  // NOT ratio
            TimeSeries<Double> ts = timeSeries();
            Inflation.InflationPeriod period =
                    Inflation.inflationPeriod(fixingDate, frequency_);
            Date periodStart = period.first;
            Date periodEnd = period.second;

            Double yy0 = ts.getValue(periodStart);
            QL_REQUIRE(yy0 != null,
                    "Missing " + name() + " fixing for " + periodStart);

            boolean isInterpolated = interpolated();
            if (!isInterpolated || TimeUtils.equals(fixingDate, periodStart)) {
                return yy0;
            } else {
                double dp = TimeUtils.daysBetween(periodStart, periodEnd.add(1));
                double dl = TimeUtils.daysBetween(periodStart, fixingDate);
                Double yy1 = ts.getValue(periodEnd.add(1));
                QL_REQUIRE(yy1 != null,
                        "Missing " + name() + " fixing for " + periodEnd.add(1));
                return yy0 + (yy1 - yy0) * dl / dp;
            }
        }
    }

    private double forecastFixing(Date fixingDate) {
        Date d;
        boolean isInterpolated = interpolated();
        if (isInterpolated) {
            d = fixingDate;
        } else {
            // if the value is not interpolated use the starting value
            // by internal convention this will be consistent
            Inflation.InflationPeriod fixingPeriod =
                    Inflation.inflationPeriod(fixingDate, frequency_);
            d = fixingPeriod.first;
        }
        return yoyInflation_.currentLink().yoyRate(d);
    }
}
