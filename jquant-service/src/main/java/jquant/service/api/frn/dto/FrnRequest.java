package jquant.service.api.frn.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "USD SOFR compounded-in-arrears floating-rate note ticket priced on "
        + "the session USD SOFR OIS curve. Conventions (quarterly Actual/360, lookback 2, "
        + "observation shift, payment lag 2, telescopic value dates) are locked in the "
        + "service. There is no EUR, LIBOR, or FloatingRateBond mode on this resource.")
public record FrnRequest(
        @Schema(description = "Valuation date. Must match curve as-of.", example = "2026-12-01")
        LocalDate evaluationDate,

        @Schema(description = "Required USD SOFR session OIS curve. Must match evaluationDate.")
        OisBootstrapRequest curve,

        @Schema(description = "Issue / schedule start date. Defaults to USD SOFR spot "
                + "(T+2 after evaluationDate, rolled). When supplied it must equal that spot.",
                example = "2026-12-03")
        LocalDate issueDate,

        @Schema(description = "Maturity date. Optional when tenor is supplied; when both "
                + "are present maturity is derived from tenor and issueDate.",
                example = "2031-12-03")
        LocalDate maturityDate,

        @Schema(description = "Closed list: 1Y, 2Y, 3Y, 5Y, 7Y, 10Y. Defaults to 5Y.",
                example = "5Y")
        String tenor,

        @Schema(description = "Face amount in USD. Defaults to 1,000,000.", example = "1000000")
        Double faceAmount,

        @Schema(description = "Quoted margin as a decimal (0.0025 = 25 bp). Required when "
                + "solveFairSpread is false.", example = "0.0025")
        Double spread,

        @Schema(description = "When true, solve the spread so dirty settlement value ≈ face; "
                + "submitted spread is ignored for the coupon.")
        Boolean solveFairSpread,

        @Schema(description = "Bond settlement days. Defaults to the curve settlement days "
                + "(typically 2).", example = "2")
        Integer settlementDays
) {
}
