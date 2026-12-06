package jquant.service.api.ois.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Overnight-indexed swap ticket priced on a session OIS curve. "
        + "USD requires USD+SOFR; EUR requires EUR+ESTR. There is no VANILLA_IRS mode "
        + "and no flat-discount fallback on this resource.")
public record OisRequest(
        @Schema(description = "Valuation date. Must match curve as-of.", example = "2026-12-01")
        LocalDate evaluationDate,

        @Schema(description = "Required session OIS curve. Must match currency "
                + "(USD+SOFR or EUR+ESTR) and evaluationDate.")
        OisBootstrapRequest curve,

        @Schema(description = "USD or EUR.", example = "USD")
        String currency,

        @Schema(description = "PAY_FIXED (payer) or RECEIVE_FIXED (receiver). Defaults to PAY_FIXED.",
                example = "PAY_FIXED")
        String side,

        @Schema(description = "Notional in currency units. Defaults to 10,000,000.",
                example = "10000000")
        Double notional,

        @Schema(description = "Swap tenor. Closed list: 1Y, 2Y, 3Y, 5Y, 7Y, 10Y, 15Y, 20Y, 30Y. "
                + "Defaults to 5Y.", example = "5Y")
        String tenor,

        @Schema(description = "Fixed rate as a decimal (0.03 = 3%). Ignored when solvePar is true.",
                example = "0.03")
        Double fixedRate,

        @Schema(description = "When true (default if fixedRate is omitted), the fixed rate is set "
                + "to the fair/par rate so NPV is approximately zero.")
        Boolean solvePar
) {
}
