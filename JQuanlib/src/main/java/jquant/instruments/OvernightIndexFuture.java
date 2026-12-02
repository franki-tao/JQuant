package jquant.instruments;

import jquant.Compounding;
import jquant.Handle;
import jquant.Instrument;
import jquant.Quote;
import jquant.Settings;
import jquant.TimeSeries;
import jquant.cashflows.RateAveraging;
import jquant.indexes.OvernightIndex;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Future on a compounded overnight index investment.
 *
 * <p>Compatible with SOFR futures and Sonia futures available on CME and ICE
 * exchanges.
 *
 * <p>Port of official {@code ql/instruments/overnightindexfuture.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/overnightindexfuture.hpp
 */
public class OvernightIndexFuture extends Instrument {
    private final OvernightIndex overnightIndex_;
    private final Date valueDate_;
    private final Date maturityDate_;
    private final Handle<Quote> convexityAdjustment_;
    private final RateAveraging averagingMethod_;

    /** Official constructor with the default optional arguments. */
    public OvernightIndexFuture(OvernightIndex overnightIndex,
                                Date valueDate,
                                Date maturityDate) {
        this(overnightIndex, valueDate, maturityDate,
                new Handle<>(null, false), RateAveraging.Compound);
    }

    public OvernightIndexFuture(OvernightIndex overnightIndex,
                                Date valueDate,
                                Date maturityDate,
                                Handle<Quote> convexityAdjustment) {
        this(overnightIndex, valueDate, maturityDate, convexityAdjustment,
                RateAveraging.Compound);
    }

    /** Official constructor. */
    public OvernightIndexFuture(OvernightIndex overnightIndex,
                                Date valueDate,
                                Date maturityDate,
                                Handle<Quote> convexityAdjustment,
                                RateAveraging averagingMethod) {
        overnightIndex_ = overnightIndex;
        valueDate_ = valueDate == null ? new Date() : valueDate.copy();
        maturityDate_ = maturityDate == null ? new Date() : maturityDate.copy();
        convexityAdjustment_ = convexityAdjustment;
        averagingMethod_ = averagingMethod;
        QL_REQUIRE(overnightIndex_ != null, "null overnight index");
        registerWith(overnightIndex_);
        if (convexityAdjustment_ != null)
            registerWith(convexityAdjustment_.get());
        registerWith(Settings.instance.evaluationDate());
    }

    public double convexityAdjustment() {
        return convexityAdjustment_ == null || convexityAdjustment_.empty()
                ? 0.0 : convexityAdjustment_.getValue().value();
    }

    @Override
    public boolean isExpired() {
        // QuantLib detail::simple_event(maturityDate_).hasOccurred().
        Date today = Settings.instance.evaluationDate().Date().copy();
        return Settings.instance.includeReferenceDateEvents()
                ? TimeUtils.less(maturityDate_, today)
                : TimeUtils.leq(maturityDate_, today);
    }

    public OvernightIndex overnightIndex() {
        return overnightIndex_;
    }

    public Date valueDate() {
        return valueDate_.copy();
    }

    public Date maturityDate() {
        return maturityDate_.copy();
    }

    @Override
    protected void performCalculations() {
        double R = convexityAdjustment() + rate();
        NPV_ = 100.0 * (1.0 - R);
    }

    private double rate() {
        switch (averagingMethod_) {
            case Simple:
                return averagedRate();
            case Compound:
                return compoundedRate();
            default:
                QL_FAIL("unknown compounding convention ("
                        + averagingMethod_.ordinal() + ")");
                return Double.NaN;
        }
    }

    private double averagedRate() {
        Date today = Settings.instance.evaluationDate().Date().copy();
        Calendar calendar = overnightIndex_.fixingCalendar();
        DayCounter dayCounter = overnightIndex_.dayCounter();
        double avg = 0.0;
        Date d1 = valueDate_;
        // d1 could be a holiday
        Date fixingDate = calendar.adjust(d1, BusinessDayConvention.PRECEDING);
        double fwd;
        while (TimeUtils.less(d1, maturityDate_)) {
            Date d2 = calendar.advance(d1, 1, TimeUnit.DAYS);
            if (TimeUtils.less(fixingDate, today)) {
                Double stored = historicalFixing(fixingDate);
                QL_REQUIRE(!isMissing(stored),
                        "missing rate on " + fixingDate + " for index "
                                + overnightIndex_.name());
                fwd = stored;
            } else if (TimeUtils.equals(fixingDate, today)) {
                Double stored = historicalFixing(fixingDate);
                fwd = isMissing(stored) ? forecastFixing(fixingDate, d2) : stored;
            } else {
                fwd = forecastFixing(fixingDate, d2);
            }
            // The rate is accrued starting from d1 even when the fixing date
            // is earlier. d2 might be beyond the maturity date if the latter
            // is a holiday.
            Date accrualEnd = TimeUtils.less(d2, maturityDate_)
                    ? d2 : maturityDate_;
            avg += fwd * dayCounter.yearFraction(d1, accrualEnd);
            fixingDate = d2;
            d1 = d2;
        }

        return avg / dayCounter.yearFraction(valueDate_, maturityDate_);
    }

    private double compoundedRate() {
        Date today = Settings.instance.evaluationDate().Date().copy();
        Calendar calendar = overnightIndex_.fixingCalendar();
        DayCounter dayCounter = overnightIndex_.dayCounter();
        Handle<YieldTermStructure> forwardCurve =
                overnightIndex_.forwardingTermStructure();
        double prod = 1.0;
        Date forwardDiscountStart = valueDate_;
        if (TimeUtils.greater(today, valueDate_)) {
            // can't value on a weekend inside reference period because we
            // won't know the reset rate until start of next business day.
            // user can supply an estimate if they really want to do this
            today = calendar.adjust(today);
            forwardDiscountStart = today;
            // for valuations inside the reference period, index quotes must
            // have been populated in the history
            Date d1 = valueDate_;
            // d1 could be a holiday
            Date fixingDate = calendar.adjust(d1, BusinessDayConvention.PRECEDING);
            while (TimeUtils.less(d1, today)) {
                Double stored = historicalFixing(fixingDate);
                QL_REQUIRE(!isMissing(stored),
                        "missing rate on " + fixingDate + " for index "
                                + overnightIndex_.name());
                double r = stored;
                Date d2 = calendar.advance(d1, 1, TimeUnit.DAYS);
                // The rate is accrued starting from d1 even when the fixing
                // date is earlier. We can't get to the maturity date inside
                // this loop, so we don't need to cap d2 like in averagedRate.
                prod *= 1.0 + r * dayCounter.yearFraction(d1, d2);
                fixingDate = d2;
                d1 = d2;
            }
            // here d1 == today, and we might have today's fixing already
            if (TimeUtils.less(today, maturityDate_)) {
                Double stored = historicalFixing(today);
                if (!isMissing(stored)) {
                    double r = stored;
                    Date tomorrow = calendar.advance(today, 1, TimeUnit.DAYS);
                    Date accrualEnd = TimeUtils.less(tomorrow, maturityDate_)
                            ? tomorrow : maturityDate_;
                    prod *= 1.0 + r * dayCounter.yearFraction(today, accrualEnd);
                    forwardDiscountStart = accrualEnd;
                }
            }
        }
        // the telescopic part goes from the end of the last known fixing to
        // the maturity
        checkForecastStart(forwardDiscountStart);
        double forwardDiscount =
                forwardCurve.currentLink().discount(maturityDate_)
                        / forwardCurve.currentLink().discount(forwardDiscountStart);
        prod /= forwardDiscount;

        return (prod - 1.0) / dayCounter.yearFraction(valueDate_, maturityDate_);
    }

    private void checkForecastStart(Date d) {
        Handle<YieldTermStructure> forwardCurve =
                overnightIndex_.forwardingTermStructure();
        QL_REQUIRE(!forwardCurve.empty(),
                "null term structure set to this instance of "
                        + overnightIndex_.name());
        // rates between the evaluation date and a later reference date can't
        // be forecast
        QL_REQUIRE(TimeUtils.geq(d, forwardCurve.currentLink().referenceDate()),
                "cannot forecast " + overnightIndex_.name() + " rates from " + d
                        + ": the forwarding term structure starts on "
                        + forwardCurve.currentLink().referenceDate());
    }

    private double forecastFixing(Date fixingDate, Date end) {
        checkForecastStart(fixingDate);
        return overnightIndex_.forwardingTermStructure().currentLink()
                .forwardRate(fixingDate, end, overnightIndex_.dayCounter(),
                        Compounding.Simple, Frequency.ANNUAL, false)
                .rate();
    }

    private Double historicalFixing(Date fixingDate) {
        TimeSeries<Double> history = overnightIndex_.timeSeries();
        return history == null ? null : history.getValue(fixingDate);
    }

    private static boolean isMissing(Double value) {
        return value == null || value.isNaN();
    }
}
