package jquant.service.api.swaption;

import jquant.CashFlow;
import jquant.EuropeanExercise;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.Coupon;
import jquant.indexes.OvernightIndex;
import jquant.instruments.MakeOIS;
import jquant.instruments.OvernightIndexedSwap;
import jquant.instruments.Settlement;
import jquant.instruments.Swap;
import jquant.instruments.Swaption;
import jquant.pricingengines.swaption.BachelierSwaptionEngine;
import jquant.pricingengines.swaption.BlackSwaptionEngine;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.risk.Ir01Bucket;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.service.api.swaption.dto.EuropeanSwaptionRequest;
import jquant.service.api.swaption.dto.EuropeanSwaptionResponse;
import jquant.service.api.swaption.dto.SwaptionPreset;
import jquant.service.api.swaption.dto.SwaptionVolSurfaceSpec;
import jquant.service.api.swaption.dto.SwaptionVolSurfaceSpec.VolQuote;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.Sarb;
import jquant.termstructures.volatility.swaption.ConstantSwaptionVolatility;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityMatrix;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * European OIS swaption pricing on the session OIS curve.
 *
 * <p>The pricing path follows the official {@code SwaptionTest} OIS case:
 * build a forward-starting {@link OvernightIndexedSwap} with {@link MakeOIS}
 * on an overnight index linked to the local curve, wrap it in a
 * {@link Swaption}, and price with {@link BachelierSwaptionEngine}
 * (normal) or {@link BlackSwaptionEngine} (shifted lognormal). The
 * single-curve OIS curve is both the discount and the forecast curve.
 *
 * <p>All QuantLib work runs on the execution guard after the isolated scopes
 * are opened. The OIS and vol caches return fresh request-local objects;
 * nothing built here is shared.
 */
