package jquant.termstructures.inflation;

import jquant.math.interpolations.impl.Interpolator;
import jquant.time.Date;

import java.util.List;

/**
 * Operations the inflation bootstrappers need from a piecewise inflation
 * curve.  This is the Java counterpart of the curve interface the official
 * {@code IterativeBootstrap<Curve>} and {@code GlobalBootstrap<Curve>}
 * templates rely on.
 */
public interface InflationCurve {

    InflationTermStructure termStructure();

    List<? extends InflationBootstrapHelper<?>> instruments();

    InflationTraits traits();

    Interpolator interpolator();

    double accuracy();

    boolean moving();

    Date referenceDate();

    double timeFromReference(Date d);

    InflationCurveData curveData();

    void rebuildInterpolation(Interpolator interpolator, int size);

    void setCalculatedValue(boolean calculated);

    boolean calculatedValue();

    Date baseDateValue();

    void setBaseDateValue(Date d);
}
