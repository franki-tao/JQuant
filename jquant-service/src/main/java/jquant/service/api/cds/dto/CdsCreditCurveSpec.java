package jquant.service.api.cds.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

import java.util.List;

@Schema(description = "Credit-curve definition for a single-name CDS. In PAR_SPREADS mode the pillar list is "
        + "required and is bootstrapped with SpreadCdsHelper; in FLAT_HAZARD mode the explicit flat hazard on the "
        + "parent request is used instead.")
public record CdsCreditCurveSpec(
        @Schema(description = "Credit currency. Optional; when omitted it follows the discount curve currency.",
                example = "USD")
        String currency,

        @Schema(description = "Recovery rate used by the credit bootstrap. Must agree with the ticket recovery "
                + "when both are supplied.", example = "0.40")
        Double recoveryRate,

        @Schema(description = "Credit-curve day counter. ISDA requires ACT_365F, which is the default.",
                example = "ACT_365F")
        String dayCounter,

        @Schema(description = "Hazard-rate interpolation / trait. Backward-flat hazard rates are the supported "
                + "primary mode.", example = "BACKWARD_FLAT")
        String interpolation,

        @Schema(description = "Par-spread pillars, tenor and decimal spread. Required and non-empty in "
                + "PAR_SPREADS mode; ignored in FLAT_HAZARD mode.")
        @Valid List<Pillar> pillars
) {
    @Schema(description = "One par-spread pillar")
    public record Pillar(
            @Schema(description = "Pillar tenor such as 6M or 5Y", example = "5Y")
            String tenor,

            @Schema(description = "Par spread in decimal (0.0090 = 90 bp)", example = "0.0090")
            double parSpread
    ) {
    }
}
