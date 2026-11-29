package jquant.termstructures.inflation;

import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.DAYS;
import static jquant.time.TimeUnit.MONTHS;
import static jquant.time.TimeUnit.WEEKS;
import static jquant.time.TimeUnit.YEARS;

/**
 * Multiplicative seasonality in the price index (CPI/RPI/HICP/etc).
 *
 * <p>Port of {@code MultiplicativePriceSeasonality} from
 * {@code ql/termstructures/inflation/seasonality.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/seasonality.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/seasonality.cpp
 */
public class MultiplicativePriceSeasonality extends Seasonality {

    private Date seasonalityBaseDate_;
    private Frequency frequency_;
    private List<Double> seasonalityFactors_ = new ArrayList<>();

    public MultiplicativePriceSeasonality() {
    }

    public MultiplicativePriceSeasonality(Date seasonalityBaseDate,
                                          Frequency frequency,
                                          List<Double> seasonalityFactors) {
        set(seasonalityBaseDate, frequency, seasonalityFactors);
    }

    public void set(Date seasonalityBaseDate,
                    Frequency frequency,
                    List<Double> seasonalityFactors) {
        frequency_ = frequency;
        seasonalityFactors_ = new ArrayList<>(seasonalityFactors);
        seasonalityBaseDate_ = seasonalityBaseDate;
        validate();
    }

    public Date seasonalityBaseDate() {
        return seasonalityBaseDate_;
    }

    public Frequency frequency() {
        return frequency_;
    }

    public List<Double> seasonalityFactors() {
        return new ArrayList<>(seasonalityFactors_);
    }

    /** The factor returned is NOT normalized relative to ANYTHING. */
    public double seasonalityFactor(Date to) {
        Date from = seasonalityBaseDate();
        Frequency factorFrequency = frequency();
        int nFactors = seasonalityFactors().size();
        Period factorPeriod = new Period(factorFrequency);
        int which = 0;
        if (TimeUtils.equals(from, to)) {
            which = 0;
        } else {
            // days, weeks, months, years are the only time unit possibilities
            int diffDays = Math.abs((int) TimeUtils.daysBetween(from, to)); // in days
            int dir = 1;
            if (TimeUtils.greater(from, to))
                dir = -1;
            int diff;
            if (factorPeriod.units() == DAYS) {
                diff = dir * diffDays;
            } else if (factorPeriod.units() == WEEKS) {
                diff = dir * (diffDays / 7);
            } else if (factorPeriod.units() == MONTHS) {
                Inflation.InflationPeriod lim = Inflation.inflationPeriod(to, factorFrequency);
                diff = diffDays / (31 * factorPeriod.length());
                Date go = from.add(TimeUtils.multiply(dir * diff, factorPeriod));
                while (!(TimeUtils.leq(lim.first, go) && TimeUtils.leq(go, lim.second))) {
                    go = go.add(TimeUtils.multiply(dir, factorPeriod));
                    diff++;
                }
                diff = dir * diff;
            } else if (factorPeriod.units() == YEARS) {
                QL_FAIL("seasonality period time unit is not allowed to be : "
                        + factorPeriod.units());
                throw new IllegalArgumentException("seasonality period time unit is not allowed");
            } else {
                QL_FAIL("Unknown time unit: " + factorPeriod.units());
                throw new IllegalArgumentException("Unknown time unit");
            }
            // now adjust to the available number of factors, direction dependent
            if (dir == 1) {
                which = diff % nFactors;
            } else {
                which = (nFactors - (-diff % nFactors)) % nFactors;
            }
        }
        return seasonalityFactors().get(which);
    }

    @Override
    public double correctZeroRate(Date d, double r, InflationTermStructure iTS) {
        // Mimic the logic in ZeroInflationIndex::forecastFixing for choosing the
        // curveBaseDate and effective fixing date. This means that we should retrieve
        // the input seasonality adjustments when we look at I_{SA}(t) / I_{NSA}(t).
        Date curveBaseDate = iTS.baseDate();
        Date effectiveFixingDate = Inflation.inflationPeriod(d, iTS.frequency()).first;

        return seasonalityCorrection(r, effectiveFixingDate, iTS.dayCounter(),
                curveBaseDate, true);
    }

