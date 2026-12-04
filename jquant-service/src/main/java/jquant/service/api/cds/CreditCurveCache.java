package jquant.service.api.cds;

import jquant.Handle;
import jquant.instruments.CreditDefaultSwap;
import jquant.math.interpolations.impl.BackwardFlat;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.common.QuantTypeMapper;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.credit.DefaultProbabilityHelper;
import jquant.termstructures.credit.FlatHazardRate;
import jquant.termstructures.credit.HazardRateTraits;
import jquant.termstructures.credit.InterpolatedHazardRateCurve;
import jquant.termstructures.credit.PiecewiseDefaultCurve;
import jquant.termstructures.credit.SpreadCdsHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.calendars.WeekendsOnly;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Process-wide cache of bootstrapped default-probability (credit) curves.
 *
 * <p>Follows the {@code OisCurveCache} / {@code SwaptionVolCache} pattern: an
 * access-ordered LRU of immutable snapshots. A snapshot holds node dates and
 * node values plus provenance, never a live {@link PiecewiseDefaultCurve},
 * {@link SpreadCdsHelper} or {@code SimpleQuote} graph. Every lookup rebuilds
 * a fresh request-local curve from the snapshot, so callers may price, relink
 * or discard it without touching the cache.
 *
 * <p>The key covers the evaluation date, recovery, day counter, interpolation,
 * the pricing engine used by the bootstrap helpers, the date-generation rule,
 * the ordered pillar (or flat-hazard) inputs, and a signature of the exact
 * discount curve consumed by the bootstrap. A rates change therefore misses
 * instead of silently reusing a credit curve bootstrapped on stale discount
 * factors.
 *
 * <p>Only market curves belong in the LRU. The 1 bp par-spread bump used for
 * CS01 is request-local: callers must use {@link #resolveUncached} so it never
 * evicts a market curve.
 *
 * <p>The cache does not touch {@code Settings}; the caller must set the
 * evaluation date on the pricing worker first (the execution guard does).
 */
@Component
public class CreditCurveCache {

    public static final int MAX_ENTRIES = 32;

    private static final String ISDA_HELPER_FAILURE =
            "Credit curve must be flat forward interpolated";

    private final Map<Key, Snapshot> entries = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Returns a local curve for the request, bootstrapping once on a miss.
     * The returned curve is owned by the caller.
     */
    public ResolvedCreditCurve resolve(Spec spec) {
        Key key = Key.of(spec);

        Snapshot snapshot;
        synchronized (entries) {
            snapshot = entries.get(key); // access-order LRU touch
        }
        boolean reused = snapshot != null;

        if (snapshot == null) {
            snapshot = bootstrapSnapshot(spec);
            synchronized (entries) {
                entries.put(key, snapshot);
                while (entries.size() > MAX_ENTRIES) {
                    Key eldest = entries.keySet().iterator().next();
                    entries.remove(eldest);
                }
            }
        }

        return new ResolvedCreditCurve(
                snapshot.newLocalCurve(), snapshot.summary(), reused);
    }

    /**
     * Bootstraps a request-local curve that is <b>never</b> stored in the
     * market LRU. Intended for the CS01 par-spread bump and other what-ifs.
     * {@link ResolvedCreditCurve#reused()} is always false because no cache
     * lookup is performed.
     */
    public ResolvedCreditCurve resolveUncached(Spec spec) {
        Snapshot snapshot = bootstrapSnapshot(spec);
        return new ResolvedCreditCurve(
                snapshot.newLocalCurve(), snapshot.summary(), false);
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

    public record ResolvedCreditCurve(
            DefaultProbabilityTermStructure curve,
            CreditSummary summary,
            boolean reused) {
    }

    public record CreditSummary(
            String creditMode,
            String currency,
            double recoveryRate,
            String interpolation,
            String dayCounter,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            LocalDate curveEnd,
            int pillarCount,
            Double flatHazardRate) {
    }

    /**
     * Bootstrap inputs. All values have been normalized by the service.
     * {@code discountNodes} is the solved OIS snapshot; the cache rebuilds a
     * request-local {@code DiscountCurve} from it for both the helpers and
     * the returned curve provenance.
     */
    public record Spec(
            LocalDate evaluationDate,
            String currency,
            String creditMode,
            double recoveryRate,
            String interpolation,
            String dayCounter,
            String engine,
            String dateGenerationRule,
            List<Pillar> pillars,
            Double flatHazardRate,
            OisCurveCache.DiscountNodes discountNodes) {

        public Spec {
            pillars = pillars == null ? List.of() : List.copyOf(pillars);
        }
    }

    public record Pillar(String tenor, double parSpread) {
    }

    // ------------------------------------------------------------------
    // Key
    // ------------------------------------------------------------------

    private record PillarKey(String tenor, long spreadBits) {
        static PillarKey of(Pillar pillar) {
            return new PillarKey(
                    pillar.tenor().trim().toUpperCase(),
                    Double.doubleToLongBits(pillar.parSpread()));
        }
    }

    private record Key(
            int evaluationDateSerial,
            String currency,
            String creditMode,
            long recoveryBits,
            String interpolation,
            String dayCounter,
            String engine,
            String dateGenerationRule,
            List<PillarKey> pillars,
            long flatHazardBits,
            List<Long> discountKey) {

        static Key of(Spec spec) {
            List<PillarKey> pillarKeys = new ArrayList<>(spec.pillars().size());
            for (Pillar pillar : spec.pillars()) {
                pillarKeys.add(PillarKey.of(pillar));
            }
            return new Key(
                    QuantTypeMapper.toQuantDate(spec.evaluationDate()).serialNumber(),
                    spec.currency().trim().toUpperCase(),
                    spec.creditMode().trim().toUpperCase(),
                    Double.doubleToLongBits(spec.recoveryRate()),
                    spec.interpolation().trim().toUpperCase(),
                    spec.dayCounter().trim().toUpperCase(),
                    spec.engine().trim().toUpperCase(),
                    spec.dateGenerationRule().trim().toUpperCase(),
                    List.copyOf(pillarKeys),
                    spec.flatHazardRate() == null
                            ? Double.doubleToLongBits(Double.NaN)
                            : Double.doubleToLongBits(spec.flatHazardRate()),
                    spec.discountNodes().signature());
        }
    }

    // ------------------------------------------------------------------
    // Bootstrap and immutable snapshot
    // ------------------------------------------------------------------

    private static Snapshot bootstrapSnapshot(Spec spec) {
        if ("FLAT_HAZARD".equals(spec.creditMode())) {
            return bootstrapFlat(spec);
        }
        return bootstrapPillars(spec);
    }

    private static Snapshot bootstrapFlat(Spec spec) {
        Date evaluationDate = QuantTypeMapper.toQuantDate(spec.evaluationDate());
        FlatHazardRate curve = new FlatHazardRate(
                evaluationDate, spec.flatHazardRate(), new Actual365Fixed());
        return Snapshot.flat(spec, curve, evaluationDate);
    }

    private static Snapshot bootstrapPillars(Spec spec) {
        Date evaluationDate = QuantTypeMapper.toQuantDate(spec.evaluationDate());
        jquant.termstructures.yield.DiscountCurve discountCurve =
                spec.discountNodes().toDiscountCurve();
        Handle<YieldTermStructure> discountHandle = new Handle<>(discountCurve, true);

        try {
            PiecewiseDefaultCurve curve = bootstrap(spec, discountHandle, helperModel(spec));
            curve.recalculate();
            return Snapshot.pillars(spec, curve, evaluationDate);
        } catch (RuntimeException ex) {
            // The Java IsdaCdsEngine only extracts nodes from an
            // InterpolatedHazardRateCurve or FlatHazardRate. During a
            // PiecewiseDefaultCurve bootstrap the helper links the engine to
            // the live piecewise curve, so an ISDA helper cannot bootstrap.
            // Fall back to the Midpoint helper for the curve fit and keep the
            // selected engine for pricing the ticket on the rebuilt curve.
            if (!isKnownIsdaHelperFailure(ex)) {
                throw new IllegalArgumentException(
                        "credit curve bootstrap failed: " + ex.getMessage(), ex);
            }
            try {
                PiecewiseDefaultCurve curve = bootstrap(
                        spec, discountHandle, CreditDefaultSwap.PricingModel.Midpoint);
                curve.recalculate();
                return Snapshot.pillars(spec, curve, evaluationDate);
            } catch (RuntimeException fallback) {
                throw new IllegalArgumentException(
                        "credit curve bootstrap failed: " + fallback.getMessage(), fallback);
            }
        }
    }

    private static PiecewiseDefaultCurve bootstrap(
            Spec spec,
            Handle<YieldTermStructure> discountHandle,
            CreditDefaultSwap.PricingModel model) {
        DateGenerationRule rule = QuantTypeMapper.toDateGenerationRule(spec.dateGenerationRule());
        List<DefaultProbabilityHelper> helpers = new ArrayList<>(spec.pillars().size());
        for (Pillar pillar : spec.pillars()) {
            Period tenor = QuantTypeMapper.toPeriod(pillar.tenor());
            helpers.add(new SpreadCdsHelper(
                    pillar.parSpread(),
                    tenor,
                    0,
                    new WeekendsOnly(),
                    Frequency.QUARTERLY,
                    BusinessDayConvention.FOLLOWING,
                    rule,
                    new Actual360(),
                    spec.recoveryRate(),
                    discountHandle,
                    true,
                    true,
                    new Date(),
                    new Actual360(true),
                    true,
                    model,
                    new Date()));
        }
        return new PiecewiseDefaultCurve(
                new HazardRateTraits(),
                new BackwardFlat(),
                QuantTypeMapper.toQuantDate(spec.evaluationDate()),
                helpers,
                new Actual365Fixed());
    }

    private static CreditDefaultSwap.PricingModel helperModel(Spec spec) {
        return "MIDPOINT".equalsIgnoreCase(spec.engine())
                ? CreditDefaultSwap.PricingModel.Midpoint
                : CreditDefaultSwap.PricingModel.ISDA;
    }

    private static boolean isKnownIsdaHelperFailure(RuntimeException ex) {
        return ex.getMessage() != null && ex.getMessage().contains(ISDA_HELPER_FAILURE);
    }

    private static final class Snapshot {
        private final String creditMode;
        private final String currency;
        private final double recoveryRate;
        private final String interpolation;
        private final String dayCounter;
        private final LocalDate evaluationDate;
        private final Date referenceDate;
        private final Date curveEnd;
        private final List<Date> nodeDates;
        private final List<Double> nodeValues;
        private final int pillarCount;
        private final Double flatHazardRate;

        private Snapshot(
                String creditMode,
                String currency,
                double recoveryRate,
                String interpolation,
                String dayCounter,
                LocalDate evaluationDate,
                Date referenceDate,
                Date curveEnd,
                List<Date> nodeDates,
                List<Double> nodeValues,
                int pillarCount,
                Double flatHazardRate) {
            this.creditMode = creditMode;
            this.currency = currency;
            this.recoveryRate = recoveryRate;
            this.interpolation = interpolation;
            this.dayCounter = dayCounter;
            this.evaluationDate = evaluationDate;
            this.referenceDate = referenceDate;
            this.curveEnd = curveEnd;
            this.nodeDates = nodeDates;
            this.nodeValues = nodeValues;
            this.pillarCount = pillarCount;
            this.flatHazardRate = flatHazardRate;
        }

        static Snapshot pillars(
                Spec spec, PiecewiseDefaultCurve curve, Date evaluationDate) {
            List<Date> dates = new ArrayList<>();
            for (Date date : curve.dates()) {
                dates.add(date.copy());
            }
            List<Double> values = new ArrayList<>(curve.data());
            List<Date> frozenDates = List.copyOf(dates);
            List<Double> frozenValues = List.copyOf(values);
            return new Snapshot(
                    spec.creditMode(),
                    spec.currency(),
                    spec.recoveryRate(),
                    spec.interpolation(),
                    spec.dayCounter(),
                    spec.evaluationDate(),
                    evaluationDate.copy(),
                    frozenDates.get(frozenDates.size() - 1).copy(),
                    frozenDates,
                    frozenValues,
                    spec.pillars().size(),
                    null);
        }

        static Snapshot flat(Spec spec, FlatHazardRate curve, Date evaluationDate) {
            return new Snapshot(
                    spec.creditMode(),
                    spec.currency(),
                    spec.recoveryRate(),
                    spec.interpolation(),
                    spec.dayCounter(),
                    spec.evaluationDate(),
                    evaluationDate.copy(),
                    null,
                    List.of(),
                    List.of(),
                    0,
                    spec.flatHazardRate());
        }

        DefaultProbabilityTermStructure newLocalCurve() {
            if ("FLAT_HAZARD".equals(creditMode)) {
                return new FlatHazardRate(
                        referenceDate.copy(), flatHazardRate, new Actual365Fixed());
            }
            return new InterpolatedHazardRateCurve(
                    new ArrayList<>(nodeDates),
                    new ArrayList<>(nodeValues),
                    new Actual365Fixed(),
                    new BackwardFlat());
        }

        CreditSummary summary() {
            return new CreditSummary(
                    creditMode,
                    currency,
                    recoveryRate,
                    interpolation,
                    dayCounter,
                    evaluationDate,
                    QuantTypeMapper.toLocalDate(referenceDate),
                    QuantTypeMapper.toLocalDate(curveEnd),
                    pillarCount,
                    flatHazardRate);
        }
    }
}
