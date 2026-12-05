package jquant.service.api.risk;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One key-rate IR01 bucket for workbench responses (DON-83).
 *
 * <p>Shared across Bond / Swaption / CapFloor / XCCY — do not duplicate.
 */
@Schema(description = "Key-rate (bucketed) IR01 at one tenor")
public record Ir01Bucket(
        @Schema(example = "5Y") String tenor,
        @Schema(description = "NPV(+1bp triangular continuous zero at this key) − base NPV")
        double ir01
) {
}
