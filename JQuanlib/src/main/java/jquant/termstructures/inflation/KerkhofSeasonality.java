package jquant.termstructures.inflation;

import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;

import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.MONTHS;

/**
 * Kerkhof seasonality, a multiplicative seasonality with 12 monthly factors.
 *
 * <p>Port of {@code KerkhofSeasonality} from
 * {@code ql/termstructures/inflation/seasonality.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/seasonality.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/seasonality.cpp
 */
public class KerkhofSeasonality extends MultiplicativePriceSeasonality {

    public KerkhofSeasonality(Date seasonalityBaseDate,
                              List<Double> seasonalityFactors) {
        super(seasonalityBaseDate, Frequency.MONTHLY, seasonalityFactors);
    }

    @Override
    public double seasonalityFactor(Date to) {
        int dir = 1;
        Date from = seasonalityBaseDate();
        int fromMonth = from.month().getValue();
        int toMonth = to.month().getValue();

        Period factorPeriod = new Period(frequency());

        if (toMonth < fromMonth) {
            int dummy = fromMonth;
            fromMonth = toMonth;
            toMonth = dummy;
            dir = 0; // We calculate invers Factor in loop
        }

        QL_REQUIRE(seasonalityFactors().size() == 12
                        && factorPeriod.units() == MONTHS,
                "12 monthly seasonal factors needed for Kerkhof Seasonality:"
                        + " got " + seasonalityFactors().size());

        double seasonalCorrection = 1.0;
        for (int i = fromMonth; i < toMonth; i++) {
            seasonalCorrection *= seasonalityFactors().get(i);
        }

        if (dir == 0) // invers Factor required
            seasonalCorrection = 1 / seasonalCorrection;

        return seasonalCorrection;
    }

    @Override
    protected double seasonalityCorrection(double rate,
                                           Date atDate,
                                           DayCounter dc,
                                           Date curveBaseDate,
                                           boolean isZeroRate) {
        double indexFactor = this.seasonalityFactor(atDate);

        // Getting seasonality correction
        double f;
        if (isZeroRate) {
            Inflation.InflationPeriod lim =
                    Inflation.inflationPeriod(curveBaseDate, Frequency.MONTHLY);
            double timeFromCurveBase = dc.yearFraction(lim.first, atDate);
            f = Math.pow(indexFactor, 1 / timeFromCurveBase);
        } else {
            QL_FAIL("Seasonal Kerkhof model is not defined on YoY rates");
            throw new IllegalArgumentException("Seasonal Kerkhof model is not defined on YoY rates");
        }

        return (rate + 1) * f - 1;
    }
}
