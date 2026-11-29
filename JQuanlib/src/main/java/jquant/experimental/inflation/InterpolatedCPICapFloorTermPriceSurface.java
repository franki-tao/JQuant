package jquant.experimental.inflation;

import jquant.Handle;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.math.Matrix;
import jquant.math.interpolations.Interpolation2D;
import jquant.math.interpolations.Interpolator2D;
import jquant.math.interpolations.impl.Bilinear;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;

import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close_enough;

/**
 * Interpolated CPI cap/floor term price surface.
 *
 * <p>Port of {@code InterpolatedCPICapFloorTermPriceSurface} from
 * {@code ql/experimental/inflation/cpicapfloortermpricesurface.hpp}.
 *
 * <p>Official template parameter {@code Interpolator2D} is passed to the
 * constructor here; {@code Bilinear} is the default kept by the official
 * template signature.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/cpicapfloortermpricesurface.hpp
 */
public class InterpolatedCPICapFloorTermPriceSurface
        extends CPICapFloorTermPriceSurface {

    // data for surfaces and curve
    private double[][] cPriceB_;
    private double[][] fPriceB_;
    private Interpolation2D capPrice_;
    private Interpolation2D floorPrice_;
    private final Interpolator2D interpolator2d_;

    public InterpolatedCPICapFloorTermPriceSurface(
            double nominal,
            double startRate,
            Period observationLag,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            ZeroInflationIndex zii,
            CPI.InterpolationType interpolationType,
            Handle<YieldTermStructure> yts,
            List<Double> cStrikes,
            List<Double> fStrikes,
            List<Period> cfMaturities,
            Matrix cPrice,
            Matrix fPrice) {
        this(nominal, startRate, observationLag, cal, bdc, dc, zii,
                interpolationType, yts, cStrikes, fStrikes, cfMaturities,
                cPrice, fPrice, new Bilinear());
    }

    public InterpolatedCPICapFloorTermPriceSurface(
            double nominal,
            double startRate,
            Period observationLag,
            Calendar cal,
            BusinessDayConvention bdc,
            DayCounter dc,
            ZeroInflationIndex zii,
            CPI.InterpolationType interpolationType,
            Handle<YieldTermStructure> yts,
            List<Double> cStrikes,
            List<Double> fStrikes,
            List<Period> cfMaturities,
            Matrix cPrice,
            Matrix fPrice,
            Interpolator2D interpolator2d) {
        super(nominal, startRate, observationLag, cal, bdc, dc, zii,
                interpolationType, yts, cStrikes, fStrikes, cfMaturities,
                cPrice, fPrice);
        interpolator2d_ = interpolator2d;
        performCalculations();
    }

    /**
     * Set up the interpolations for capPrice_ and floorPrice_: since we
     * know ATM, and we have single flows, we can use put/call parity to
     * extend the surfaces across all strikes.
     */
    public void performCalculations() {
        int nStrikes = cfStrikes_.size();
        int nMaturities = cfMaturities_.size();
        cPriceB_ = new double[nStrikes][nMaturities];
        fPriceB_ = new double[nStrikes][nMaturities];
        for (int i = 0; i < nStrikes; ++i) {
            for (int j = 0; j < nMaturities; ++j) {
                cPriceB_[i][j] = Double.NaN;
                fPriceB_[i][j] = Double.NaN;
            }
        }

        Handle<YieldTermStructure> yts = nominalTS_;
        QL_REQUIRE(!yts.empty(), "Yts is empty!!!");

        for (int j = 0; j < nMaturities; ++j) {
            Period mat = cfMaturities_.get(j);
            double df = yts.currentLink().discount(cpiOptionDateFromTenor(mat));
            double atmQuote = atmRate(cpiOptionDateFromTenor(mat));
            double atm = Math.pow(1.0 + atmQuote, mat.length());
            double S = atm * df;
            for (int i = 0; i < nStrikes; ++i) {
                double kQuote = cfStrikes_.get(i);
                double K = Math.pow(1.0 + kQuote, mat.length());
                int indF = indexOfStrike(fStrikes_, cfStrikes_.get(i));
                int indC = indexOfStrike(cStrikes_, cfStrikes_.get(i));
                boolean isFloorStrike = indF < fStrikes_.size();
                boolean isCapStrike = indC < cStrikes_.size();
                if (isFloorStrike) {
                    fPriceB_[i][j] = fPrice_.get(indF, j);
                    if (!isCapStrike) {
                        cPriceB_[i][j] = fPrice_.get(indF, j) + S - K * df;
                    }
                }
                if (isCapStrike) {
                    cPriceB_[i][j] = cPrice_.get(indC, j);
                    if (!isFloorStrike) {
                        fPriceB_[i][j] = cPrice_.get(indC, j) + K * df - S;
                    }
                }
            }
        }

        // check that all cells are filled
        for (int i = 0; i < nStrikes; ++i) {
            for (int j = 0; j < nMaturities; ++j) {
                QL_REQUIRE(!Double.isNaN(cPriceB_[i][j]),
                        "InterpolatedCPICapFloorTermPriceSurface: did not"
                                + " fill call price matrix at ("
                                + i + "," + j + "), this is unexpected");
                QL_REQUIRE(!Double.isNaN(fPriceB_[i][j]),
                        "InterpolatedCPICapFloorTermPriceSurface: did not"
                                + " fill floor price matrix at ("
                                + i + "," + j + "), this is unexpected");
            }
        }

        cfMaturityTimes_.clear();
        double[] maturityTimes = new double[nMaturities];
        for (int i = 0; i < nMaturities; i++) {
            double time = timeFromReference(
                    cpiOptionDateFromTenor(cfMaturities_.get(i)));
            cfMaturityTimes_.add(time);
            maturityTimes[i] = time;
        }

        double[] strikes = new double[nStrikes];
        for (int i = 0; i < nStrikes; ++i)
            strikes[i] = cfStrikes_.get(i);

        capPrice_ = interpolator2d_.interpolate(maturityTimes, strikes,
                cPriceB_);
        capPrice_.enableExtrapolation();

        floorPrice_ = interpolator2d_.interpolate(maturityTimes, strikes,
                fPriceB_);
        floorPrice_.enableExtrapolation();
    }

    private static int indexOfStrike(List<Double> strikes, double k) {
        for (int i = 0; i < strikes.size(); ++i) {
            if (close_enough(strikes.get(i), k))
                return i;
        }
        return strikes.size();
    }

    //! remember that the strike uses the quoting convention
    @Override
    public double price(Date d, double k) {
        double atm = atmRate(d);
        return k > atm ? capPrice(d, k) : floorPrice(d, k);
    }

    //! remember that the strike uses the quoting convention
    @Override
    public double capPrice(Date d, double k) {
        double t = timeFromReference(d);
        return capPrice_.value(t, k, capPrice_.allowsExtrapolation());
    }

    //! remember that the strike uses the quoting convention
    @Override
    public double floorPrice(Date d, double k) {
        double t = timeFromReference(d);
        return floorPrice_.value(t, k, floorPrice_.allowsExtrapolation());
    }
}