    @Override
    public double correctYoYRate(Date d, double r, InflationTermStructure iTS) {
        Inflation.InflationPeriod lim =
                Inflation.inflationPeriod(iTS.baseDate(), iTS.frequency());
        Date curveBaseDate = lim.second;
        return seasonalityCorrection(r, d, iTS.dayCounter(), curveBaseDate, false);
    }

    @Override
    public boolean isConsistent(InflationTermStructure iTS) {
        // If multi-year is the specification consistent with the term structure start date?
        // We do NOT test daily seasonality because this will, in general, never be consistent
        // given weekends, holidays, leap years, etc.
        if (frequency() == Frequency.DAILY)
            return true;
        if (frequency().getValue() == seasonalityFactors().size())
            return true;

        // how many years do you need to test?
        int nTest = seasonalityFactors().size() / frequency().getValue();
        // ... relative to the start of the inflation curve
        Inflation.InflationPeriod lim =
                Inflation.inflationPeriod(iTS.baseDate(), iTS.frequency());
        Date curveBaseDate = lim.second;
        double factorBase = seasonalityFactor(curveBaseDate);

        double eps = 0.00001;
        for (int i = 1; i < nTest; i++) {
            double factorAt = seasonalityFactor(curveBaseDate.add(new Period(i, YEARS)));
            QL_REQUIRE(Math.abs(factorAt - factorBase) < eps,
                    "seasonality is inconsistent with inflation term structure, factors "
                            + factorBase + " and later factor " + factorAt + ", " + i
                            + " years later from inflation curve with base date at "
                            + curveBaseDate);
        }

        return true;
    }

    protected void validate() {
        switch (frequency()) {
            case SEMIANNUAL:        //2
            case EVERY_FOURTH_MONTH: //3
            case QUARTERLY:         //4
            case BIMONTHLY:         //6
            case MONTHLY:           //12
            case BIWEEKLY:          // etc.
            case WEEKLY:
            case DAILY:
                QL_REQUIRE(!seasonalityFactors().isEmpty(),
                        "no seasonality factors given");
                QL_REQUIRE(seasonalityFactors().size() % frequency().getValue() == 0,
                        "For frequency " + frequency() + " require multiple of "
                                + frequency().getValue() + " factors "
                                + seasonalityFactors().size() + " were given.");
                break;
            default:
                QL_FAIL("bad frequency specified: " + frequency()
                        + ", only semi-annual through daily permitted.");
                break;
        }
    }

    protected double seasonalityCorrection(double rate,
                                           Date atDate,
                                           DayCounter dc,
                                           Date curveBaseDate,
                                           boolean isZeroRate) {
        // need _two_ corrections in order to get: seasonality =
        // factor[atDate-seasonalityBase] / factor[reference-seasonalityBase]
        // i.e. for ZERO inflation rates you have the true fixing at the curve base
        // so this factor must be normalized to one
        //      for YoY inflation rates your reference point is the year before
        double factorAt = seasonalityFactor(atDate);

        // Getting seasonality correction for either ZC or YoY
        double f;
        if (isZeroRate) {
            double factorBase = seasonalityFactor(curveBaseDate);
            double seasonalityAt = factorAt / factorBase;
            Inflation.InflationPeriod p = Inflation.inflationPeriod(atDate, frequency());
            double timeFromCurveBase = dc.yearFraction(curveBaseDate, p.first);
            f = Math.pow(seasonalityAt, 1 / timeFromCurveBase);
        } else {
            double factor1Ybefore =
                    seasonalityFactor(atDate.substract(new Period(1, YEARS)));
            f = factorAt / factor1Ybefore;
        }

        return (rate + 1) * f - 1;
    }
}
