package jquant.service.api.xccy.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "USD/EUR overnight basis swap ticket, priced either constant-notional (default) or "
        + "mark-to-market with a USD-resetting leg. The domestic curve must be USD + SOFR and the foreign "
        + "curve must be EUR + ESTR. FX spot is a request-local quote in domestic currency per unit of "
        + "foreign currency.")
public record XccyRequest(
        @Schema(description = "Valuation date. Must match both curve as-of dates.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required domestic OIS definition: USD + SOFR. Used to discount the USD leg "
                + "and forecast SOFR. There is no flat discount fallback.")
        OisBootstrapRequest domesticCurve,

        @Schema(description = "Required foreign OIS definition: EUR + ESTR (workbench session or "
                + "embedded demo for API/Swagger clients); not a cross-currency implied discount curve.")
        OisBootstrapRequest foreignCurve,

        @Schema(description = "FX spot in domestic currency per unit of foreign currency (USD per EUR). "
                + "Required and strictly positive; there is no silent FX = 1 fallback.", example = "1.10")
        Double fxSpot,

        @Schema(description = "FX quote convention. The only supported value is DOMESTIC_PER_FOREIGN.",
                example = "DOMESTIC_PER_FOREIGN")
        String fxQuoteConvention,

        @Schema(description = "PAY_FOREIGN (default, pay EUR / receive USD) or PAY_DOMESTIC "
                + "(pay USD / receive EUR). Raw payer / receiver aliases are rejected.",
                example = "PAY_FOREIGN")
        String side,

        @Schema(description = "Domestic (USD) notional. Defaults to 10,000,000.", example = "10000000")
        Double domesticNotional,

        @Schema(description = "Foreign (EUR) notional. Optional; defaults to domesticNotional / fxSpot.",
                example = "9090909.0909")
        Double foreignNotional,

        @Schema(description = "Ticket tenor from the effective start. Defaults to 5Y.", example = "5Y")
        String tenor,

        @Schema(description = "Optional start date. Defaults to the T+2 joint US_SOFR / TARGET spot date. "
                + "A start before the evaluation date is rejected; a start after the rolled spot date is "
                + "a forward-starting ticket and is rejected in this slice.", example = "2026-12-03")
        LocalDate startDate,

        @Schema(description = "Optional end date. Either endDate or tenor is used; when both are supplied "
                + "they must agree. Defaults to 5Y from the effective start.", example = "2031-12-03")
        LocalDate endDate,

        @Schema(description = "Foreign (EUR) leg spread over compounded ESTR. Defaults to -0.0025.",
                example = "-0.0025")
        Double foreignSpread,

        @Schema(description = "Domestic (USD) leg spread over compounded SOFR. Defaults to 0.0.",
                example = "0.0")
        Double domesticSpread,

        @Schema(description = "Leg gearing. Defaults to 1.0.", example = "1.0")
        Double gearing,

        @Schema(description = "CONSTANT_NOTIONAL (default when omitted) or MARK_TO_MARKET. Mark-to-market "
                + "resets the USD (domestic) leg every period while the EUR notional stays constant. "
                + "Unknown modes are rejected.", example = "CONSTANT_NOTIONAL")
        String mode
) {
}
