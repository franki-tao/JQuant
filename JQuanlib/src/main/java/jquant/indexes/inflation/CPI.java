package jquant.indexes.inflation;

import jquant.termstructures.inflation.Inflation;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.time.TimeUnit.DAYS;
import static jquant.time.TimeUnit.YEARS;

/**
 * Consumer price index interpolation utilities.
 *
 * <p>Port of the {@code CPI} struct and its {@code detail::CPI} helpers from
 * {@code ql/indexes/inflationindex.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/inflationindex.cpp
 */
public final class CPI {
    private CPI() {
    }

    /**
     * When you observe an index, how do you interpolate between fixings?
     *
     * <p>{@code AsIndex} was used to facilitate migration from the index to
     * the coupons using it; it is deprecated in version 1.43.
     */
    public enum InterpolationType {
        /** same interpolation as index.  Deprecated; use either Linear or Flat. */
        AsIndex(0),
        /** flat from previous fixing */
        Flat(1),
        /** linearly between bracketing fixings */
        Linear(2);

        private final int value;

        InterpolationType(int value) {
            this.value = value;
        }

        public int intValue() {
            return value;
        }

        public static InterpolationType fromValue(int value) {
            switch (value) {
                case 0:
                    return AsIndex;
                case 1:
                    return Flat;
                case 2:
                    return Linear;
                default:
                    throw new IllegalArgumentException("unknown CPI interpolation type");
            }
        }
    }

    /** Interpolated inflation fixing. */
    public static double laggedFixing(ZeroInflationIndex index,
                                      Date date,
                                      Period observationLag,
                                      InterpolationType interpolationType) {
        switch (interpolationType) {
            case AsIndex:
            case Flat: {
                Inflation.InflationPeriod fixingPeriod =
                        Inflation.inflationPeriod(date.substract(observationLag),
                                index.frequency());
                return index.fixing(fixingPeriod.first);
            }
            case Linear: {
                Inflation.InflationPeriod fixingPeriod =
                        Inflation.inflationPeriod(date.substract(observationLag),
                                index.frequency());
                Inflation.InflationPeriod interpolationPeriod =
                        Inflation.inflationPeriod(date, index.frequency());

                double I0 = index.fixing(fixingPeriod.first);

                if (TimeUtils.equals(date, interpolationPeriod.first)) {
                    // special case; no interpolation.  This avoids asking for
                    // the fixing at the end of the period, which might need a
                    // forecast curve to be set.
                    return I0;
                }

                Period oneDay = new Period(1, DAYS);

                double I1 = index.fixing(fixingPeriod.second.add(oneDay));

                return I0 + (I1 - I0)
                        * TimeUtils.daysBetween(interpolationPeriod.first, date)
                        / TimeUtils.daysBetween(interpolationPeriod.first,
                        interpolationPeriod.second.add(oneDay));
            }
            default:
                QL_FAIL("unknown CPI interpolation type: "
                        + interpolationType.intValue());
                throw new IllegalArgumentException("unknown CPI interpolation type");
        }
    }

    /** Interpolated year-on-year inflation rate. */
    public static double laggedYoYRate(YoYInflationIndex index,
                                       Date date,
                                       Period observationLag,
                                       InterpolationType interpolationType) {
        switch (interpolationType) {
            case AsIndex: {
                return index.fixing(date.substract(observationLag));
            }
            case Flat: {
                Inflation.InflationPeriod fixingPeriod =
                        Inflation.inflationPeriod(date.substract(observationLag),
                                index.frequency());
                return index.fixing(fixingPeriod.first);
            }
            case Linear: {
                if (index.ratio() && !index.needsForecast(date)) {
                    // in the case of a ratio, the convention seems to be to interpolate
                    // the underlying index fixings first, then take the ratio.  This is
                    // not the same as taking the ratios and then interpolate, which is
                    // equivalent to what the else clause does.
                    // However, we can only do this if the fixings we need are in the past,
                    // because forecasts need to be done through the YoY forecast curve,
                    // and not the underlying index.
                    ZeroInflationIndex underlying = index.underlyingIndex();
                    double Z1 = laggedFixing(underlying, date, observationLag,
                            InterpolationType.Linear);
                    double Z0 = laggedFixing(underlying, date.substract(new Period(1, YEARS)),
                            observationLag, InterpolationType.Linear);

                    return Z1 / Z0 - 1.0;
                } else {
                    Period oneDay = new Period(1, DAYS);

                    Inflation.InflationPeriod fixingPeriod =
                            Inflation.inflationPeriod(date.substract(observationLag),
                                    index.frequency());
                    Inflation.InflationPeriod interpolationPeriod =
                            Inflation.inflationPeriod(date, index.frequency());

                    double Y0 = index.fixing(fixingPeriod.first);

                    if (TimeUtils.equals(date, interpolationPeriod.first)) {
                        // special case; no interpolation anyway.
                        return Y0;
                    }

                    double Y1 = index.fixing(fixingPeriod.second.add(oneDay));

                    return Y0 + (Y1 - Y0)
                            * TimeUtils.daysBetween(interpolationPeriod.first, date)
                            / TimeUtils.daysBetween(interpolationPeriod.first,
                            interpolationPeriod.second.add(oneDay));
                }
            }
            default:
                QL_FAIL("unknown CPI interpolation type: "
                        + interpolationType.intValue());
                throw new IllegalArgumentException("unknown CPI interpolation type");
        }
    }

    // detail::CPI

    /** Returns either Flat or Linear depending on the interpolation type. */
    public static InterpolationType effectiveInterpolationType(InterpolationType type) {
        if (type == InterpolationType.AsIndex)
            return InterpolationType.Flat;
        return type;
    }

    /**
     * Returns either Flat or Linear depending on the combination of index and
     * interpolation type.
     */
    public static InterpolationType effectiveInterpolationType(InterpolationType type,
                                                               YoYInflationIndex index) {
        if (type == InterpolationType.AsIndex)
            return index.interpolated() ? InterpolationType.Linear : InterpolationType.Flat;
        return type;
    }

    /** Checks whether the interpolation type effectively results in Linear. */
    public static boolean isInterpolated(InterpolationType type) {
        return effectiveInterpolationType(type) == InterpolationType.Linear;
    }

    /** Checks whether the combination of index and type results in Linear. */
    public static boolean isInterpolated(InterpolationType type, YoYInflationIndex index) {
        return effectiveInterpolationType(type, index) == InterpolationType.Linear;
    }
}
