package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

@Schema(description = "A single call or put exercise in the bond's option schedule")
public record CallabilitySpec(
        @Schema(description = "Exercise date", example = "2006-02-23")
        @NotNull LocalDate date,

        @Schema(description = "CALL or PUT", example = "CALL")
        @NotBlank String type,

        @Schema(description = "Exercise price, typically a clean price per 100 face", example = "110.0")
        double price,

        @Schema(description = "CLEAN (default) or DIRTY", example = "CLEAN")
        String priceType
) {
}
