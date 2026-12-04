package jquant.service.api.swap.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Request payload for pricing an OIS or single-curve vanilla IRS on a bootstrapped OIS curve")
public record SwapAnalyzeRequest(
        @Schema(description = "Valuation date (YYYY-MM-DD)", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "OIS or VANILLA_IRS", example = "OIS")
        @NotBlank String productType,

        @Schema(description = "Currency code: USD, EUR, or GBP", example = "USD")
        @NotBlank String currency,

        @Schema(description = "Overnight RFR index used to bootstrap the curve: SOFR, ESTR, or SONIA",
                example = "SOFR")
        @NotBlank String overnightIndex,

        @Schema(description = "Interpolation: LOG_LINEAR_DISCOUNT, CUBIC_SPLINE, or CONVEX_MONOTONE",
                example = "LOG_LINEAR_DISCOUNT")
        @NotBlank String interpolation,

        @Schema(description = "OIS settlement days (T+n) for the curve and, by default, the swap spot lag. "
                + "Defaults to 2 when omitted.", example = "2")
        @PositiveOrZero Integer settlementDays,

        @Schema(description = "Editable OIS market quotes from 1M through 30Y. Rates are decimals (0.0433 = 4.33%).")
        @NotEmpty @Valid List<OisBootstrapRequest.Quote> quotes,

        @Schema(description = "Swap tenor such as 5Y. Required unless both startDate and endDate are supplied.",
                example = "5Y")
        String tenor,

        @Schema(description = "Optional explicit start (effective) date. When omitted, start is the spot date "
                + "implied by settlementDays.")
        LocalDate startDate,

        @Schema(description = "Optional explicit maturity date. When omitted, maturity is start plus tenor.")
        LocalDate endDate,

        @Schema(description = "Notional amount in currency units", example = "10000000")
        @NotNull @Positive Double notional,

        @Schema(description = "Fixed rate in decimal (e.g. 0.0355 = 3.55%). Ignored when solvePar is true; "
                + "when omitted and solvePar is not false, the swap is priced at par.")
        Double fixedRate,

        @Schema(description = "When true (the default if fixedRate is omitted), the fixed rate is set to the "
                + "fair/par rate so NPV is approximately zero.")
        Boolean solvePar,

        @Schema(description = "PAY_FIXED (payer) or RECEIVE_FIXED (receiver). Defaults to PAY_FIXED.",
                example = "PAY_FIXED")
        String side,

        @Schema(description = "Optional fixed-leg payment frequency: ANNUAL, SEMIANNUAL, QUARTERLY, MONTHLY. "
                + "When omitted, official builder defaults are used (annual for OIS).")
        String fixedFrequency,

        @Schema(description = "Optional floating/overnight-leg payment frequency. When omitted, official "
                + "builder defaults are used (annual for OIS; Ibor tenor for vanilla IRS).")
        String floatingFrequency,

        @Schema(description = "Optional fixed-leg day count, e.g. ACT_360, ACT_365F, THIRTY_360_BOND. "
                + "When omitted, official builder defaults are used.")
        String fixedDayCounter,

        @Schema(description = "Optional holiday calendar: US_SETTLEMENT, TARGET, UK. When omitted, the "
                + "index fixing calendar is used.")
        String calendar,

        @Schema(description = "Optional business-day convention. Defaults to MODIFIED_FOLLOWING.")
        String businessDayConvention,

        @Schema(description = "Optional floating Ibor tenor for VANILLA_IRS, e.g. 3M or 6M. Defaults: "
                + "USD 3M, EUR 6M, GBP 6M.")
        String iborTenor,

        @Schema(description = "Parallel quote bump in basis points used for central DV01. Defaults to 1.0.",
                example = "1.0")
        @Positive Double dv01BumpBps
) {
}
