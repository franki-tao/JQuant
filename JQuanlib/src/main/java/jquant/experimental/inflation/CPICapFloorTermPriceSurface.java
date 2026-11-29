package jquant.experimental.inflation;

import jquant.Handle;
import jquant.TermStructure;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.math.Matrix;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.Inflation;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Provides CPI cap/floor prices by interpolation and put/call parity
 * (not cap/floor/swap* parity).
 *
 * <p>The inflation index MUST contain a {@code ZeroInflationTermStructure}
 * as this is used to create ATM. Unlike YoY price surfaces we assume that
 * 1) an ATM {@code ZeroInflationTermStructure} is available and 2) that it
 * is safe to use it. This is supported by the fact that no stripping is
 * required for CPI cap/floors as they only give one flow.
 *
 * <p>CPI cap/floors have a single flow (unlike nominal caps) because they
 * observe cumulative inflation up to their maturity. Options are on
 * {@code CPI(T)/CPI(0)} but strikes are quoted for yearly average
 * inflation, so require transformation via {@code (1+quote)^T} to obtain
 * actual strikes. These are consistent with ZCIIS quoting conventions.
 *
 * <p>The observationLag is that for the referenced instrument prices.
 * Strikes are as-quoted not as-used.
 *
 * <p>Port of {@code CPICapFloorTermPriceSurface} from
 * {@code ql/experimental/inflation/cpicapfloortermpricesurface.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/cpicapfloortermpricesurface.hpp
 */
public abstract class CPICapFloorTermPriceSurface extends TermStructure {

    protected final ZeroInflationIndex zii_;
    protected final CPI.InterpolationType interpolationType_;
    protected final Handle<YieldTermStructure> nominalTS_;
    // data
    protected final List<Double> cStrikes_;
    protected final List<Double> fStrikes_;
    protected final List<Period> cfMaturities_;
    protected final List<Double> cfMaturityTimes_ = new ArrayList<>();
    protected final Matrix cPrice_;
    protected final Matrix fPrice_;
    // constructed
    protected final List<Double> cfStrikes_ = new ArrayList<>();
    private final double nominal_;
    private final BusinessDayConvention bdc_;
    private final Period observationLag_;
    private final double baseRate_;

    public CPICapFloorTermPriceSurface(double nominal,
                                       double baseRate,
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
        super(0, cal, dc);
        zii_ = zii;
        interpolationType_ = interpolationType;
        nominalTS_ = yts;
        cStrikes_ = new ArrayList<>(cStrikes);
        fStrikes_ = new ArrayList<>(fStrikes);
        cfMaturities_ = new ArrayList<>(cfMaturities);
        cPrice_ = cPrice;
        fPrice_ = fPrice;
        nominal_ = nominal;
        bdc_ = bdc;
        observationLag_ = observationLag;
        baseRate_ = baseRate;

        // does the index have a TS?
        QL_REQUIRE(zii_ != null
                        && !zii_.zeroInflationTermStructure().empty(),
                "ZITS missing from index");
        QL_REQUIRE(nominalTS_ != null && !nominalTS_.empty(),
                "nominal TS missing");

        // data consistency checking, enough data?
        QL_REQUIRE(fStrikes_.size() > 1, "not enough floor strikes");
        QL_REQUIRE(cStrikes_.size() > 1, "not enough cap strikes");
        QL_REQUIRE(cfMaturities_.size() > 1, "not enough maturities");
        QL_REQUIRE(fStrikes_.size() == fPrice.rows(),
                "floor strikes vs floor price rows not equal");
        QL_REQUIRE(cStrikes_.size() == cPrice.rows(),
                "cap strikes vs cap price rows not equal");
        QL_REQUIRE(cfMaturities_.size() == fPrice.cols(),
                "maturities vs floor price columns not equal");
        QL_REQUIRE(cfMaturities_.size() == cPrice.cols(),
                "maturities vs cap price columns not equal");

        // data has correct properties (positive, monotonic)?
        for (int j = 0; j < cfMaturities_.size(); j++) {
            QL_REQUIRE(TimeUtils.greater(cfMaturities_.get(j),
                            new Period(0, TimeUnit.DAYS)),
                    "non-positive maturities");
            if (j > 0) {
                QL_REQUIRE(TimeUtils.greater(cfMaturities_.get(j),
                                cfMaturities_.get(j - 1)),
                        "non-increasing maturities");
            }
            for (int i = 0; i < fPrice_.rows(); i++) {
                QL_REQUIRE(fPrice_.get(i, j) > 0.0,
                        "non-positive floor price: " + fPrice_.get(i, j));
                if (i > 0) {
                    QL_REQUIRE(fPrice_.get(i, j) >= fPrice_.get(i - 1, j),
                            "non-increasing floor prices");
                }
            }
            for (int i = 0; i < cPrice_.rows(); i++) {
                QL_REQUIRE(cPrice_.get(i, j) > 0.0,
                        "non-positive cap price: " + cPrice_.get(i, j));
                if (i > 0) {
                    QL_REQUIRE(cPrice_.get(i, j) <= cPrice_.get(i - 1, j),
                            "non-decreasing cap prices: "
                                    + cPrice_.get(i, j) + " then "
                                    + cPrice_.get(i - 1, j));
                }
            }
        }

        // Get the set of strikes, noting that repeats, overlaps are
        // expected between caps and floors but that no overlap in the
        // output is allowed so no repeats or overlaps are used
        cfStrikes_.clear();
        cfStrikes_.addAll(fStrikes_);
        double eps = 0.0000001;
        double maxFstrike = fStrikes_.get(fStrikes_.size() - 1);
        for (Double k : cStrikes_) {
            if (k > maxFstrike + eps)
                cfStrikes_.add(k);
        }

        // final consistency checking
        QL_REQUIRE(cfStrikes_.size() > 2, "overall not enough strikes");
        for (int i = 1; i < cfStrikes_.size(); i++) {
            QL_REQUIRE(cfStrikes_.get(i) > cfStrikes_.get(i - 1),
                    "cfStrikes not increasing");
        }
    }

    //! \name InflationTermStructure interface
    public Period observationLag() {
        return observationLag_;
    }

    public Frequency frequency() {
        return zeroInflationIndex().frequency();
    }

    public Date baseDate() {
        return zeroInflationIndex().zeroInflationTermStructure()
                .currentLink().baseDate();
    }

    public double baseRate() {
        return baseRate_;
    }

    //! \name inspectors
    /*! \note you don't know if price() is a cap or a floor without
              checking the ZeroInflation ATM level.
    */
    public double nominal() {
        return nominal_;
    }

    public BusinessDayConvention businessDayConvention() {
        return bdc_;
    }

    public ZeroInflationIndex zeroInflationIndex() {
        return zii_;
    }

    public double atmRate(Date maturity) {
        double F0 = CPI.laggedFixing(zii_, referenceDate(), observationLag_,
                interpolationType_);
        double F1 = CPI.laggedFixing(zii_, maturity, observationLag_,
                interpolationType_);

        double T = Inflation.inflationYearFraction(zii_.frequency(),
                CPI.isInterpolated(interpolationType_), dayCounter(),
                referenceDate().substract(observationLag_),
                maturity.substract(observationLag_));

        return T > 0.0 ? Math.pow(F1 / F0, 1 / T) - 1.0 : baseRate();
    }

    //! remember that the strikes use the quoting convention
    public double price(Period d, double k) {
        return price(cpiOptionDateFromTenor(d), k);
    }

    public double capPrice(Period d, double k) {
        return capPrice(cpiOptionDateFromTenor(d), k);
    }

    public double floorPrice(Period d, double k) {
        return floorPrice(cpiOptionDateFromTenor(d), k);
    }

    public abstract double price(Date d, double k);

    public abstract double capPrice(Date d, double k);

    public abstract double floorPrice(Date d, double k);

    public List<Double> strikes() {
        return cfStrikes_;
    }

    public List<Double> capStrikes() {
        return cStrikes_;
    }

    public List<Double> floorStrikes() {
        return fStrikes_;
    }

    public List<Period> maturities() {
        return cfMaturities_;
    }

    public Matrix capPrices() {
        return cPrice_;
    }

    public Matrix floorPrices() {
        return fPrice_;
    }

    public double minStrike() {
        return cfStrikes_.get(0);
    }

    public double maxStrike() {
        return cfStrikes_.get(cfStrikes_.size() - 1);
    }

    public Date minDate() {
        return referenceDate().add(cfMaturities_.get(0));
    }

    @Override
    public Date maxDate() {
        return referenceDate().add(cfMaturities_.get(cfMaturities_.size() - 1));
    }

    public Date cpiOptionDateFromTenor(Period p) {
        return calendar().adjust(referenceDate().add(p),
                businessDayConvention());
    }

    protected boolean checkStrike(double K) {
        return minStrike() <= K && K <= maxStrike();
    }

    protected boolean checkMaturity(Date d) {
        return TimeUtils.geq(d, minDate()) && TimeUtils.leq(d, maxDate());
    }
}
