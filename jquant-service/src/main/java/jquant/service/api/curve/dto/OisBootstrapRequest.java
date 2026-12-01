package jquant.service.api.curve.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Request payload for bootstrapping an OIS yield curve from market quotes")
public record OisBootstrapRequest(
        @Schema(description = "Valuation date (YYYY-MM-DD)", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Currency code: USD, EUR, or GBP", example = "USD")
        @NotBlank String currency,

        @Schema(description = "Overnight RFR index: SOFR, ESTR, or SONIA", example = "SOFR")
        @NotBlank String overnightIndex,

        @Schema(description = "Interpolation: LOG_LINEAR_DISCOUNT, CUBIC_SPLINE, or CONVEX_MONOTONE",
                example = "LOG_LINEAR_DISCOUNT")
        @NotBlank String interpolation,

        @Schema(description = "OIS settlement days (T+n). Defaults to 2 when omitted.", example = "2")
        @PositiveOrZero Integer settlementDays,

        @Schema(description = "Editable OIS market quotes from 1M through 30Y. Rates are decimals (0.0433 = 4.33%).")
        @NotEmpty @Valid List<Quote> quotes
) {
    @Schema(description = "A single OIS tenor / rate quote")
    public record Quote(
            @Schema(description = "Tenor such as 1M, 18M or 30Y", example = "5Y")
            @NotBlank String tenor,

            @Schema(description = "OIS fixed rate in decimal (e.g. 0.0433 = 4.33%)", example = "0.0433")
            double rate
    ) {
    }
}
