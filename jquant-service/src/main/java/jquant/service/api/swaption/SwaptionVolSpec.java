package jquant.service.api.swaption;

import jquant.service.common.QuantTypeMapper;
import jquant.termstructures.volatility.Sarb;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.DayCounter;

import java.time.LocalDate;
import java.util.List;

/**
 * Normalized, immutable description of an ATM swaption-volatility grid.
 *
 * <p>This is the request-local input to {@link SwaptionVolCache}. All labels
 * are already canonicalized by {@code SwaptionPricingService}; the record
 * keeps defensive copies of the node arrays and never exposes its internal
 * storage, so a snapshot of this object is safe to keep in the process-wide
 * LRU.
 *
 * <p>The grid is stored row-major by option tenor: {@code volatilities[i][j]}
 * is the quote for {@code optionTenors[i]} × {@code swapTenors[j]}.
 */
public record SwaptionVolSpec(
        LocalDate evaluationDate,
        String currency,
        String volatilityType,
        String interpolation,
        String dayCounter,
        String calendar,
        String businessDayConvention,
        List<String> optionTenors,
        List<String> swapTenors,
        double[][] volatilities,
        double[][] shifts,
        boolean flatExtrapolation,
        boolean shiftMatrixInput) {

    public SwaptionVolSpec {
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency is required for a swaption vol surface");
        }
        if (optionTenors == null || optionTenors.isEmpty() || swapTenors == null || swapTenors.isEmpty()) {
            throw new IllegalArgumentException("option and swap tenors are required for a swaption vol surface");
        }
        if (volatilities == null || volatilities.length == 0) {
            throw new IllegalArgumentException("volatilities are required for a swaption vol surface");
        }
        if (volatilities.length != optionTenors.size()) {
            throw new IllegalArgumentException("volatilities row count must match the option tenor count");
        }
        for (int i = 0; i < volatilities.length; i++) {
            if (volatilities[i] == null || volatilities[i].length != swapTenors.size()) {
                throw new IllegalArgumentException("volatilities column count must match the swap tenor count");
            }
            for (double vol : volatilities[i]) {
                if (!Double.isFinite(vol) || vol <= 0.0) {
                    throw new IllegalArgumentException("swaption volatilities must be finite and positive");
                }
            }
        }
        if (shifts != null && shifts.length != 0) {
            if (shifts.length != optionTenors.size()) {
                throw new IllegalArgumentException("shift matrix row count must match the option tenor count");
            }
            for (double[] row : shifts) {
                if (row == null || row.length != swapTenors.size()) {
                    throw new IllegalArgumentException("shift matrix column count must match the swap tenor count");
                }
                for (double shift : row) {
                    if (!Double.isFinite(shift)) {
                        throw new IllegalArgumentException("swaption shifts must be finite");
                    }
                }
            }
        }
        optionTenors = List.copyOf(optionTenors);
        swapTenors = List.copyOf(swapTenors);
        volatilities = deepCopy(volatilities);
        shifts = shifts == null || shifts.length == 0 ? null : deepCopy(shifts);
    }

    @Override
    public double[][] volatilities() {
        return deepCopy(volatilities);
    }

    @Override
    public double[][] shifts() {
        return shifts == null ? null : deepCopy(shifts);
    }

    public Sarb.VolatilityType quantVolatilityType() {
        return switch (volatilityType) {
            case "NORMAL" -> Sarb.VolatilityType.Normal;
            case "SHIFTED_LOGNORMAL" -> Sarb.VolatilityType.ShiftedLognormal;
            default -> throw new IllegalArgumentException(
                    "Unsupported volatilityType: " + volatilityType
                            + " (expected NORMAL or SHIFTED_LOGNORMAL)");
        };
    }

    public Calendar quantCalendar() {
        return QuantTypeMapper.toCalendar(calendar);
    }

    public BusinessDayConvention quantBusinessDayConvention() {
        return QuantTypeMapper.toBusinessDayConvention(businessDayConvention);
    }

    public DayCounter quantDayCounter() {
        return QuantTypeMapper.toDayCounter(dayCounter);
    }

    public int gridSize() {
        return optionTenors.size() * swapTenors.size();
    }

    private static double[][] deepCopy(double[][] source) {
        double[][] copy = new double[source.length][];
        for (int i = 0; i < source.length; i++) {
            copy[i] = source[i].clone();
        }
        return copy;
    }
}
