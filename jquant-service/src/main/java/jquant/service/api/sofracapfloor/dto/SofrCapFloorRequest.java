package jquant.service.api.sofracapfloor.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Spot-starting USD SOFR compounded Cap/Floor ticket. The product is assembled from "
        + "official overnight-indexed coupons and a naked Black compounding overnight pricer; it is not "
        + "a classic Ibor CapFloor. The USD curve must be USD + SOFR and has no flat-discount fallback.")
public record SofrCapFloorRequest(
        @Schema(description = "Valuation date. Must match the USD SOFR curve as-of date.", example = "2026-12-01")
        LocalDate evaluationDate,

        @Schema(description = "CAP or FLOOR. Defaults to CAP.", example = "CAP")
        String type,

        @Schema(description = "BUY or SELL. Defaults to BUY; Sell flips the sign of the NPV.", example = "BUY")
        String side,

        @Schema(description = "USD notional. Defaults to 10,000,000.", example = "10000000")
        Double notional,

        @Schema(description = "Cap/Floor tenor. Closed list: 1Y, 2Y, 3Y, 5Y, 7Y, 10Y. Defaults to 5Y.",
                example = "5Y")
        String tenor,

        @Schema(description = "Optional absolute strike as a decimal rate. When omitted the service computes "
                + "ATM on the uncapped overnight leg and applies ATM + 100 bp for a Cap or ATM - 100 bp "
                + "for a Floor, rounded to 1 bp.", example = "0.045")
        Double strike,

        @Schema(description = "Required flat Black (shifted-lognormal) optionlet volatility as a decimal. "
                + "The demo preset uses 0.50; this is not live market data.", example = "0.50")
        Double flatVol,

        @Schema(description = "Required session USD SOFR OIS curve request. Must be USD + SOFR and carry the "
                + "same evaluation date as the ticket.")
        OisBootstrapRequest usdCurve
) {
}
