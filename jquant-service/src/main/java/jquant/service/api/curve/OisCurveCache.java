package jquant.service.api.curve;

import jquant.math.Interpolation;
import jquant.math.interpolations.impl.Interpolator;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.common.QuantTypeMapper;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.DiscountCurve;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.TimeUtils;
import jquant.time.calendars.NullCalendar;
import jquant.time.daycounters.Actual365Fixed;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Process-wide cache of bootstrapped OIS curves.
 *
 * <p>Bootstrapping an 18-pillar curve is the expensive part of a bond or swap
 * request. The cache stores an <b>immutable snapshot</b> of the solved curve
 * (node dates and node values in the trait's native representation, plus the
 * provenance needed to describe it). The live {@link PiecewiseYieldCurve}
 * and its {@code SimpleQuote} helpers are never shared: every lookup rebuilds
 * a fresh, local {@link YieldTermStructure} from the snapshot. Callers may
 * therefore price, relink or discard their curve without touching the cache.
 *
 * <p>The key is the full market input: evaluation date, currency, overnight
 * index, interpolation, settlement days and the ordered quote list
 * (tenor + exact rate bits). A coupon-only change reuses the curve; any quote
 * change misses and bootstraps once more. Entries are kept in a small
 * access-ordered LRU.
 *
 * <p>Only <em>market</em> curves belong in the LRU. Derived scenario curves
 * (for example the ±1bp parallel bumps used for DV01) are request-local
 * artifacts, not market states: callers must use {@link #resolveUncached}
 * for them so they never evict a live curve.
 *
 * <p>Thread safety: the snapshot map is guarded by its own monitor and every
 * returned curve is a new object. A concurrent duplicate miss may bootstrap
 * the same key twice; the second snapshot simply replaces the first and both
 * callers keep independent local curves.
 *
 * <p>The cache does not touch {@code Settings}; the caller must set the
 * evaluation date on the pricing worker first (the execution guard does).
 */
@Component
public class OisCurveCache {

    /** Small bound: a handful of currencies, dates and bump scenarios. */
    public static final int MAX_ENTRIES = 32;

    private final Map<Key, Snapshot> entries = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Returns a local curve for the request, bootstrapping once on a miss.
     * The returned curve is owned by the caller.
     */
    public ResolvedCurve resolve(OisBootstrapRequest request) {
        int settlementDays = settlementDays(request);
        Key key = Key.of(request, settlementDays);

        Snapshot snapshot;
        synchronized (entries) {
            snapshot = entries.get(key); // access-order LRU touch
        }
        boolean reused = snapshot != null;

        if (snapshot == null) {
            snapshot = bootstrapSnapshot(request, settlementDays);
            synchronized (entries) {
                entries.put(key, snapshot);
                while (entries.size() > MAX_ENTRIES) {
                    Key eldest = entries.keySet().iterator().next();
                    entries.remove(eldest);
                }
            }
        }

        return new ResolvedCurve(
                snapshot.newLocalCurve(), snapshot.summary(), reused, snapshot.discountNodes());
    }

    /**
     * Bootstraps a request-local curve that is <b>never</b> stored in the
     * market LRU. Intended for derived scenario curves (DV01 quote bumps,
     * what-ifs): they are computed once per request and must not evict a live
     * market curve or count as a cached market state.
     *
     * <p>The returned curve is owned by the caller, exactly as with
     * {@link #resolve}; the returned {@link ResolvedCurve#reused()} flag is
     * always false because no cache lookup is performed.
     */
    public ResolvedCurve resolveUncached(OisBootstrapRequest request) {
        Snapshot snapshot = bootstrapSnapshot(request, settlementDays(request));
        return new ResolvedCurve(
                snapshot.newLocalCurve(), snapshot.summary(), false, snapshot.discountNodes());
    }

    private static int settlementDays(OisBootstrapRequest request) {
        return request.settlementDays() != null
                ? request.settlementDays()
                : OisCurveFactory.DEFAULT_SETTLEMENT_DAYS;
    }

    private static Snapshot bootstrapSnapshot(OisBootstrapRequest request, int settlementDays) {
        Date evaluationDate = QuantTypeMapper.toQuantDate(request.evaluationDate());
        OisCurveFactory.BootstrappedOisCurve bootstrapped = OisCurveFactory.bootstrap(
                evaluationDate,
                request.currency(),
                request.overnightIndex(),
                request.interpolation(),
                settlementDays,
                request.quotes());
        return Snapshot.from(bootstrapped);
    }

    /** Number of cached snapshots (diagnostics and tests). */
    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    /** Drops all snapshots (tests and operational resets). */
    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
    }

    /**
     * A request-local curve plus the provenance to put in an API response.
     * {@code reused} is true when the bootstrap was skipped.
     *
     * <p>{@code discountNodes} is an additive snapshot view of the solved
     * curve: the reference date (discount 1.0) followed by every bootstrap
     * node sampled with {@link YieldTermStructure#discount(Date)}. Callers
     * that need a local {@link DiscountCurve} (for example the CDS ISDA
     * engine, which rejects the private {@code SnapshotCurve}) can rebuild
     * one without bootstrapping the OIS pillars a second time.
     */
    public record ResolvedCurve(
            YieldTermStructure curve,
            CurveSummary summary,
            boolean reused,
            DiscountNodes discountNodes) {
    }

    /**
     * Immutable discount-factor nodes sampled from a solved OIS curve.
     * Dates are sorted, the first date is the curve reference date and the
     * first discount factor is exactly 1.0, which is what the official
     * {@link DiscountCurve} requires.
     */
    public record DiscountNodes(List<Date> dates, List<Double> discountFactors) {
        public DiscountNodes {
            dates = List.copyOf(dates);
            discountFactors = List.copyOf(discountFactors);
        }

        /** Rebuilds a fresh request-local log-linear Act/365F discount curve. */
        public DiscountCurve toDiscountCurve() {
            return new DiscountCurve(dates, discountFactors, new Actual365Fixed());
        }

        /**
         * Cache-key signature for a credit bootstrap that consumes this
         * discount curve: every date serial and exact factor bit.
         */
        public List<Long> signature() {
            List<Long> result = new ArrayList<>(dates.size() * 2);
            for (int i = 0; i < dates.size(); i++) {
                result.add((long) dates.get(i).serialNumber());
                result.add(Double.doubleToLongBits(discountFactors.get(i)));
            }
            return List.copyOf(result);
        }
    }

    public record CurveSummary(
            String currency,
            String overnightIndex,
            String interpolation,
            String interpolatorTrait,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            LocalDate curveEnd,
            int settlementDays,
            String curveDayCounter) {
    }

    // ------------------------------------------------------------------
    // Key
    // ------------------------------------------------------------------

    private record QuoteKey(String tenor, long rateBits) {
        static QuoteKey of(OisBootstrapRequest.Quote quote) {
            return new QuoteKey(quote.tenor().trim().toUpperCase(), Double.doubleToLongBits(quote.rate()));
        }
    }

    private record Key(
            int evaluationDateSerial,
            String currency,
            String overnightIndex,
            String interpolation,
            int settlementDays,
            List<QuoteKey> quotes) {

        static Key of(OisBootstrapRequest request, int settlementDays) {
            List<QuoteKey> quoteKeys = new ArrayList<>(request.quotes().size());
            for (OisBootstrapRequest.Quote quote : request.quotes()) {
                quoteKeys.add(QuoteKey.of(quote));
            }
            return new Key(
                    QuantTypeMapper.toQuantDate(request.evaluationDate()).serialNumber(),
                    request.currency().trim().toUpperCase(),
                    request.overnightIndex().trim().toUpperCase(),
                    request.interpolation().trim().toUpperCase(),
                    settlementDays,
                    List.copyOf(quoteKeys));
        }
    }

    // ------------------------------------------------------------------
    // Immutable snapshot and local curve rebuild
    // ------------------------------------------------------------------

    private static final class Snapshot {
        private final String currency;
        private final String overnightIndex;
        private final String interpolationCode;
        private final String traitLabel;
        private final int settlementDays;
        private final LocalDate evaluationDate;
        private final Date referenceDate;
        private final Date curveEnd;
        private final List<Date> nodeDates;
        private final double[] nodeValues;
        private final BootstrapTraits traits;
        private final DiscountNodes discountNodes;

        private Snapshot(
                String currency,
                String overnightIndex,
                String interpolationCode,
                String traitLabel,
                int settlementDays,
                LocalDate evaluationDate,
                Date referenceDate,
                Date curveEnd,
                List<Date> nodeDates,
                double[] nodeValues,
                BootstrapTraits traits,
                DiscountNodes discountNodes) {
            this.currency = currency;
            this.overnightIndex = overnightIndex;
            this.interpolationCode = interpolationCode;
            this.traitLabel = traitLabel;
            this.settlementDays = settlementDays;
            this.evaluationDate = evaluationDate;
            this.referenceDate = referenceDate;
            this.curveEnd = curveEnd;
            this.nodeDates = nodeDates;
            this.nodeValues = nodeValues;
            this.traits = traits;
            this.discountNodes = discountNodes;
        }

        static Snapshot from(OisCurveFactory.BootstrappedOisCurve bootstrapped) {
            PiecewiseYieldCurve curve = bootstrapped.curve();
            List<Date> dates = new ArrayList<>();
            for (Date date : curve.dates()) {
                dates.add(date.copy());
            }
            // PiecewiseYieldCurve.data() returns its internal array.
            double[] values = curve.data().clone();
            OisCurveFactory.ResolvedOvernightIndex index = bootstrapped.resolvedIndex();
            OisCurveFactory.InterpolationSpec interpolation = bootstrapped.interpolation();
            Date referenceDate = bootstrapped.referenceDate().copy();
            return new Snapshot(
                    index.currency(),
                    index.overnightIndex(),
                    interpolation.code(),
                    interpolation.traitLabel(),
                    bootstrapped.settlementDays(),
                    QuantTypeMapper.toLocalDate(bootstrapped.evaluationDate()),
                    referenceDate,
                    curve.maxDate().copy(),
                    List.copyOf(dates),
                    values,
                    interpolation.traits(),
                    sampleDiscountNodes(curve, referenceDate, dates));
        }

        /**
         * Samples the solved curve at its node dates. The reference date is
         * always first with a discount factor of exactly 1.0, even when the
         * bootstrap did not include it in {@code curve.dates()}.
         */
        private static DiscountNodes sampleDiscountNodes(
                PiecewiseYieldCurve curve, Date referenceDate, List<Date> nodeDates) {
            List<Date> discountDates = new ArrayList<>(nodeDates.size() + 1);
            List<Double> discountFactors = new ArrayList<>(nodeDates.size() + 1);
            discountDates.add(referenceDate.copy());
            discountFactors.add(1.0);
            for (Date date : nodeDates) {
                if (date.serialNumber() == referenceDate.serialNumber()) {
                    continue;
                }
                discountDates.add(date.copy());
                discountFactors.add(curve.discount(date));
            }
            return new DiscountNodes(discountDates, discountFactors);
        }

        DiscountNodes discountNodes() {
            return discountNodes;
        }

        YieldTermStructure newLocalCurve() {
            // Fresh interpolator per rebuild: interpolator instances hold
            // configuration only, but not sharing them keeps the cache free
            // of any interpolation-side state.
            OisCurveFactory.InterpolationSpec interpolation =
                    OisCurveFactory.resolveInterpolation(interpolationCode);
            return new SnapshotCurve(
                    referenceDate.copy(),
                    curveEnd.copy(),
                    nodeDates,
                    nodeValues,
                    OisCurveFactory.CURVE_DAY_COUNTER,
                    traits,
                    interpolation.interpolator());
        }

        CurveSummary summary() {
            return new CurveSummary(
                    currency,
                    overnightIndex,
                    interpolationCode,
                    traitLabel,
                    evaluationDate,
                    QuantTypeMapper.toLocalDate(referenceDate),
                    QuantTypeMapper.toLocalDate(curveEnd),
                    settlementDays,
                    "ACT_365F");
        }
    }

    /**
     * Local read-only curve rebuilt from an immutable snapshot. It mirrors
     * the discount formulas of the matching {@link BootstrapTraits} so a hit
     * is numerically the same curve the bootstrap would have produced.
     *
     * <p>A bond can settle before the reference date of a T+n OIS curve (for
     * example a T+1 bond on a T+2 curve). Official term structures reject
     * dates before the reference date, so those dates are treated as
     * undiscounted (df = 1.0) here. This only affects the one-day settlement
     * stub; every cash flow is discounted normally.
     */
    private static final class SnapshotCurve extends YieldTermStructure {
        private final Date maxDate_;
        private final double[] times_;
        private final double[] data_;
        private final BootstrapTraits traits_;
        private final Interpolation interpolation_;

        SnapshotCurve(
                Date referenceDate,
                Date maxDate,
                List<Date> nodeDates,
                double[] nodeValues,
                DayCounter dayCounter,
                BootstrapTraits traits,
                Interpolator interpolator) {
            super(referenceDate, new NullCalendar(), dayCounter, new ArrayList<>(), new ArrayList<>());
            this.maxDate_ = maxDate;
            this.data_ = nodeValues.clone();
            this.times_ = new double[nodeDates.size()];
            for (int i = 0; i < nodeDates.size(); i++) {
                times_[i] = dayCounter.yearFraction(referenceDate, nodeDates.get(i));
            }
            this.traits_ = traits;
            this.interpolation_ = interpolator.interpolate(times_, data_);
        }

        @Override
        public Date maxDate() {
            return maxDate_.copy();
        }

        @Override
        public double discount(Date d, boolean extrapolate) {
            if (TimeUtils.less(d, referenceDate())) {
                return 1.0;
            }
            return super.discount(d, extrapolate);
        }

        @Override
        protected double discountImpl(double t) {
            if (traits_ == BootstrapTraits.Discount) {
                return discountFactor(t);
            }
            if (traits_ == BootstrapTraits.ZeroYield) {
                return zeroYieldDiscount(t);
            }
            if (traits_ == BootstrapTraits.ForwardRate) {
                return forwardRateDiscount(t);
            }
            throw new UnsupportedOperationException(
                    "OIS curve snapshots do not support traits " + traits_);
        }

        /** Mirrors {@link BootstrapTraits.Discount#discountImpl}. */
        private double discountFactor(double t) {
            double tMax = times_[times_.length - 1];
            if (t <= tMax) {
                return interpolation_.value(t, true);
            }
            double dMax = data_[data_.length - 1];
            double instFwdMax = -interpolation_.derivative(tMax, true) / dMax;
            return dMax * Math.exp(-instFwdMax * (t - tMax));
        }

        /** Mirrors {@link BootstrapTraits.ZeroYield#discountImpl}. */
        private double zeroYieldDiscount(double t) {
            if (t == 0.0) {
                return 1.0;
            }
            double tMax = times_[times_.length - 1];
            double r;
            if (t <= tMax) {
                r = interpolation_.value(t, true);
            } else {
                double zMax = data_[data_.length - 1];
                double instFwdMax = zMax + tMax * interpolation_.derivative(tMax, true);
                r = (zMax * tMax + instFwdMax * (t - tMax)) / t;
            }
            return Math.exp(-r * t);
        }

        /** Mirrors {@link BootstrapTraits.ForwardRate#discountImpl}. */
        private double forwardRateDiscount(double t) {
            if (t == 0.0) {
                return 1.0;
            }
            double maxTime = times_[times_.length - 1];
            double integral;
            if (t <= maxTime) {
                integral = interpolation_.primitive(t, true);
            } else {
                integral = interpolation_.primitive(maxTime, true)
                        + data_[data_.length - 1] * (t - maxTime);
            }
            return Math.exp(-(integral / t) * t);
        }
    }
}
