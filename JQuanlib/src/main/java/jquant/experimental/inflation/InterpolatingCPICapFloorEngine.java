package jquant.experimental.inflation;

import jquant.Handle;
import jquant.Option;
import jquant.indexes.inflation.CPI;
import jquant.instruments.CPICapFloor;
import jquant.termstructures.inflation.Inflation;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Engine for CPI cap/floors based on a price surface.
 *
 * <p>This engine only adds timing functionality (e.g. different lag)
 * with respect to an existing interpolated price surface.
 *
 * <p>Port of {@code InterpolatingCPICapFloorEngine} from
 * {@code ql/experimental/inflation/cpicapfloorengines.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/cpicapfloorengines.hpp
 */
public class InterpolatingCPICapFloorEngine extends CPICapFloor.engine {

    private final Handle<CPICapFloorTermPriceSurface> priceSurf_;

    public InterpolatingCPICapFloorEngine(
            Handle<CPICapFloorTermPriceSurface> priceSurf) {
        priceSurf_ = priceSurf;
        registerWith(priceSurf_.get());
    }

    @Override
    public void calculate() {
        double npv;

        // what is the difference between the observationLag of the surface
        // and the observationLag of the cap/floor?
        // \TODO next line will fail if units are different
        Period lagDiff = TimeUtils.subtract(arguments_.observationLag,
                priceSurf_.currentLink().observationLag());
        // next line will fail if units are different if Period() is not
        // well written
        QL_REQUIRE(TimeUtils.geq(lagDiff, new Period(0, TimeUnit.MONTHS)),
                "InterpolatingCPICapFloorEngine: lag difference must be"
                        + " non-negative: " + lagDiff);

        // we now need an effective maturity to use in the price surface
        // because this uses maturity of calibration instruments as its time
        // axis, N.B. this must also use the roll because the surface does
        Date effectiveMaturity = arguments_.payDate.substract(lagDiff);

        // what interpolation do we use? Index / flat / linear
        if (arguments_.observationInterpolation == CPI.InterpolationType.AsIndex) {
            // same as index means we can just use the price surface
            // since this uses the index
            if (arguments_.type == Option.Type.Call) {
                npv = priceSurf_.currentLink().capPrice(effectiveMaturity,
                        arguments_.strike);
            } else {
                npv = priceSurf_.currentLink().floorPrice(effectiveMaturity,
                        arguments_.strike);
            }
        } else {
            Inflation.InflationPeriod dd = Inflation.inflationPeriod(
                    effectiveMaturity, arguments_.index.frequency());
            double priceStart;

            if (arguments_.type == Option.Type.Call) {
                priceStart = priceSurf_.currentLink().capPrice(dd.first,
                        arguments_.strike);
            } else {
                priceStart = priceSurf_.currentLink().floorPrice(dd.first,
                        arguments_.strike);
            }

            // if we use a flat index vs the interpolated one ...
            if (arguments_.observationInterpolation
                    == CPI.InterpolationType.Flat) {
                // then use the price for the first day in the period
                // because the value cannot change after then
                npv = priceStart;
            } else {
                // linear interpolation will be very close
                Date priceEndDate = dd.second.add(new Period(1,
                        TimeUnit.DAYS));
                double priceEnd;
                if (arguments_.type == Option.Type.Call) {
                    priceEnd = priceSurf_.currentLink().capPrice(priceEndDate,
                            arguments_.strike);
                } else {
                    priceEnd = priceSurf_.currentLink().floorPrice(priceEndDate,
                            arguments_.strike);
                }

                // can't get to next period
                npv = priceStart + (priceEnd - priceStart)
                        * TimeUtils.substract(effectiveMaturity, dd.first)
                        / TimeUtils.substract(priceEndDate, dd.first);
            }
        }
        results_.value = npv;
    }

    public String name() {
        return "InterpolatingCPICapFloorEngine";
    }
}
