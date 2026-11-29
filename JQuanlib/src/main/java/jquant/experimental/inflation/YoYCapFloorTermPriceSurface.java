package jquant.experimental.inflation;

import jquant.Handle;
import jquant.TermStructure;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.math.Matrix;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.YoYInflationTermStructure;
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
 * Year-on-year inflation cap and floor term-price structure.
 *
 * <p>Abstract base class, inheriting from {@code TermStructure}.  Since this
 * can create a YoY term structure it does take a YoY index.
 *
 * <p>Port of {@code YoYCapFloorTermPriceSurface} from
 * {@code ql/experimental/inflation/yoycapfloortermpricesurface.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/yoycapfloortermpricesurface.hpp
 */
public abstract class YoYCapFloorTermPriceSurface extends TermStructure {

    /** Pair of times and rates, as the official {@code std::pair}. */
    public static class TimeRates {
        public final List<Double> first = new ArrayList<>();
        public final List<Double> second = new ArrayList<>();
    }

    /** Pair of dates and rates, as the official {@code std::pair}. */
    public static class DateRates {
        public final List<Date> first = new ArrayList<>();
        public final List<Double> second = new ArrayList<>();
    }

    protected final int fixingDays_;
    protected final BusinessDayConvention bdc_;
    protected final YoYInflationIndex yoyIndex_;
    protected final Period observationLag_;
    protected final Handle<YieldTermStructure> nominalTS_;
    // data
    protected final List<Double> cStrikes_;
    protected final List<Double> fStrikes_;
    protected final List<Period> cfMaturities_;
    protected final List<Double> cfMaturityTimes_ = new ArrayList<>();
    protected final Matrix cPrice_;
    protected final Matrix fPrice_;
    protected final boolean indexIsInterpolated_;
    // constructed
    protected final List<Double> cfStrikes_ = new ArrayList<>();

    protected YoYCapFloorTermPriceSurface(int fixingDays,
                                          Period yyLag,
                                          YoYInflationIndex yii,
                                          CPI.InterpolationType interpolation,
                                          Handle<YieldTermStructure> nominal,
                                          DayCounter dc,
                                          Calendar cal,
                                          BusinessDayConvention bdc,
                                          List<Double> cStrikes,
                                          List<Double> fStrikes,
                                          List<Period> cfMaturities,
                                          Matrix cPrice,
                                          Matrix fPrice) {
        super(0, cal, dc);
        fixingDays_ = fixingDays;
        bdc_ = bdc;
        yoyIndex_ = yii;
        observationLag_ = yyLag;
        nominalTS_ = nominal;
        cStrikes_ = new ArrayList<>(cStrikes);
        fStrikes_ = new ArrayList<>(fStrikes);
        cfMaturities_ = new ArrayList<>(cfMaturities);
        cPrice_ = cPrice;
        fPrice_ = fPrice;
        indexIsInterpolated_ =
                CPI.isInterpolated(interpolation, yoyIndex_);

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
                            "non-decreasing cap prices");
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

    public boolean indexIsInterpolated() {
        return indexIsInterpolated_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    public Frequency frequency() {
        return yoyIndex_.frequency();
    }

    /** ATM YoY swaps from put-call parity on cap/floor data. */
    public abstract TimeRates atmYoYSwapTimeRates();

    public abstract DateRates atmYoYSwapDateRates();

    /** Derived from YoY swap rates. */
    public abstract YoYInflationTermStructure YoYTS();

    /** Index YoY is based on. */
    public YoYInflationIndex yoyIndex() {
        return yoyIndex_;
    }

    //! inspectors
    public BusinessDayConvention businessDayConvention() {
        return bdc_;
    }

    public int fixingDays() {
        return fixingDays_;
    }

    public abstract Date baseDate();

    public abstract double price(Date d, double k);

    public abstract double capPrice(Date d, double k);

    public abstract double floorPrice(Date d, double k);

    public abstract double atmYoYSwapRate(Date d, boolean extrapolate);

    public abstract double atmYoYRate(Date d, Period obsLag,
                                      boolean extrapolate);

    public double atmYoYSwapRate(Date d) {
        return atmYoYSwapRate(d, true);
    }

    public double atmYoYRate(Date d) {
        return atmYoYRate(d, new Period(-1, TimeUnit.DAYS), true);
    }

    public double atmYoYRate(Date d, Period obsLag) {
        return atmYoYRate(d, obsLag, true);
    }

    public double price(Period d, double k) {
        return price(yoyOptionDateFromTenor(d), k);
    }

    public double capPrice(Period d, double k) {
        return capPrice(yoyOptionDateFromTenor(d), k);
    }

    public double floorPrice(Period d, double k) {
        return floorPrice(yoyOptionDateFromTenor(d), k);
    }

    public double atmYoYSwapRate(Period d, boolean extrapolate) {
        return atmYoYSwapRate(yoyOptionDateFromTenor(d), extrapolate);
    }

    public double atmYoYSwapRate(Period d) {
        return atmYoYSwapRate(yoyOptionDateFromTenor(d), true);
    }

    public double atmYoYRate(Period d, Period obsLag, boolean extrapolate) {
        return atmYoYRate(yoyOptionDateFromTenor(d), obsLag, extrapolate);
    }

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

    public double minStrike() {
        return cfStrikes_.get(0);
    }

    public double maxStrike() {
        return cfStrikes_.get(cfStrikes_.size() - 1);
    }

    public Date minMaturity() {
        return referenceDate().add(cfMaturities_.get(0));
    }

    public Date maxMaturity() {
        return referenceDate().add(
                cfMaturities_.get(cfMaturities_.size() - 1));
    }

    public Date yoyOptionDateFromTenor(Period p) {
        return referenceDate().add(p);
    }

    protected boolean checkStrike(double k) {
        return minStrike() <= k && k <= maxStrike();
    }

    protected boolean checkMaturity(Date d) {
        return TimeUtils.geq(d, minMaturity())
                && TimeUtils.leq(d, maxMaturity());
    }
}
