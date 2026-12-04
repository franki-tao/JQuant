package jquant.service.api.swaption.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "ATM swaption-volatility grid and its conventions. "
        + "Provide either a quote list or a dense row-major volatilities matrix "
        + "(option tenor rows, swap tenor columns).")
public record SwaptionVolSurfaceSpec(
        @Schema(description = "Surface reference date. Defaults to the ticket evaluation date; "
                + "when supplied it must match the ticket and the discount curve.", example = "2026-12-01")
        LocalDate evaluationDate,

        @Schema(description = "Optional currency. When supplied it must match the discount curve currency.",
                example = "USD")
        String currency,

        @Schema(description = "Volatility convention: NORMAL (Bachelier, default) or SHIFTED_LOGNORMAL (Black).",
                example = "NORMAL")
        String volatilityType,

        @Schema(description = "Interpolation. Batch 1 supports BILINEAR only.", example = "BILINEAR")
        String interpolation,

        @Schema(description = "Day counter used for option times. Defaults to ACT_365F.", example = "ACT_365F")
        String dayCounter,

        @Schema(description = "Calendar for option dates. Defaults from the overnight index "
                + "(SOFR -> US_SOFR, ESTR -> TARGET, SONIA -> UK).", example = "US_SOFR")
        String calendar,

        @Schema(description = "Business-day convention. Defaults to MODIFIED_FOLLOWING.",
                example = "MODIFIED_FOLLOWING")
        String businessDayConvention,

        @Schema(description = "Ordered option tenors, e.g. [1M, 3M, 6M, 1Y, 2Y, 3Y, 5Y, 7Y, 10Y]")
        List<String> optionTenors,

        @Schema(description = "Ordered swap tenors, e.g. [1Y, 2Y, 3Y, 5Y, 7Y, 10Y, 15Y, 20Y, 30Y]")
        List<String> swapTenors,

        @Schema(description = "Sparse ATM quote list. Every option/swap grid cell must be covered "
                + "when no dense matrix is supplied.")
        List<VolQuote> quotes,

        @Schema(description = "Dense row-major matrix: volatilities[optionIndex][swapIndex].")
        double[][] volatilities,

        @Schema(description = "Optional uniform shift (decimal). Only used by SHIFTED_LOGNORMAL.",
                example = "0.02")
        Double shift,

        @Schema(description = "Optional shift matrix with the same dimensions as the volatility grid.")
        double[][] shifts,

        @Schema(description = "When true, flat-extrapolate outside the option/swap grid. Defaults to false; "
                + "out-of-grid tickets then return 400.")
        Boolean flatExtrapolation
) {
    @Schema(description = "One ATM volatility quote for an option tenor / swap tenor pair")
    public record VolQuote(
            @Schema(description = "Option tenor such as 5Y", example = "5Y")
            String optionTenor,

            @Schema(description = "Underlying swap tenor such as 10Y", example = "10Y")
            String swapTenor,

            @Schema(description = "Volatility as a decimal (0.0090 = 90 bp normal vol)", example = "0.0090")
            double volatility
    ) {
    }
}
