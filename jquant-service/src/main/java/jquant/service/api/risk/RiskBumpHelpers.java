package jquant.service.api.risk;

import jquant.Handle;
import jquant.Quote;
import jquant.indexes.OvernightIndex;
import jquant.quotes.SimpleQuote;
import jquant.service.common.QuantTypeMapper;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.ZeroSpreadedTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;

import java.util.Arrays;
import java.util.List;

/**
 * Request-local shift helpers for workbench risk metrics (DON-82 / DON-83).
 *
 * <p>No static mutable market state. Callers must keep QuantLib work inside
 * {@code QuantExecutionGuard} and must never insert returned curves into a
 * market cache.
 */
public final class RiskBumpHelpers {

    /** One market basis point of a continuous zero yield. */
    public static final double BP = 1.0e-4;

    /** Relative FX spot bump used for FX delta (1%). */
    public static final double FX_RELATIVE = 0.01;

    /**
     * Institutional key-rate tenors for bucketed IR01 (DON-83). Subset of
     * {@code OisCurveFactory.STANDARD_TENORS}; always return all 12 rows.
     */
    public static final List<String> KEY_RATE_TENORS = List.of(
            "1M", "3M", "6M", "1Y", "2Y", "3Y", "5Y", "7Y", "10Y", "15Y", "20Y", "30Y");

    private RiskBumpHelpers() {
    }

    /**
     * Wrap {@code base} in a request-local continuous zero-spreaded curve.
     * Calls {@link ZeroSpreadedTermStructure#update()} so extrapolation
     * tracks the base curve (the two-arg constructor does not do this).
     */
    public static YieldTermStructure zeroSpreaded(YieldTermStructure base, double spread) {
        if (base == null) {
            throw new IllegalArgumentException("base curve must not be null");
        }
        if (!Double.isFinite(spread)) {
            throw new IllegalArgumentException("spread must be finite");
        }
        ZeroSpreadedTermStructure spreaded = new ZeroSpreadedTermStructure(
                new Handle<>(base, true),
                new Handle<Quote>(new SimpleQuote(spread), true));
        spreaded.update();
        return spreaded;
    }

    /**
     * Calendar-advanced key-rate dates from {@code base.referenceDate()}.
     * Uses the overnight index fixing calendar with Modified Following when
     * an index is available; otherwise {@link NullCalendar}. These are
     * key-rate <em>grid</em> dates, not OIS helper {@code latestDate()}s.
     *
     * <p>{@code settlementDays} is accepted for call-site clarity (curve
     * provenance) but does not change the advance — keys start from the
     * curve reference date.
     */
    public static Date[] keyRateDates(
            YieldTermStructure base,
            OvernightIndex indexOrNull,
            int settlementDays) {
        if (base == null) {
            throw new IllegalArgumentException("base curve must not be null");
        }
        Calendar calendar = indexOrNull != null
                ? indexOrNull.fixingCalendar()
                : new NullCalendar();
        Date reference = base.referenceDate();
        Date[] dates = new Date[KEY_RATE_TENORS.size()];
        for (int i = 0; i < KEY_RATE_TENORS.size(); i++) {
            Period period = QuantTypeMapper.toPeriod(KEY_RATE_TENORS.get(i));
            Date advanced = calendar.advance(
                    reference, period, BusinessDayConvention.MODIFIED_FOLLOWING, false);
            if (!TimeUtils.greater(advanced, reference)) {
                throw new IllegalArgumentException(
                        "key-rate date for " + KEY_RATE_TENORS.get(i)
                                + " is not after referenceDate " + reference);
            }
            dates[i] = advanced;
        }
        return dates;
    }

    /**
     * Triangular / linear continuous-zero +{@code spread} at
     * {@code bucketIndex}, zeros elsewhere. Caller must not cache the result.
     */
    public static YieldTermStructure zeroSpreadedAtKeyRate(
            YieldTermStructure base,
            Date[] keyDates,
            int bucketIndex,
            double spread) {
        if (base == null) {
            throw new IllegalArgumentException("base curve must not be null");
        }
        if (keyDates == null || keyDates.length == 0) {
            throw new IllegalArgumentException("keyDates must not be empty");
        }
        if (bucketIndex < 0 || bucketIndex >= keyDates.length) {
            throw new IllegalArgumentException(
                    "bucketIndex out of range: " + bucketIndex);
        }
        if (!Double.isFinite(spread)) {
            throw new IllegalArgumentException("spread must be finite");
        }
        double[] spreads = new double[keyDates.length];
        Arrays.fill(spreads, 0.0);
        spreads[bucketIndex] = spread;
        // Constructor calls update() so times / interpolation are ready.
        return new PiecewiseZeroSpreadedCurve(
                new Handle<>(base, true), keyDates, spreads);
    }

    /** Spot × (1 + {@link #FX_RELATIVE}). */
    public static double bumpedFxSpot(double spot) {
        if (!Double.isFinite(spot) || spot <= 0.0) {
            throw new IllegalArgumentException("fx spot must be a positive finite number");
        }
        return spot * (1.0 + FX_RELATIVE);
    }
}
