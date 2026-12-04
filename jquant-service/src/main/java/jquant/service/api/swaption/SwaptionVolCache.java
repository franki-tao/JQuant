package jquant.service.api.swaption;

import jquant.math.Matrix;
import jquant.service.common.QuantTypeMapper;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityMatrix;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityStructure;
import jquant.time.Date;
import jquant.time.Period;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Process-wide cache of ATM swaption-volatility grids.
 *
 * <p>Like the OIS curve cache, this stores an <b>immutable snapshot</b> of the
 * market input (node volatilities and shifts, tenors, dates and provenance)
 * rather than a live {@link SwaptionVolatilityMatrix}. A matrix owns
 * {@code SimpleQuote} handles and lazy internal state, so it must never be
 * shared across requests. Every lookup rebuilds a fresh, local matrix from
 * the snapshot and the caller owns that matrix.
 *
 * <p>The key is the full market input: evaluation date, currency, volatility
 * type (always explicit; the short official constructors default to
 * shifted-lognormal and are not used), interpolation, day counter, calendar,
 * business-day convention, ordered option and swap tenors, exact volatility
 * bits, exact shift bits and the flat-extrapolation flag. Changing only the
 * ticket (side, notional, strike, expiry inside the same cell) reuses the
 * grid; changing any quote misses.
 *
 * <p>{@link #resolveUncached} is for later what-if / bump scenarios: it always
 * builds a request-local matrix, never reads or writes the LRU, and reports
 * {@code reused = false}.
 *
 * <p>Thread safety mirrors {@link jquant.service.api.curve.OisCurveCache}: the
 * snapshot map is guarded by its own monitor and every returned matrix is a
 * new object. A concurrent duplicate miss may build the same grid twice; the
 * later snapshot replaces the earlier one and both callers keep independent
 * local matrices.
 *
 * <p>The cache does not touch {@code Settings}. Callers run inside the
 * execution guard and set the evaluation date before resolving.
 */
@Component
public class SwaptionVolCache {

    /** Small bound: a handful of dates, currencies and bump scenarios. */
    public static final int MAX_ENTRIES = 32;

    private final Map<Key, Snapshot> entries = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Returns a local volatility structure for the request, building the
     * snapshot once on a miss. The returned structure is owned by the caller.
     */
    public ResolvedVol resolve(SwaptionVolSpec spec) {
        Key key = Key.of(spec);

        Snapshot snapshot;
        synchronized (entries) {
            snapshot = entries.get(key); // access-order LRU touch
        }
        boolean reused = snapshot != null;

        if (snapshot == null) {
            SwaptionVolatilityMatrix matrix = buildLocalMatrix(spec);
            snapshot = Snapshot.from(spec, matrix);
            synchronized (entries) {
                entries.put(key, snapshot);
                while (entries.size() > MAX_ENTRIES) {
                    Key eldest = entries.keySet().iterator().next();
                    entries.remove(eldest);
                }
            }
            return new ResolvedVol(matrix, snapshot.summary(), false);
        }

        return new ResolvedVol(snapshot.newLocalMatrix(), snapshot.summary(), true);
    }

    /**
     * Builds a request-local volatility structure that is <b>never</b> stored in
     * the market LRU. Intended for derived bump / what-if surfaces so they
     * cannot evict a live market grid.
     *
     * <p>The returned structure is owned by the caller and
     * {@link ResolvedVol#reused()} is always false because no lookup happens.
     */
    public ResolvedVol resolveUncached(SwaptionVolSpec spec) {
        SwaptionVolatilityMatrix matrix = buildLocalMatrix(spec);
        Snapshot snapshot = Snapshot.from(spec, matrix);
        return new ResolvedVol(matrix, snapshot.summary(), false);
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
     * A request-local volatility structure plus the provenance to put in an
     * API response. {@code reused} is true when the snapshot was found.
     */
    public record ResolvedVol(
            SwaptionVolatilityStructure volatility,
            VolSummary summary,
            boolean reused) {
    }

    public record VolSummary(
            String currency,
            String volatilityType,
            String interpolation,
            String dayCounter,
            String calendar,
            String businessDayConvention,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            LocalDate maxOptionDate,
            String maxSwapTenor,
            List<String> optionTenors,
            List<String> swapTenors,
            int gridSize,
            boolean flatExtrapolation,
            Double shift,
            boolean shiftMatrix) {
    }

    // ------------------------------------------------------------------
    // Key
    // ------------------------------------------------------------------

    private record Key(
            int evaluationDateSerial,
            String currency,
            String volatilityType,
            String interpolation,
            String dayCounter,
            String calendar,
            String businessDayConvention,
            List<String> optionTenors,
            List<String> swapTenors,
            List<List<Long>> volatilities,
            List<List<Long>> shifts,
            boolean flatExtrapolation) {

        static Key of(SwaptionVolSpec spec) {
            return new Key(
                    QuantTypeMapper.toQuantDate(spec.evaluationDate()).serialNumber(),
                    spec.currency(),
                    spec.volatilityType(),
                    spec.interpolation(),
                    spec.dayCounter(),
                    spec.calendar(),
                    spec.businessDayConvention(),
                    List.copyOf(spec.optionTenors()),
                    List.copyOf(spec.swapTenors()),
                    bits(spec.volatilities()),
                    bits(spec.shifts()),
                    spec.flatExtrapolation());
        }

        private static List<List<Long>> bits(double[][] grid) {
            List<List<Long>> result = new ArrayList<>();
            if (grid == null) {
                return result;
            }
            for (double[] row : grid) {
                List<Long> bits = new ArrayList<>(row.length);
                for (double value : row) {
                    bits.add(Double.doubleToLongBits(value));
                }
                result.add(List.copyOf(bits));
            }
            return List.copyOf(result);
        }
    }

    // ------------------------------------------------------------------
    // Immutable snapshot and local matrix rebuild
    // ------------------------------------------------------------------

    private static final class Snapshot {
        private final SwaptionVolSpec spec;
        private final List<LocalDate> optionDates;
        private final LocalDate referenceDate;
        private final LocalDate maxOptionDate;

        private Snapshot(
                SwaptionVolSpec spec,
                List<LocalDate> optionDates,
                LocalDate referenceDate,
                LocalDate maxOptionDate) {
            this.spec = spec;
            this.optionDates = optionDates;
            this.referenceDate = referenceDate;
            this.maxOptionDate = maxOptionDate;
        }

        static Snapshot from(SwaptionVolSpec spec, SwaptionVolatilityMatrix matrix) {
            List<LocalDate> dates = new ArrayList<>();
            for (Date date : matrix.optionDates()) {
                dates.add(QuantTypeMapper.toLocalDate(date));
            }
            return new Snapshot(
                    spec,
                    List.copyOf(dates),
                    QuantTypeMapper.toLocalDate(matrix.referenceDate()),
                    dates.isEmpty() ? null : dates.get(dates.size() - 1));
        }

        SwaptionVolatilityMatrix newLocalMatrix() {
            return buildLocalMatrix(spec);
        }

        VolSummary summary() {
            Double shift = nominalShift(spec);
            return new VolSummary(
                    spec.currency(),
                    spec.volatilityType(),
                    spec.interpolation(),
                    spec.dayCounter(),
                    spec.calendar(),
                    spec.businessDayConvention(),
                    spec.evaluationDate(),
                    referenceDate,
                    maxOptionDate,
                    spec.swapTenors().get(spec.swapTenors().size() - 1),
                    spec.optionTenors(),
                    spec.swapTenors(),
                    spec.gridSize(),
                    spec.flatExtrapolation(),
                    shift,
                    spec.shiftMatrixInput());
        }
    }

    private static SwaptionVolatilityMatrix buildLocalMatrix(SwaptionVolSpec spec) {
        try {
            List<Period> optionTenors = new ArrayList<>(spec.optionTenors().size());
            for (String tenor : spec.optionTenors()) {
                optionTenors.add(QuantTypeMapper.toPeriod(tenor));
            }
            List<Period> swapTenors = new ArrayList<>(spec.swapTenors().size());
            for (String tenor : spec.swapTenors()) {
                swapTenors.add(QuantTypeMapper.toPeriod(tenor));
            }
            Matrix volatilities = new Matrix(spec.volatilities());
            double[][] shiftGrid = spec.shifts();
            Matrix shifts = shiftGrid == null ? null : new Matrix(shiftGrid);

            SwaptionVolatilityMatrix matrix = new SwaptionVolatilityMatrix(
                    QuantTypeMapper.toQuantDate(spec.evaluationDate()),
                    spec.quantCalendar(),
                    spec.quantBusinessDayConvention(),
                    optionTenors,
                    swapTenors,
                    volatilities,
                    spec.quantDayCounter(),
                    spec.flatExtrapolation(),
                    spec.quantVolatilityType(),
                    shifts);
            if (spec.flatExtrapolation()) {
                // flatExtrapolation changes the interpolation inside the grid;
                // TermStructure.checkRange still rejects dates or swap lengths
                // past the last node unless the structure allows extrapolation.
                matrix.enableExtrapolation();
            }
            return matrix;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "Swaption volatility grid could not be built: " + ex.getMessage(), ex);
        }
    }

    private static Double nominalShift(SwaptionVolSpec spec) {
        double[][] shifts = spec.shifts();
        if (shifts == null) {
            return "SHIFTED_LOGNORMAL".equals(spec.volatilityType()) ? 0.0 : null;
        }
        double first = shifts[0][0];
        for (double[] row : shifts) {
            for (double value : row) {
                if (Double.doubleToLongBits(value) != Double.doubleToLongBits(first)) {
                    return null;
                }
            }
        }
        return first;
    }
}
