package jquant.service.api.cds.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Single-name standard CDS ticket on the session OIS curve, with either a bootstrapped "
        + "par-spread credit curve or an explicit flat hazard.")
public record CdsSingleNameRequest(
        @Schema(description = "Valuation date. Must match the discount curve as-of.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required single-curve OIS definition used for discounting. There is no flat "
                + "discount fallback.")
        OisBootstrapRequest discountCurve,

        @Schema(description = "Credit source: PAR_SPREADS (primary, default) or FLAT_HAZARD (explicit "
                + "secondary).", example = "PAR_SPREADS")
        String creditMode,

        @Schema(description = "Credit-curve definition. Required in PAR_SPREADS mode.")
        CdsCreditCurveSpec creditCurve,

        @Schema(description = "Explicit flat hazard rate (decimal) when creditMode is FLAT_HAZARD.",
                example = "0.0125")
        Double flatHazardRate,

        @Schema(description = "BUY_PROTECTION (default) or SELL_PROTECTION.", example = "BUY_PROTECTION")
        String side,

        @Schema(description = "Protection notional", example = "10000000")
        @Positive double notional,

        @Schema(description = "CDS tenor from the evaluation date. Either tenor or maturityDate is required; "
                + "5Y is used when both are omitted.", example = "5Y")
        String tenor,

        @Schema(description = "Explicit CDS maturity date. When both tenor and maturityDate are supplied they "
                + "must agree under the selected date-generation rule.", example = "2031-12-20")
        LocalDate maturityDate,

        @Schema(description = "Standard running coupon. 0.01 (100 bp) is the default; 0.05 (500 bp) is also "
                + "standard. In PAR_SPREAD quote mode this is the quoted par spread.", example = "0.01")
        Double runningCoupon,

        @Schema(description = "Quoted upfront rate for STANDARD_UPFRONT. Defaults to 0 and may be 0. "
                + "Must be omitted/zero in PAR_SPREAD mode.", example = "0.0")
        Double upfront,

        @Schema(description = "STANDARD_UPFRONT (default) or PAR_SPREAD (running spread equals the quoted par, "
                + "upfront 0).", example = "STANDARD_UPFRONT")
        String quoteConvention,

        @Schema(description = "Protection recovery rate. Must agree with the credit-curve recovery when both "
                + "are supplied.", example = "0.40")
        Double recoveryRate,

        @Schema(description = "Pricing engine: ISDA (default) or MIDPOINT.", example = "ISDA")
        String engine,

        @Schema(description = "Schedule date-generation rule: CDS (default, 2009 Big Bang) or the explicit "
                + "CDS2015 variant.", example = "CDS")
        String dateGenerationRule
) {
}
