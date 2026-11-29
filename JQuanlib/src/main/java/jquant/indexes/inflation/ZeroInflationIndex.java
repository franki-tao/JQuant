package jquant.indexes.inflation;

import jquant.Currency;
import jquant.Handle;
import jquant.Settings;
import jquant.TimeSeries;
import jquant.indexes.Region;
import jquant.termstructures.inflation.Inflation;
import jquant.termstructures.inflation.ZeroInflationTermStructure;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base class for zero inflation indices.
 *
 * <p>Port of {@code ZeroInflationIndex} from
 * {@code ql/indexes/inflationindex.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.cpp
 */
public class ZeroInflationIndex extends InflationIndex {

    private final Handle<ZeroInflationTermStructure> zeroInflation_;

    public ZeroInflationIndex(String familyName,
                              Region region,
                              boolean revised,
                              Frequency frequency,
                              Period availabilityLag,
                              Currency currency,
                              Handle<ZeroInflationTermStructure> ts) {
        super(familyName, region, revised, frequency, availabilityLag, currency);
        this.zeroInflation_ = ts == null
                ? new Handle<>(null, false) : ts;
        registerWith(zeroInflation_.get());
    }

    public ZeroInflationIndex(String familyName,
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
        if (!needsForecast(fixingDate)) {
            double I1 = pastFixing(fixingDate);
            QL_REQUIRE(!Double.isNaN(I1),
                    "Missing " + name() + " fixing for "
                            + Inflation.inflationPeriod(fixingDate, frequency_).first);

            return I1;
        } else {
            return forecastFixing(fixingDate);
        }
    }

    @Override
    public double pastFixing(Date fixingDate) {
        Inflation.InflationPeriod p =
                Inflation.inflationPeriod(fixingDate, frequency_);
        TimeSeries<Double> ts = timeSeries();
        Double value = ts.getValue(p.first);
        return value == null ? Double.NaN : value;
    }

    public Date lastFixingDate() {
        TimeSeries<Double> fixings = timeSeries();
        QL_REQUIRE(!fixings.empty(), "no fixings stored for " + name());
        // attribute fixing to first day of the underlying period
        return Inflation.inflationPeriod(fixings.lastDate(), frequency_).first;
    }

    public Handle<ZeroInflationTermStructure> zeroInflationTermStructure() {
        return zeroInflation_;
    }

    public ZeroInflationIndex clone(Handle<ZeroInflationTermStructure> h) {
        return new ZeroInflationIndex(familyName_, region_, revised_,
                frequency_, availabilityLag_, currency_, h);
    }

    public boolean needsForecast(Date fixingDate) {
        Date today = Settings.instance.evaluationDate().Date();

        Inflation.InflationPeriod latestPossibleHistoricalFixingPeriod =
                Inflation.inflationPeriod(today.substract(availabilityLag_), frequency_);

        // Zero-index fixings are always non-interpolated.
        Inflation.InflationPeriod fixingPeriod =
                Inflation.inflationPeriod(fixingDate, frequency_);
        Date latestNeededDate = fixingPeriod.first;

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

    private double forecastFixing(Date fixingDate) {
        // the term structure is relative to the fixing value at the base date.
        Date baseDate = zeroInflation_.currentLink().baseDate();
        QL_REQUIRE(!needsForecast(baseDate),
                name() + " index fixing at base date " + baseDate
                        + " is not available");
        double baseFixing = fixing(baseDate);

        Inflation.InflationPeriod fixingPeriod =
                Inflation.inflationPeriod(fixingDate, frequency_);

        Date firstDateInPeriod = fixingPeriod.first;
        double Z1 = zeroInflation_.currentLink().zeroRate(firstDateInPeriod, false);
        double t1 = Inflation.inflationYearFraction(frequency_, false,
                zeroInflation_.currentLink().dayCounter(),
                baseDate, firstDateInPeriod);
        // During bootstrapping, extrapolated rates can temporarily go below -1.
        // Guard against pow of a negative base with non-integer exponent.
        if (Z1 <= -1.0)
            return 0.0;
        return baseFixing * Math.pow(1.0 + Z1, t1);
    }
}
