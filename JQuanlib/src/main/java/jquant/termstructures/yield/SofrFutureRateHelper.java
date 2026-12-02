package jquant.termstructures.yield;

import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.RateAveraging;
import jquant.indexes.Sofr;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.Pillar;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Weekday;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * RateHelper for bootstrapping over CME SOFR futures.
 *
 * <p>It compounds overnight SOFR rates from the third Wednesday of the
 * reference month/year (inclusive) to the third Wednesday of the month one
 * Month/Quarter later (exclusive).
 *
 * <p>It requires the index history to be populated when the reference period
 * starts in the past.
 *
 * <p>Port of official
 * {@code ql/termstructures/yield/overnightindexfutureratehelper.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/overnightindexfutureratehelper.hpp
 */
public class SofrFutureRateHelper extends OvernightIndexFutureRateHelper {

    private static Date getSofrStart(Month month, int year, Frequency freq) {
        return freq == Frequency.MONTHLY
                ? new Date(1, month, year)
                : Date.nthWeekday(3, Weekday.WEDNESDAY, month, year);
    }

    private static Date getSofrEnd(Month month, int year, Frequency freq) {
        if (freq == Frequency.MONTHLY) {
            return Date.endOfMonth(new Date(1, month, year)).add(1);
        } else {
            Date d = getSofrStart(month, year, freq).add(new Period(freq));
            return Date.nthWeekday(3, Weekday.WEDNESDAY, d.month(), d.year());
        }
    }

    private static Handle<Quote> handleFromDouble(double value) {
        // Official handleFromVariant(0.0) creates a live SimpleQuote.
        return new Handle<>(new SimpleQuote(value), true);
    }

    public SofrFutureRateHelper(double price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq) {
        this(handleFromDouble(price), referenceMonth, referenceYear,
                referenceFreq, handleFromDouble(0.0),
                Pillar.Choice.LastRelevantDate, new Date());
    }

    public SofrFutureRateHelper(Handle<Quote> price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq) {
        this(price, referenceMonth, referenceYear, referenceFreq,
                handleFromDouble(0.0), Pillar.Choice.LastRelevantDate,
                new Date());
    }

    public SofrFutureRateHelper(double price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq,
                                double convexityAdjustment) {
        this(handleFromDouble(price), referenceMonth, referenceYear,
                referenceFreq, handleFromDouble(convexityAdjustment),
                Pillar.Choice.LastRelevantDate, new Date());
    }

    public SofrFutureRateHelper(double price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq,
                                double convexityAdjustment,
                                Pillar.Choice pillar) {
        this(handleFromDouble(price), referenceMonth, referenceYear,
                referenceFreq, handleFromDouble(convexityAdjustment), pillar,
                new Date());
    }

    public SofrFutureRateHelper(Handle<Quote> price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq,
                                Handle<Quote> convexityAdjustment) {
        this(price, referenceMonth, referenceYear, referenceFreq,
                convexityAdjustment, Pillar.Choice.LastRelevantDate,
                new Date());
    }

    public SofrFutureRateHelper(double price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq,
                                double convexityAdjustment,
                                Pillar.Choice pillar,
                                Date customPillarDate) {
        this(handleFromDouble(price), referenceMonth, referenceYear,
                referenceFreq, handleFromDouble(convexityAdjustment), pillar,
                customPillarDate);
    }

    /** Official constructor. */
    public SofrFutureRateHelper(Handle<Quote> price,
                                Month referenceMonth,
                                int referenceYear,
                                Frequency referenceFreq,
                                Handle<Quote> convexityAdjustment,
                                Pillar.Choice pillar,
                                Date customPillarDate) {
        super(price,
                getSofrStart(referenceMonth, referenceYear, referenceFreq),
                getSofrEnd(referenceMonth, referenceYear, referenceFreq),
                new Sofr(),
                convexityAdjustment,
                referenceFreq == Frequency.QUARTERLY
                        ? RateAveraging.Compound : RateAveraging.Simple,
                pillar, customPillarDate);
        QL_REQUIRE(referenceFreq == Frequency.QUARTERLY
                        || referenceFreq == Frequency.MONTHLY,
                "only monthly and quarterly SOFR futures accepted");
    }
}
