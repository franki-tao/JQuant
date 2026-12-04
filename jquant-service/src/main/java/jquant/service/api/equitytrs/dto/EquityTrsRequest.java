package jquant.service.api.equitytrs.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Equity total-return swap ticket on the session OIS curve. Receive equity (default) or "
        + "pay equity against a compounded overnight funding leg.")
public record EquityTrsRequest(
        @Schema(description = "Valuation date. Must match the discount curve as-of.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required single-curve OIS definition. Used for discounting, the overnight "
                + "funding forecast and the equity interest / repo curve. There is no flat discount fallback.")
        OisBootstrapRequest discountCurve,

        @Schema(description = "Equity market inputs. Required; spot and dividendYield must both be supplied.")
        EquityTrsEquitySpec equity,

        @Schema(description = "RECEIVE_EQUITY (default) or PAY_EQUITY. Raw payer / receiver aliases are "
                + "rejected.", example = "RECEIVE_EQUITY")
        String side,

        @Schema(description = "Equity notional", example = "10000000")
        @Positive double notional,

        @Schema(description = "Optional start date. Defaults to the curve as-of, rolled forward to the next "
                + "good NYSE and SOFR business day. A start before the as-of is rejected; a start after the "
                + "rolled spot date is a forward-starting ticket and is rejected in this slice.",
                example = "2026-12-01")
        LocalDate startDate,

        @Schema(description = "Optional end date. Either endDate or tenor is used; when both are supplied they "
                + "must agree. Defaults to 1Y from the effective start.", example = "2027-12-01")
        LocalDate endDate,

        @Schema(description = "Ticket tenor from the effective start. Defaults to 1Y.", example = "1Y")
        String tenor,

        @Schema(description = "Funding margin over compounded overnight. Defaults to 0.0035.",
                example = "0.0035")
        Double margin,

        @Schema(description = "Funding gearing. Defaults to 1.0.", example = "1.0")
        Double gearing,

        @Schema(description = "Equity settlement frequency: ONCE (default, at maturity) or QUARTERLY.",
                example = "ONCE")
        String equityPaymentFrequency,

        @Schema(description = "Funding leg day counter. Defaults to ACT_360 for USD SOFR.",
                example = "ACT_360")
        String fundingDayCounter,

        @Schema(description = "Payment business-day convention. Defaults to FOLLOWING.",
                example = "FOLLOWING")
        String paymentConvention,

        @Schema(description = "Payment lag in days. Defaults to 0.", example = "0")
        Integer paymentDelay
) {
}