@Service
public class SwaptionPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final double DEFAULT_NOTIONAL = 10_000_000.0;
    private static final double STRIKE_MIN = -0.05;
    private static final double STRIKE_MAX = 0.30;
    private static final double SOLVER_ACCURACY = 1.0e-8;
    private static final int SOLVER_MAX_EVALUATIONS = 100;
    private static final double SOLVER_MIN_VOL = 1.0e-7;
    private static final double SOLVER_MAX_VOL = 4.0;
    private static final double GRID_TOLERANCE = 1.0e-12;
    private static final String DEMO_DISCLAIMER =
            "Illustrative demo levels only, not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;
    private final SwaptionVolCache swaptionVolCache;

    public SwaptionPricingService(QuantExecutionGuard executionGuard,
                                  OisCurveCache oisCurveCache,
                                  SwaptionVolCache swaptionVolCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
        this.swaptionVolCache = swaptionVolCache;
    }

    public List<SwaptionPreset> presets() {
        return List.of(demoPreset());
    }

    public EuropeanSwaptionResponse analyze(EuropeanSwaptionRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private Normalized normalize(EuropeanSwaptionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("a swaption request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest curveRequest = normalizeCurveRequest(request.discountCurve(), evaluationDate);
        String currency = curveRequest.currency().trim().toUpperCase();
        String overnightIndex = curveRequest.overnightIndex().trim().toUpperCase();

        String volMode = normalizeVolMode(request.volMode());
        SwaptionVolSpec volSpec = null;
        double constantVolatility = Double.NaN;
        String volatilityType;
        String dayCounter;
        String calendar;
        String businessDayConvention;
        double constantShift;

        if ("ATM_MATRIX".equals(volMode)) {
            volSpec = normalizeVolSurface(request.volSurface(), evaluationDate, currency, overnightIndex);
            volatilityType = volSpec.volatilityType();
            dayCounter = volSpec.dayCounter();
            calendar = volSpec.calendar();
            businessDayConvention = volSpec.businessDayConvention();
            constantShift = 0.0;
        } else {
            ConstantConventions conventions = normalizeConstantConventions(
                    request.volSurface(), evaluationDate, currency, overnightIndex);
            constantVolatility = requireConstantVolatility(request.constantVolatility());
            volatilityType = conventions.volatilityType();
            dayCounter = conventions.dayCounter();
            calendar = conventions.calendar();
            businessDayConvention = conventions.businessDayConvention();
            constantShift = conventions.shift();
        }

        Calendar quantCalendar = QuantTypeMapper.toCalendar(calendar);
        BusinessDayConvention bdc = QuantTypeMapper.toBusinessDayConvention(businessDayConvention);
        Period swapTenor = QuantTypeMapper.toPeriod(request.swapTenor());
        String swapTenorLabel = request.swapTenor().trim().toUpperCase();
        Exercise exercise = normalizeExercise(request, evaluationDate, quantCalendar, bdc);

        String side = normalizeSide(request.side());
        double notional = request.notional();
        if (!Double.isFinite(notional) || notional <= 0.0) {
            throw new IllegalArgumentException("notional must be a positive finite number");
        }

        Double strike = request.strike();
        if (strike != null && (!Double.isFinite(strike) || strike <= STRIKE_MIN || strike >= STRIKE_MAX)) {
            throw new IllegalArgumentException(
                    "strike is outside the supported range (" + STRIKE_MIN + " to " + STRIKE_MAX + ")");
        }

        Double marketPremium = request.marketPremium();
        if (marketPremium != null && (!Double.isFinite(marketPremium) || marketPremium <= 0.0)) {
            throw new IllegalArgumentException("marketPremium must be a positive finite number in spot NPV units");
        }

        return new Normalized(
                evaluationDate,
                curveRequest,
                volMode,
                volSpec,
                constantVolatility,
                volatilityType,
                dayCounter,
                calendar,
                businessDayConvention,
                constantShift,
                exercise.optionTenor(),
                exercise.date(),
                swapTenor,
                swapTenorLabel,
                side,
                notional,
                strike,
                marketPremium);
    }

    private static OisBootstrapRequest normalizeCurveRequest(OisBootstrapRequest curve, LocalDate evaluationDate) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    "discountCurve is required (a single-curve OIS bootstrap request)");
        }
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException("discountCurve.settlementDays must not be negative");
        }
        LocalDate curveDate = curve.evaluationDate() != null ? curve.evaluationDate() : evaluationDate;
        if (!curveDate.equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    "discountCurve.evaluationDate " + curveDate
                            + " must match the swaption evaluationDate " + evaluationDate);
        }
        OisBootstrapRequest normalized = new OisBootstrapRequest(
                curveDate,
                curve.currency(),
                curve.overnightIndex(),
                curve.interpolation(),
                curve.settlementDays(),
                curve.quotes());
        OisCurveFactory.validateRequest(normalized);
        return normalized;
    }

    private static String normalizeVolMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ATM_MATRIX";
        }
        return switch (raw.trim().toUpperCase()) {
            case "ATM_MATRIX", "ATM", "MATRIX" -> "ATM_MATRIX";
            case "CONSTANT", "FLAT" -> "CONSTANT";
            default -> throw new IllegalArgumentException(
                    "Unsupported volMode: " + raw + " (expected ATM_MATRIX or CONSTANT)");
        };
    }

    private static SwaptionVolSpec normalizeVolSurface(
            SwaptionVolSurfaceSpec surface,
            LocalDate evaluationDate,
            String currency,
            String overnightIndex) {
        if (surface == null) {
            throw new IllegalArgumentException(
                    "volSurface is required when volMode is ATM_MATRIX; supply a grid "
                            + "or select CONSTANT explicitly");
        }
        if (surface.evaluationDate() != null && !surface.evaluationDate().equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    "volSurface.evaluationDate " + surface.evaluationDate()
                            + " must match the swaption evaluationDate " + evaluationDate);
        }
        String surfaceCurrency = blankToNull(surface.currency()) == null
                ? currency
                : surface.currency().trim().toUpperCase();
        if (!surfaceCurrency.equals(currency)) {
            throw new IllegalArgumentException(
                    "volSurface.currency " + surfaceCurrency
                            + " must match the discount curve currency " + currency);
        }

        String volatilityType = normalizeVolatilityType(surface.volatilityType());
        String interpolation = normalizeInterpolation(surface.interpolation());
        String dayCounter = canonicalDayCounter(surface.dayCounter(), "ACT_365F");
        String calendar = canonicalCalendar(surface.calendar(), defaultCalendar(overnightIndex));
        String bdc = canonicalBusinessDayConvention(surface.businessDayConvention(), "MODIFIED_FOLLOWING");
        // Validate the canonical codes through the shared mapper.
        QuantTypeMapper.toDayCounter(dayCounter);
        QuantTypeMapper.toCalendar(calendar);
        QuantTypeMapper.toBusinessDayConvention(bdc);

        List<String> optionTenors = normalizeTenors(surface.optionTenors(), "optionTenors", false);
        List<String> swapTenors = normalizeTenors(surface.swapTenors(), "swapTenors", true);
        ensureIncreasing(optionTenors, "optionTenors");
        ensureIncreasing(swapTenors, "swapTenors");

        double[][] volatilities = buildVolatilityGrid(
                optionTenors, swapTenors, surface.quotes(), surface.volatilities());
        ShiftGrid shiftGrid = buildShiftGrid(
                surface.shift(), surface.shifts(), optionTenors.size(), swapTenors.size(), volatilityType);

        return new SwaptionVolSpec(
                evaluationDate,
                surfaceCurrency,
                volatilityType,
                interpolation,
                dayCounter,
                calendar,
                bdc,
                optionTenors,
                swapTenors,
                volatilities,
                shiftGrid.grid(),
                Boolean.TRUE.equals(surface.flatExtrapolation()),
                shiftGrid.matrixInput());
    }

    private static ConstantConventions normalizeConstantConventions(
            SwaptionVolSurfaceSpec surface,
            LocalDate evaluationDate,
            String currency,
            String overnightIndex) {
        String volatilityType = "NORMAL";
        String dayCounter = "ACT_365F";
        String calendar = defaultCalendar(overnightIndex);
        String bdc = "MODIFIED_FOLLOWING";
        double shift = 0.0;

        if (surface != null) {
            if (surface.evaluationDate() != null && !surface.evaluationDate().equals(evaluationDate)) {
                throw new IllegalArgumentException(
                        "volSurface.evaluationDate " + surface.evaluationDate()
                                + " must match the swaption evaluationDate " + evaluationDate);
            }
            String surfaceCurrency = blankToNull(surface.currency()) == null
                    ? currency
                    : surface.currency().trim().toUpperCase();
            if (!surfaceCurrency.equals(currency)) {
                throw new IllegalArgumentException(
                        "volSurface.currency " + surfaceCurrency
                                + " must match the discount curve currency " + currency);
            }
            if ((surface.optionTenors() != null && !surface.optionTenors().isEmpty())
                    || (surface.swapTenors() != null && !surface.swapTenors().isEmpty())
                    || (surface.quotes() != null && !surface.quotes().isEmpty())
                    || (surface.volatilities() != null && surface.volatilities().length > 0)
                    || (surface.shifts() != null && surface.shifts().length > 0)) {
                throw new IllegalArgumentException(
                        "volSurface grid fields must be omitted when volMode is CONSTANT; "
                                + "supply only volatilityType, dayCounter, calendar, businessDayConvention and shift");
            }
            String interpolation = blankToNull(surface.interpolation());
            if (interpolation != null
                    && !"BILINEAR".equals(interpolation.trim().toUpperCase())
                    && !"CONSTANT".equals(interpolation.trim().toUpperCase())) {
                throw new IllegalArgumentException(
                        "interpolation must be CONSTANT or BILINEAR in CONSTANT mode");
            }
            if (Boolean.TRUE.equals(surface.flatExtrapolation())) {
                throw new IllegalArgumentException(
                        "flatExtrapolation is only meaningful when volMode is ATM_MATRIX");
            }
            volatilityType = normalizeVolatilityType(surface.volatilityType());
            dayCounter = canonicalDayCounter(surface.dayCounter(), "ACT_365F");
            calendar = canonicalCalendar(surface.calendar(), defaultCalendar(overnightIndex));
            bdc = canonicalBusinessDayConvention(surface.businessDayConvention(), "MODIFIED_FOLLOWING");
            QuantTypeMapper.toDayCounter(dayCounter);
            QuantTypeMapper.toCalendar(calendar);
            QuantTypeMapper.toBusinessDayConvention(bdc);
            if (surface.shift() != null) {
                shift = surface.shift();
            }
        }

        if (!Double.isFinite(shift) || shift <= -1.0) {
            throw new IllegalArgumentException("shift must be a finite number greater than -1.0");
        }
        if ("NORMAL".equals(volatilityType) && shift != 0.0) {
            throw new IllegalArgumentException(
                    "shift is only meaningful for SHIFTED_LOGNORMAL volatilities");
        }
        return new ConstantConventions(volatilityType, dayCounter, calendar, bdc, shift);
    }

    private static double requireConstantVolatility(Double value) {
        if (value == null || !Double.isFinite(value) || value <= 0.0 || value >= 2.0) {
            throw new IllegalArgumentException(
                    "constantVolatility is required when volMode is CONSTANT "
                            + "and must be a positive decimal below 2.0");
        }
        return value;
    }

    private static Exercise normalizeExercise(
            EuropeanSwaptionRequest request,
            LocalDate evaluationDate,
            Calendar calendar,
            BusinessDayConvention bdc) {
        String optionTenor = blankToNull(request.optionTenor());
        if (optionTenor != null) {
            optionTenor = optionTenor.trim().toUpperCase();
            QuantTypeMapper.toPeriod(optionTenor);
        }

        Date quantEvaluationDate = QuantTypeMapper.toQuantDate(evaluationDate);
        LocalDate tenorDate = null;
        if (optionTenor != null) {
            tenorDate = QuantTypeMapper.toLocalDate(calendar.advance(
                    quantEvaluationDate, QuantTypeMapper.toPeriod(optionTenor), bdc, false));
        }

        LocalDate providedDate = null;
        if (request.exerciseDate() != null) {
            providedDate = QuantTypeMapper.toLocalDate(calendar.adjust(
                    QuantTypeMapper.toQuantDate(request.exerciseDate()), bdc));
        }

        if (tenorDate == null && providedDate == null) {
            throw new IllegalArgumentException("optionTenor or exerciseDate is required");
        }
        if (tenorDate != null && providedDate != null && !tenorDate.equals(providedDate)) {
            throw new IllegalArgumentException(
                    "optionTenor " + optionTenor + " implies exerciseDate " + tenorDate
                            + " but exerciseDate " + providedDate
                            + " was supplied; they must agree after calendar adjustment");
        }
        LocalDate exerciseDate = tenorDate != null ? tenorDate : providedDate;
        if (!exerciseDate.isAfter(evaluationDate)) {
            throw new IllegalArgumentException("exerciseDate must be after evaluationDate");
        }
        return new Exercise(optionTenor, exerciseDate);
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return "PAYER";
        }
        return switch (raw.trim().toUpperCase()) {
            case "PAYER", "PAY_FIXED", "PAY" -> "PAYER";
            case "RECEIVER", "RECEIVE_FIXED", "RECEIVE" -> "RECEIVER";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw + " (expected PAYER or RECEIVER)");
        };
    }

    private static String normalizeVolatilityType(String raw) {
        if (raw == null || raw.isBlank()) {
            return "NORMAL";
        }
        return switch (raw.trim().toUpperCase()) {
            case "NORMAL", "BACHELIER" -> "NORMAL";
            case "SHIFTED_LOGNORMAL", "SHIFTED_LOG_NORMAL", "BLACK", "LOGNORMAL" -> "SHIFTED_LOGNORMAL";
            default -> throw new IllegalArgumentException(
                    "Unsupported volatilityType: " + raw + " (expected NORMAL or SHIFTED_LOGNORMAL)");
        };
    }

    private static String normalizeInterpolation(String raw) {
        if (raw == null || raw.isBlank()) {
            return "BILINEAR";
        }
        String value = raw.trim().toUpperCase();
        if (!"BILINEAR".equals(value)) {
            throw new IllegalArgumentException(
                    "Unsupported interpolation: " + raw + " (batch 1 supports BILINEAR only)");
        }
        return value;
    }

    private static String canonicalDayCounter(String raw, String defaultCode) {
        if (raw == null || raw.isBlank()) {
            return defaultCode;
        }
        String code = raw.trim().toUpperCase().replace('-', '_');
        return switch (code) {
            case "ACT_365F", "ACTUAL_365_FIXED" -> "ACT_365F";
            case "ACT_360", "ACTUAL_360" -> "ACT_360";
            case "ACT_ACT_ISMA", "ACTUAL_ACTUAL_ISMA" -> "ACT_ACT_ISMA";
            case "ACT_ACT_ISDA", "ACTUAL_ACTUAL_ISDA" -> "ACT_ACT_ISDA";
            case "THIRTY_360_USA", "30_360" -> "THIRTY_360_USA";
            case "THIRTY_360_BOND", "THIRTY_360_BOND_BASIS", "30_360_BOND" -> "THIRTY_360_BOND";
            case "THIRTY_360_ISDA", "30_360_ISDA" -> "THIRTY_360_ISDA";
            default -> throw new IllegalArgumentException("Unsupported volSurface dayCounter: " + raw);
        };
    }

    private static String canonicalCalendar(String raw, String defaultCode) {
        if (raw == null || raw.isBlank()) {
            return defaultCode;
        }
        return switch (raw.trim().toUpperCase()) {
            case "US_GOV", "US_GOVERNMENT_BOND" -> "US_GOV";
            case "US_SETTLEMENT" -> "US_SETTLEMENT";
            case "US_SOFR", "US_SOFR_SETTLEMENT" -> "US_SOFR";
            case "TARGET" -> "TARGET";
            case "UK", "UNITED_KINGDOM" -> "UK";
            case "NULL" -> "NULL";
            default -> throw new IllegalArgumentException("Unsupported volSurface calendar: " + raw);
        };
    }

    private static String canonicalBusinessDayConvention(String raw, String defaultCode) {
        if (raw == null || raw.isBlank()) {
            return defaultCode;
        }
        return switch (raw.trim().toUpperCase()) {
            case "FOLLOWING" -> "FOLLOWING";
            case "MODIFIED_FOLLOWING" -> "MODIFIED_FOLLOWING";
            case "PRECEDING" -> "PRECEDING";
            case "UNADJUSTED" -> "UNADJUSTED";
            default -> throw new IllegalArgumentException(
                    "Unsupported volSurface businessDayConvention: " + raw);
        };
    }

    private static String defaultCalendar(String overnightIndex) {
        return switch (overnightIndex) {
            case "SOFR" -> "US_SOFR";
            case "ESTR" -> "TARGET";
            case "SONIA" -> "UK";
            default -> "NULL";
        };
    }

    private static List<String> normalizeTenors(List<String> raw, String field, boolean swapTenors) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException(field + " are required for an ATM swaption vol grid");
        }
        List<String> labels = new ArrayList<>(raw.size());
        Set<String> seen = new HashSet<>();
        for (String tenor : raw) {
            if (tenor == null || tenor.isBlank()) {
                throw new IllegalArgumentException("each entry in " + field + " must be a tenor such as 1M or 5Y");
            }
            String label = tenor.trim().toUpperCase();
            Period period = QuantTypeMapper.toPeriod(label);
            if (swapTenors && period.units() != TimeUnit.MONTHS && period.units() != TimeUnit.YEARS) {
                throw new IllegalArgumentException(
                        "swap tenors must use months or years, not days or weeks: " + tenor);
            }
            if (!seen.add(label)) {
                throw new IllegalArgumentException("duplicate tenor in " + field + ": " + label);
            }
            labels.add(label);
        }
        return List.copyOf(labels);
    }

    private static void ensureIncreasing(List<String> labels, String field) {
        for (int i = 1; i < labels.size(); i++) {
            Period previous = QuantTypeMapper.toPeriod(labels.get(i - 1));
            Period current = QuantTypeMapper.toPeriod(labels.get(i));
            if (!TimeUtils.greater(current, previous)) {
                throw new IllegalArgumentException(
                        field + " must be strictly increasing: " + labels.get(i - 1) + ", " + labels.get(i));
            }
        }
    }

    private static double[][] buildVolatilityGrid(
            List<String> optionTenors,
            List<String> swapTenors,
            List<VolQuote> quotes,
            double[][] dense) {
        int rows = optionTenors.size();
        int columns = swapTenors.size();
        double[][] grid = new double[rows][columns];

        boolean hasQuotes = quotes != null && !quotes.isEmpty();
        boolean hasDense = dense != null && dense.length > 0;
        if (!hasQuotes && !hasDense) {
            throw new IllegalArgumentException(
                    "ATM_MATRIX requires either a quote list or a dense volatilities matrix");
        }

        if (hasQuotes) {
            for (double[] row : grid) {
                Arrays.fill(row, Double.NaN);
            }
            for (VolQuote quote : quotes) {
                if (quote == null) {
                    throw new IllegalArgumentException("volSurface.quotes must not contain null entries");
                }
                int i = indexOf(optionTenors, quote.optionTenor(), "quote optionTenor");
                int j = indexOf(swapTenors, quote.swapTenor(), "quote swapTenor");
                if (!Double.isNaN(grid[i][j])) {
                    throw new IllegalArgumentException(
                            "duplicate vol quote for " + optionTenors.get(i) + " x " + swapTenors.get(j));
                }
                grid[i][j] = quote.volatility();
            }
            List<String> missing = new ArrayList<>();
            for (int i = 0; i < rows; i++) {
                for (int j = 0; j < columns; j++) {
                    if (Double.isNaN(grid[i][j])) {
                        missing.add(optionTenors.get(i) + " x " + swapTenors.get(j));
                    }
                }
            }
            if (!missing.isEmpty()) {
                throw new IllegalArgumentException(
                        "incomplete ATM vol matrix; missing cells: " + summarize(missing));
            }
            if (hasDense) {
                validateDenseShape(dense, rows, columns);
                for (int i = 0; i < rows; i++) {
                    for (int j = 0; j < columns; j++) {
                        if (Math.abs(dense[i][j] - grid[i][j]) > 1.0e-15) {
                            throw new IllegalArgumentException(
                                    "volSurface.quotes and volSurface.volatilities disagree at "
                                            + optionTenors.get(i) + " x " + swapTenors.get(j));
                        }
                    }
                }
            }
        } else {
            validateDenseShape(dense, rows, columns);
            for (int i = 0; i < rows; i++) {
                grid[i] = dense[i].clone();
            }
        }

        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < columns; j++) {
                double vol = grid[i][j];
                if (!Double.isFinite(vol) || vol <= 0.0 || vol >= 2.0) {
                    throw new IllegalArgumentException(
                            "volatility for " + optionTenors.get(i) + " x " + swapTenors.get(j)
                                    + " must be a positive decimal below 2.0");
                }
            }
        }
        return grid;
    }

    private static void validateDenseShape(double[][] dense, int rows, int columns) {
        if (dense.length != rows) {
            throw new IllegalArgumentException(
                    "volSurface.volatilities row count " + dense.length
                            + " does not match the option tenor count " + rows);
        }
        for (int i = 0; i < rows; i++) {
            if (dense[i] == null || dense[i].length != columns) {
                throw new IllegalArgumentException(
                        "volSurface.volatilities column count does not match the swap tenor count " + columns);
            }
        }
    }

    private static ShiftGrid buildShiftGrid(
            Double scalarShift,
            double[][] shiftMatrix,
            int rows,
            int columns,
            String volatilityType) {
        boolean hasScalar = scalarShift != null;
        boolean hasMatrix = shiftMatrix != null && shiftMatrix.length > 0;
        if (hasScalar && hasMatrix) {
            throw new IllegalArgumentException(
                    "volSurface.shift and volSurface.shifts are mutually exclusive");
        }
        if (!hasScalar && !hasMatrix) {
            return new ShiftGrid(null, false);
        }
        double[][] grid = new double[rows][columns];
        if (hasScalar) {
            if (!Double.isFinite(scalarShift) || scalarShift <= -1.0) {
                throw new IllegalArgumentException("shift must be a finite number greater than -1.0");
            }
            for (double[] row : grid) {
                Arrays.fill(row, scalarShift);
            }
        } else {
            validateDenseShape(shiftMatrix, rows, columns);
            for (int i = 0; i < rows; i++) {
                grid[i] = shiftMatrix[i].clone();
            }
        }
        for (double[] row : grid) {
            for (double shift : row) {
                if (!Double.isFinite(shift) || shift <= -1.0) {
                    throw new IllegalArgumentException("swaption shifts must be finite and greater than -1.0");
                }
                if ("NORMAL".equals(volatilityType) && shift != 0.0) {
                    throw new IllegalArgumentException(
                            "shift is only meaningful for SHIFTED_LOGNORMAL volatilities");
                }
            }
        }
        return new ShiftGrid(grid, hasMatrix);
    }

    private static int indexOf(List<String> labels, String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String label = raw.trim().toUpperCase();
        int index = labels.indexOf(label);
        if (index < 0) {
            throw new IllegalArgumentException(
                    field + " " + raw + " is not present in the axis tenors " + labels);
        }
        return index;
    }

    private static String summarize(List<String> missing) {
        if (missing.size() <= 6) {
            return String.join(", ", missing);
        }
        return String.join(", ", missing.subList(0, 6)) + " and " + (missing.size() - 6) + " more";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ------------------------------------------------------------------
    // Pricing on the worker
    // ------------------------------------------------------------------

    private EuropeanSwaptionResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate = QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve curve = oisCurveCache.resolve(normalized.curveRequest());
            LocalDate curveEnd = curve.summary().curveEnd();
            if (normalized.exerciseDate().isAfter(curveEnd)) {
                throw new IllegalArgumentException(
                        "exercise date " + normalized.exerciseDate()
                                + " is past the curve end " + curveEnd
                                + "; use a shorter option tenor or extend the quote set");
            }

            Handle<YieldTermStructure> curveHandle = new Handle<>(curve.curve(), true);
            Calendar calendar = QuantTypeMapper.toCalendar(normalized.calendar());
            BusinessDayConvention bdc =
                    QuantTypeMapper.toBusinessDayConvention(normalized.businessDayConvention());
            DayCounter dayCounter = QuantTypeMapper.toDayCounter(normalized.dayCounter());
            Date exerciseDate = QuantTypeMapper.toQuantDate(normalized.exerciseDate());

            SwaptionVolatilityStructure volatility;
            SwaptionVolCache.VolSummary volSummary;
            boolean volReused;
            SwaptionVolatilityMatrix matrix = null;
            if ("ATM_MATRIX".equals(normalized.volMode())) {
                SwaptionVolCache.ResolvedVol resolved = swaptionVolCache.resolve(normalized.volSpec());
                volatility = resolved.volatility();
                volSummary = resolved.summary();
                volReused = resolved.reused();
                matrix = (SwaptionVolatilityMatrix) volatility;
            } else {
                volatility = new ConstantSwaptionVolatility(
                        evaluationDate,
                        calendar,
                        bdc,
                        normalized.constantVolatility(),
                        dayCounter,
                        volatilityType(normalized.volatilityType()),
                        normalized.constantShift());
                volSummary = constantSummary(normalized, curve.summary().currency());
                volReused = false;
            }

            double swapLength = volatility.swapLength(normalized.swapTenor());
            double optionTime = volatility.timeFromReference(exerciseDate);
            if (matrix != null) {
                checkGridBounds(matrix, exerciseDate, swapLength, normalized);
            }

            OvernightIndex overnightIndex = OisCurveFactory.indexOnCurve(
                    curve.summary().overnightIndex(), curveHandle);
            Date startDate = calendar.advance(
                    exerciseDate, curve.summary().settlementDays(), TimeUnit.DAYS);

            MakeOIS builder = new MakeOIS(normalized.swapTenor(), overnightIndex)
                    .withNominal(normalized.notional())
                    .withType("RECEIVER".equals(normalized.side()) ? Swap.Type.Receiver : Swap.Type.Payer)
                    .withEffectiveDate(startDate)
                    .withDiscountingTermStructure(curveHandle)
                    .withTelescopicValueDates(true);
            if (normalized.strike() != null) {
                builder.withFixedRate(normalized.strike());
            }
            OvernightIndexedSwap swap = builder.makeSwap();

            LocalDate swapMaturity = QuantTypeMapper.toLocalDate(swap.maturityDate());
            if (swapMaturity.isAfter(curveEnd)) {
                throw new IllegalArgumentException(
                        "swap maturity " + swapMaturity + " is past the curve end " + curveEnd
                                + "; use a shorter option or swap tenor, or extend the quote set");
            }

            Swaption swaption = new Swaption(swap, new EuropeanExercise(exerciseDate));
            Handle<SwaptionVolatilityStructure> volHandle = new Handle<>(volatility, true);
            PricingEngine engine = "NORMAL".equals(normalized.volatilityType())
                    ? BachelierSwaptionEngine.withVolatility(curveHandle, volHandle)
                    : BlackSwaptionEngine.withVolatility(curveHandle, volHandle);
            swaption.setPricingEngine(engine);

            double npv = finite(swaption.NPV(), "swaption NPV");
            double underlyingSwapNpv = finite(swap.NPV(), "underlying swap NPV");

            Map<String, Object> results = swaption.additionalResults();
            double annuity = number(results, "annuity");
            double atmForward = number(results, "atmForward");
            double strike = number(results, "strike");
            double vega = number(results, "vega");
            double delta = number(results, "delta");
            double timeToExpiry = number(results, "timeToExpiry");
            double engineSwapLength = number(results, "swapLength");
            double stdDev = number(results, "stdDev");
            double interpolatedVolatility = number(results, "impliedVolatility");

            // DON-82 IR01: freeze base strike/vol; rebuild on +1bp zero-spreaded curve.
            YieldTermStructure spreadedCurve =
                    RiskBumpHelpers.zeroSpreaded(curve.curve(), RiskBumpHelpers.BP);
            double ir01 = priceSwaptionOnCurve(
                    normalized, curve.summary().overnightIndex(), startDate, exerciseDate,
                    strike, volHandle, spreadedCurve) - npv;

            // DON-83 bucketed IR01: same freeze, triangular key-rate bumps.
            OvernightIndex calendarIndex = OisCurveFactory.createIndex(
                    curve.summary().currency(), curve.summary().overnightIndex()).index();
            Date[] keyDates = RiskBumpHelpers.keyRateDates(
                    curve.curve(), calendarIndex, curve.summary().settlementDays());
            List<Ir01Bucket> bucketedIr01 = new ArrayList<>(RiskBumpHelpers.KEY_RATE_TENORS.size());
            for (int i = 0; i < RiskBumpHelpers.KEY_RATE_TENORS.size(); i++) {
                YieldTermStructure keyCurve = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                        curve.curve(), keyDates, i, RiskBumpHelpers.BP);
                double bumpedNpv = priceSwaptionOnCurve(
                        normalized, curve.summary().overnightIndex(), startDate, exerciseDate,
                        strike, volHandle, keyCurve);
                bucketedIr01.add(new Ir01Bucket(
                        RiskBumpHelpers.KEY_RATE_TENORS.get(i), bumpedNpv - npv));
            }
            // The engine reports impliedVolatility as stdDev / sqrt(T); guard the invariant
            // so a later upstream change cannot silently decouple the two.
            double reconstructedStdDev = interpolatedVolatility * Math.sqrt(timeToExpiry);
            if (Math.abs(reconstructedStdDev - stdDev)
                    > 1.0e-12 * Math.max(1.0, Math.abs(stdDev))) {
                throw new IllegalArgumentException(
                        "swaption engine returned inconsistent stdDev and interpolated volatility");
            }

            Double impliedVolatility = null;
            if (normalized.marketPremium() != null) {
                double displacement = 0.0;
                if ("SHIFTED_LOGNORMAL".equals(normalized.volatilityType())) {
                    displacement = volatility.shift(exerciseDate, swapLength);
                }
                try {
                    impliedVolatility = swaption.impliedVolatility(
                            normalized.marketPremium(),
                            curveHandle,
                            interpolatedVolatility,
                            SOLVER_ACCURACY,
                            SOLVER_MAX_EVALUATIONS,
                            SOLVER_MIN_VOL,
                            SOLVER_MAX_VOL,
                            volatilityType(normalized.volatilityType()),
                            displacement,
                            Swaption.PriceType.Spot);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException(
                            "implied-volatility solver failed for marketPremium="
                                    + normalized.marketPremium() + ": " + ex.getMessage(), ex);
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException(
                            "implied-volatility solver failed for marketPremium="
                                    + normalized.marketPremium() + ": " + ex, ex);
                }
                if (!Double.isFinite(impliedVolatility)) {
                    throw new IllegalArgumentException(
                            "implied-volatility solver returned a non-finite result for marketPremium="
                                    + normalized.marketPremium());
                }
            }

            EuropeanSwaptionResponse.VolLookup lookup = matrix != null
                    ? matrixLookup(matrix, normalized, exerciseDate, swapLength,
                            optionTime, interpolatedVolatility)
                    : constantLookup(
                            normalized, optionTime, swapLength, interpolatedVolatility);
            List<EuropeanSwaptionResponse.VolQuoteRow> quotes = matrix != null
                    ? quoteRows(matrix, normalized, lookup, interpolatedVolatility)
                    : List.of();

            List<EuropeanSwaptionResponse.CashFlowRow> cashFlows =
                    collectCashflows(swap, curve.curve(), evaluationDate);

            return new EuropeanSwaptionResponse(
                    normalized.evaluationDate(),
                    normalized.side(),
                    normalized.notional(),
                    normalized.optionTenor(),
                    normalized.exerciseDate(),
                    normalized.swapTenorLabel(),
                    QuantTypeMapper.toLocalDate(swap.startDate()),
                    swapMaturity,
                    strike,
                    normalized.strike() == null,
                    npv,
                    underlyingSwapNpv,
                    annuity,
                    atmForward,
                    interpolatedVolatility,
                    "NORMAL".equals(normalized.volatilityType())
                            ? interpolatedVolatility * 10_000.0 : null,
                    vega,
                    delta,
                    timeToExpiry,
                    engineSwapLength,
                    normalized.volMode(),
                    normalized.volatilityType(),
                    "NORMAL".equals(normalized.volatilityType())
                            ? "BachelierSwaptionEngine" : "BlackSwaptionEngine",
                    new EuropeanSwaptionResponse.DiscountCurveSummary(
                            curve.summary().currency(),
                            curve.summary().overnightIndex(),
                            curve.summary().interpolation(),
                            curve.summary().interpolatorTrait(),
                            curve.summary().evaluationDate(),
                            curve.summary().referenceDate(),
                            curve.summary().curveEnd(),
                            curve.summary().settlementDays(),
                            curve.summary().curveDayCounter(),
                            curve.reused()),
                    toVolProvenance(volSummary, volReused, lookup, quotes),
                    normalized.marketPremium(),
                    impliedVolatility,
                    impliedVolatility != null && "NORMAL".equals(normalized.volatilityType())
                            ? impliedVolatility * 10_000.0 : null,
                    cashFlows,
                    Settlement.Type.Physical.name(),
                    Settlement.Method.PhysicalOTC.name(),
                    (System.nanoTime() - startNanos) / 1_000_000.0,
                    ir01,
                    bucketedIr01);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Swaption pricing failed: " + ex.getMessage(), ex);
        }
    }

    /** Rebuild a frozen-strike European swaption on {@code discountCurve} (DON-82/83). */
    private static double priceSwaptionOnCurve(
            Normalized normalized,
            String overnightIndexName,
            Date startDate,
            Date exerciseDate,
            double strike,
            Handle<SwaptionVolatilityStructure> volHandle,
            YieldTermStructure discountCurve) {
        Handle<YieldTermStructure> spreadedHandle = new Handle<>(discountCurve, true);
        OvernightIndex bumpedIndex = OisCurveFactory.indexOnCurve(overnightIndexName, spreadedHandle);
        OvernightIndexedSwap bumpedSwap = new MakeOIS(normalized.swapTenor(), bumpedIndex)
                .withNominal(normalized.notional())
                .withType("RECEIVER".equals(normalized.side()) ? Swap.Type.Receiver : Swap.Type.Payer)
                .withEffectiveDate(startDate)
                .withDiscountingTermStructure(spreadedHandle)
                .withTelescopicValueDates(true)
                .withFixedRate(strike)
                .makeSwap();
        Swaption bumpedSwaption = new Swaption(bumpedSwap, new EuropeanExercise(exerciseDate));
        PricingEngine bumpedEngine = "NORMAL".equals(normalized.volatilityType())
                ? BachelierSwaptionEngine.withVolatility(spreadedHandle, volHandle)
                : BlackSwaptionEngine.withVolatility(spreadedHandle, volHandle);
        bumpedSwaption.setPricingEngine(bumpedEngine);
        return finite(bumpedSwaption.NPV(), "swaption bumped NPV");
    }

    private static void checkGridBounds(
            SwaptionVolatilityMatrix matrix,
            Date exerciseDate,
            double swapLength,
            Normalized normalized) {
        double[] optionTimes = matrix.optionTimes();
        double[] swapLengths = matrix.swapLengths();
        double optionTime = matrix.timeFromReference(exerciseDate);
        boolean outsideOption = optionTime < optionTimes[0] - GRID_TOLERANCE
                || optionTime > optionTimes[optionTimes.length - 1] + GRID_TOLERANCE;
        boolean outsideSwap = swapLength < swapLengths[0] - GRID_TOLERANCE
                || swapLength > swapLengths[swapLengths.length - 1] + GRID_TOLERANCE;
        if (normalized.volSpec().flatExtrapolation()) {
            return;
        }
        if (outsideOption) {
            throw new IllegalArgumentException(
                    "option expiry " + normalized.exerciseDate() + " (" + normalized.optionTenor()
                            + ") is outside the vol grid " + normalized.volSpec().optionTenors()
                            + "; set flatExtrapolation=true to allow flat extrapolation");
        }
        if (outsideSwap) {
            throw new IllegalArgumentException(
                    "swap tenor " + normalized.swapTenorLabel() + " (swap length " + swapLength
                            + ") is outside the vol grid " + normalized.volSpec().swapTenors()
                            + "; set flatExtrapolation=true to allow flat extrapolation");
        }
    }

    private static EuropeanSwaptionResponse.VolLookup matrixLookup(
            SwaptionVolatilityMatrix matrix,
            Normalized normalized,
            Date exerciseDate,
            double swapLength,
            double optionTime,
            double interpolatedVolatility) {
        List<Date> optionDates = matrix.optionDates();
        double[] swapLengths = matrix.swapLengths();
        double[] optionTimes = matrix.optionTimes();

        int optionIndex = -1;
        for (int i = 0; i < optionDates.size(); i++) {
            if (optionDates.get(i).serialNumber() == exerciseDate.serialNumber()) {
                optionIndex = i;
                break;
            }
        }
        int swapIndex = -1;
        for (int j = 0; j < swapLengths.length; j++) {
            if (Math.abs(swapLengths[j] - swapLength) <= GRID_TOLERANCE) {
                swapIndex = j;
                break;
            }
        }
        boolean outsideOption = optionTime < optionTimes[0] - GRID_TOLERANCE
                || optionTime > optionTimes[optionTimes.length - 1] + GRID_TOLERANCE;
        boolean outsideSwap = swapIndex < 0 && (swapLength < swapLengths[0] - GRID_TOLERANCE
                || swapLength > swapLengths[swapLengths.length - 1] + GRID_TOLERANCE);
        boolean outside = outsideOption || outsideSwap;

        String interpolation = "BILINEAR";
        if (optionIndex >= 0 && swapIndex >= 0) {
            interpolation = "EXACT_NODE";
        } else if (outside && normalized.volSpec().flatExtrapolation()) {
            interpolation = "FLAT_EXTRAPOLATION";
        }

        return new EuropeanSwaptionResponse.VolLookup(
                optionTime,
                swapLength,
                optionIndex >= 0,
                swapIndex >= 0,
                optionIndex >= 0 && swapIndex >= 0,
                interpolation,
                interpolatedVolatility,
                "NORMAL".equals(normalized.volatilityType())
                        ? interpolatedVolatility * 10_000.0 : null);
    }

    private static EuropeanSwaptionResponse.VolLookup constantLookup(
            Normalized normalized,
            double optionTime,
            double swapLength,
            double volatility) {
        return new EuropeanSwaptionResponse.VolLookup(
                optionTime,
                swapLength,
                false,
                false,
                false,
                "CONSTANT",
                volatility,
                "NORMAL".equals(normalized.volatilityType()) ? volatility * 10_000.0 : null);
    }

    private static List<EuropeanSwaptionResponse.VolQuoteRow> quoteRows(
            SwaptionVolatilityMatrix matrix,
            Normalized normalized,
            EuropeanSwaptionResponse.VolLookup lookup,
            double interpolatedVolatility) {
        SwaptionVolSpec spec = normalized.volSpec();
        double[][] volatilities = spec.volatilities();
        double[] optionTimes = matrix.optionTimes();
        double[] swapLengths = matrix.swapLengths();
        boolean normal = "NORMAL".equals(normalized.volatilityType());
        List<EuropeanSwaptionResponse.VolQuoteRow> rows = new ArrayList<>(spec.gridSize());
        for (int i = 0; i < spec.optionTenors().size(); i++) {
            for (int j = 0; j < spec.swapTenors().size(); j++) {
                boolean pricedCell = lookup.exactNode()
                        && Math.abs(optionTimes[i] - lookup.optionTime()) <= GRID_TOLERANCE
                        && Math.abs(swapLengths[j] - lookup.swapLength()) <= GRID_TOLERANCE;
                double vol = volatilities[i][j];
                rows.add(new EuropeanSwaptionResponse.VolQuoteRow(
                        spec.optionTenors().get(i),
                        spec.swapTenors().get(j),
                        optionTimes[i],
                        swapLengths[j],
                        vol,
                        normal ? vol * 10_000.0 : null,
                        pricedCell));
            }
        }
        // The priced row is the exact node; interpolated means no single cell.
        return rows;
    }

    private static EuropeanSwaptionResponse.VolProvenance toVolProvenance(
            SwaptionVolCache.VolSummary summary,
            boolean reused,
            EuropeanSwaptionResponse.VolLookup lookup,
            List<EuropeanSwaptionResponse.VolQuoteRow> quotes) {
        return new EuropeanSwaptionResponse.VolProvenance(
                summary.currency(),
                summary.volatilityType(),
                summary.interpolation(),
                summary.dayCounter(),
                summary.calendar(),
                summary.businessDayConvention(),
                summary.evaluationDate(),
                summary.referenceDate(),
                summary.maxOptionDate(),
                summary.maxSwapTenor(),
                summary.optionTenors(),
                summary.swapTenors(),
                summary.gridSize(),
                summary.flatExtrapolation(),
                summary.shift(),
                summary.shiftMatrix(),
                reused,
                lookup,
                quotes);
    }

    private static SwaptionVolCache.VolSummary constantSummary(Normalized normalized, String currency) {
        return new SwaptionVolCache.VolSummary(
                currency,
                normalized.volatilityType(),
                "CONSTANT",
                normalized.dayCounter(),
                normalized.calendar(),
                normalized.businessDayConvention(),
                normalized.evaluationDate(),
                normalized.evaluationDate(),
                null,
                null,
                List.of(),
                List.of(),
                0,
                false,
                "SHIFTED_LOGNORMAL".equals(normalized.volatilityType())
                        ? normalized.constantShift() : null,
                false);
    }

    private static List<EuropeanSwaptionResponse.CashFlowRow> collectCashflows(
            OvernightIndexedSwap swap,
            YieldTermStructure curve,
            Date evaluationDate) {
        List<EuropeanSwaptionResponse.CashFlowRow> rows = new ArrayList<>();
        int fixedSign = swap.swapType() == Swap.Type.Payer ? -1 : 1;
        appendLeg(rows, swap.fixedLeg(), "FIXED", fixedSign, curve, evaluationDate);
        appendLeg(rows, swap.overnightLeg(), "OVERNIGHT", -fixedSign, curve, evaluationDate);
        rows.sort((a, b) -> {
            int byDate = a.paymentDate().compareTo(b.paymentDate());
            if (byDate != 0) {
                return byDate;
            }
            return a.type().compareTo(b.type());
        });
        List<EuropeanSwaptionResponse.CashFlowRow> numbered = new ArrayList<>(rows.size());
        int index = 1;
        for (EuropeanSwaptionResponse.CashFlowRow row : rows) {
            numbered.add(new EuropeanSwaptionResponse.CashFlowRow(
                    index++, row.paymentDate(), row.accrualStart(), row.accrualEnd(),
                    row.type(), row.rate(), row.amount(), row.discountFactor(), row.presentValue()));
        }
        return numbered;
    }

    private static void appendLeg(
            List<EuropeanSwaptionResponse.CashFlowRow> rows,
            List<CashFlow> leg,
            String type,
            int sign,
            YieldTermStructure curve,
            Date evaluationDate) {
        Date maxDate = curve.maxDate();
        for (CashFlow cashFlow : leg) {
            if (cashFlow.hasOccurred(evaluationDate, Optional.empty())) {
                continue;
            }
            Date paymentDate = cashFlow.date();
            boolean extrapolate = TimeUtils.greater(paymentDate, maxDate);
            double discountFactor = curve.discount(paymentDate, extrapolate);
            double amount = sign * cashFlow.amount();
            LocalDate accrualStart = null;
            LocalDate accrualEnd = null;
            Double rate = null;
            if (cashFlow instanceof Coupon coupon) {
                accrualStart = QuantTypeMapper.toLocalDate(coupon.accrualStartDate());
                accrualEnd = QuantTypeMapper.toLocalDate(coupon.accrualEndDate());
                try {
                    if (Double.isFinite(coupon.rate())) {
                        rate = coupon.rate();
                    }
                } catch (RuntimeException ignored) {
                    // forecasting may be unavailable for an odd coupon; leave the rate blank
                }
            }
            rows.add(new EuropeanSwaptionResponse.CashFlowRow(
                    0,
                    QuantTypeMapper.toLocalDate(paymentDate),
                    accrualStart,
                    accrualEnd,
                    type,
                    rate,
                    amount,
                    discountFactor,
                    amount * discountFactor));
        }
    }

    private static Sarb.VolatilityType volatilityType(String canonical) {
        return "SHIFTED_LOGNORMAL".equals(canonical)
                ? Sarb.VolatilityType.ShiftedLognormal
                : Sarb.VolatilityType.Normal;
    }

    private static double number(Map<String, Object> results, String key) {
        Object value = results.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("swaption engine did not return " + key);
        }
        return finite(number.doubleValue(), key);
    }

    private static double finite(double value, String label) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " is not finite");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Demo preset
    // ------------------------------------------------------------------

    private static SwaptionPreset demoPreset() {
        List<String> optionTenors = List.of(
                "1M", "3M", "6M", "1Y", "2Y", "3Y", "5Y", "7Y", "10Y");
        List<String> swapTenors = List.of(
                "1Y", "2Y", "3Y", "5Y", "7Y", "10Y", "15Y", "20Y", "30Y");
        double[] optionBaseBp = {105.0, 103.0, 101.0, 99.0, 97.0, 95.0, 92.0, 90.0, 88.0};
        double[] swapDeltaBp = {8.0, 6.0, 5.0, 2.0, 0.0, -2.0, -4.0, -5.0, -6.0};
        double[][] volatilities = new double[optionTenors.size()][swapTenors.size()];
        for (int i = 0; i < optionTenors.size(); i++) {
            for (int j = 0; j < swapTenors.size(); j++) {
                volatilities[i][j] = (optionBaseBp[i] + swapDeltaBp[j]) / 10_000.0;
            }
        }

        SwaptionVolSurfaceSpec surface = new SwaptionVolSurfaceSpec(
                DEMO_EVALUATION_DATE,
                "USD",
                "NORMAL",
                "BILINEAR",
                "ACT_365F",
                "US_SOFR",
                "MODIFIED_FOLLOWING",
                optionTenors,
                swapTenors,
                null,
                volatilities,
                null,
                null,
                false);

        EuropeanSwaptionRequest request = new EuropeanSwaptionRequest(
                DEMO_EVALUATION_DATE,
                null,
                "ATM_MATRIX",
                surface,
                null,
                "5Y",
                null,
                "10Y",
                "PAYER",
                DEFAULT_NOTIONAL,
                null,
                null);

        return new SwaptionPreset(
                "usd-sofr-atm-normal-demo",
                "USD SOFR 5Y x 10Y ATM-normal demo",
                "USD SOFR ATM normal-volatility demo grid: 9 option tenors (1M-10Y) x 9 swap tenors "
                        + "(1Y-30Y), 82-113 bp. " + DEMO_DISCLAIMER
                        + " Sample ticket is a 5Y x 10Y payer on the session SOFR curve; "
                        + "attach the USD SOFR curve preset before analyzing.",
                "USD",
                "SOFR",
                "ATM_MATRIX",
                "NORMAL",
                request);
    }

    // ------------------------------------------------------------------
    // Internal normalized shapes
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest curveRequest,
            String volMode,
            SwaptionVolSpec volSpec,
            double constantVolatility,
            String volatilityType,
            String dayCounter,
            String calendar,
            String businessDayConvention,
            double constantShift,
            String optionTenor,
            LocalDate exerciseDate,
            Period swapTenor,
            String swapTenorLabel,
            String side,
            double notional,
            Double strike,
            Double marketPremium) {
    }

    private record Exercise(String optionTenor, LocalDate date) {
    }

    private record ConstantConventions(
            String volatilityType,
            String dayCounter,
            String calendar,
            String businessDayConvention,
            double shift) {
    }

    private record ShiftGrid(double[][] grid, boolean matrixInput) {
    }
}
