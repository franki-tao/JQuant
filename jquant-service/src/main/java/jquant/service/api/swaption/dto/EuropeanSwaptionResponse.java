package jquant.service.api.swaption.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.risk.Ir01Bucket;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "European swaption valuation: ticket echo, price, analytic risk, vol provenance, "
        + "underlying cashflows and elapsed time")
public record EuropeanSwaptionResponse(
        LocalDate evaluationDate,
        @Schema(description = "PAYER or RECEIVER", example = "PAYER")
        String side,
        double notional,
        @Schema(description = "Echoed option tenor; null when only an explicit exerciseDate was supplied")
        String optionTenor,
        LocalDate exerciseDate,
        String swapTenor,
        LocalDate swapStartDate,
        LocalDate swapMaturityDate,
        double strike,
        @Schema(description = "True when the strike was omitted and the fair/ATM rate was used")
        boolean strikeWasAtm,

        double npv,
        @Schema(description = "NPV of the underlying fixed-vs-overnight swap at the same strike and curve")
        double underlyingSwapNpv,
        double annuity,
        double atmForward,
        @Schema(description = "Interpolated input volatility at the ticket (stdDev / sqrt(T)); not the solver result")
        double interpolatedVolatility,
        @Schema(description = "interpolatedVolatility in basis points when the convention is NORMAL; null for shifted lognormal")
        Double interpolatedVolatilityBps,
        @Schema(description = "Analytic vega in currency units per 1.00 of volatility")
        double vega,
        @Schema(description = "Analytic forward delta")
        double delta,
        double timeToExpiry,
        double swapLength,

        String volMode,
        String volatilityType,
        @Schema(description = "BachelierSwaptionEngine or BlackSwaptionEngine", example = "BachelierSwaptionEngine")
        String engine,

        DiscountCurveSummary discountCurve,
        VolProvenance volSurface,

        @Schema(description = "Echoed observed premium; null when not supplied")
        Double marketPremium,
        @Schema(description = "Official solver implied volatility for marketPremium; null when not supplied")
        Double impliedVolatility,
        @Schema(description = "Solver implied volatility in basis points when the convention is NORMAL; null otherwise")
        Double impliedVolatilityBps,

        List<CashFlowRow> cashFlows,
        String settlementType,
        String settlementMethod,
        double elapsedMs,
        @Schema(description = "Parallel IR01: NPV(+1bp continuous zero spread) minus base NPV, USD per +1bp")
        double ir01,
        @Schema(description = "Key-rate IR01 buckets (12 tenors) on the USD SOFR curve")
        List<Ir01Bucket> bucketedIr01
) {
    @Schema(description = "Bootstrapped OIS discount/forecast curve provenance and cache status")
    public record DiscountCurveSummary(
            String currency,
            String overnightIndex,
            String interpolation,
            String interpolatorTrait,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            LocalDate curveEnd,
            int settlementDays,
            String curveDayCounter,
            boolean curveReused
    ) {
    }

    @Schema(description = "Volatility grid provenance, the ticket lookup, and the echoed ATM quotes")
    public record VolProvenance(
            String currency,
            String volatilityType,
            @Schema(description = "BILINEAR for ATM_MATRIX, CONSTANT for the explicit secondary mode")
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
            @Schema(description = "Uniform/scalar shift when available; null for a non-uniform shift matrix")
            Double shift,
            boolean shiftMatrix,
            boolean volReused,
            VolLookup lookup,
            List<VolQuoteRow> quotes
    ) {
    }

    @Schema(description = "Where the ticket falls in the vol grid and which interpolation was used")
    public record VolLookup(
            double optionTime,
            double swapLength,
            boolean optionOnGrid,
            boolean swapOnGrid,
            boolean exactNode,
            @Schema(description = "EXACT_NODE, BILINEAR, FLAT_EXTRAPOLATION or CONSTANT")
            String interpolation,
            double volatility,
            Double volatilityBps
    ) {
    }

    @Schema(description = "One ATM grid node echoed from the request")
    public record VolQuoteRow(
            String optionTenor,
            String swapTenor,
            double optionTime,
            double swapLength,
            double volatility,
            @Schema(description = "Volatility in basis points when the convention is NORMAL; null otherwise")
            Double volatilityBps,
            @Schema(description = "True for the exact option/swap cell used by the ticket, when there is one")
            boolean pricedCell
    ) {
    }

    @Schema(description = "Underlying fixed or overnight cash-flow row, signed by the swap direction")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            @Schema(description = "FIXED or OVERNIGHT")
            String type,
            Double rate,
            double amount,
            double discountFactor,
            double presentValue
    ) {
    }
}
