package jquant.service.api.swaption.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "European OIS swaption ticket: session OIS curve, volatility source, and terms")
public record EuropeanSwaptionRequest(
        @Schema(description = "Valuation date. Must match the discount curve and the vol surface when supplied.",
                example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Single-curve OIS definition used for discounting and for forecasting the "
                + "underlying overnight leg. Required.")
        OisBootstrapRequest discountCurve,

        @Schema(description = "Volatility source: ATM_MATRIX (primary, default) or CONSTANT (explicit secondary).",
                example = "ATM_MATRIX")
        String volMode,

        @Schema(description = "ATM grid. Required for ATM_MATRIX. In CONSTANT mode this block is optional and "
                + "supplies only the convention fields (volatilityType, dayCounter, calendar, "
                + "businessDayConvention, shift); grid fields must be omitted.")
        SwaptionVolSurfaceSpec volSurface,

        @Schema(description = "Constant volatility (decimal) when volMode is CONSTANT.", example = "0.0090")
        Double constantVolatility,

        @Schema(description = "Option expiry tenor. Either optionTenor or exerciseDate is required; when both are "
                + "supplied they must agree after calendar adjustment.", example = "5Y")
        String optionTenor,

        @Schema(description = "Explicit option exercise date. Either optionTenor or exerciseDate is required.",
                example = "2031-12-01")
        LocalDate exerciseDate,

        @Schema(description = "Underlying swap tenor", example = "10Y")
        @NotBlank String swapTenor,

        @Schema(description = "PAYER (pay fixed, default) or RECEIVER (receive fixed).", example = "PAYER")
        String side,

        @Schema(description = "Underlying swap notional", example = "10000000")
        @Positive double notional,

        @Schema(description = "Optional fixed strike. Omit for the at-the-money fair rate.", example = "0.03")
        Double strike,

        @Schema(description = "Optional observed swaption premium in spot NPV units. When supplied the official "
                + "Swaption implied-volatility solver is run and its result is returned as impliedVolatility.")
        Double marketPremium
) {
}
