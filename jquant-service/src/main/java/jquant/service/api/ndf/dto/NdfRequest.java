package jquant.service.api.ndf.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "USD/CNY non-deliverable forward ticket. Cash settlement is in USD. "
        + "Spot, contracted NDF and market NDF are required outrights in CNY per USD. "
        + "The USD curve must be USD + SOFR; there is no EUR or CNY discount curve. "
        + "China SSE/IB holiday tables in the library currently end in 2025 — 2026–2027 "
        + "variable holidays (including Spring Festival) may be incomplete.")
public record NdfRequest(
        @Schema(description = "Valuation date. Must match usdCurve as-of.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required USD discount curve: USD + SOFR. Used to discount the "
                + "USD cash settlement on the value date. There is no flat discount fallback.")
        OisBootstrapRequest usdCurve,

        @Schema(description = "Optional pair label. When present must be USD/CNY; the service "
                + "hard-locks this pair.", example = "USD/CNY")
        String pair,

        @Schema(description = "Optional settlement currency. When present must be USD.",
                example = "USD")
        String settlementCurrency,

        @Schema(description = "Optional quote convention. When present must be CNY_PER_USD.",
                example = "CNY_PER_USD")
        String quoteConvention,

        @Schema(description = "FX spot in CNY per USD. Required and strictly positive.",
                example = "7.25")
        Double fxSpot,

        @Schema(description = "Contracted NDF outright in CNY per USD. Required and strictly "
                + "positive.", example = "7.25")
        Double contractedNdf,

        @Schema(description = "Market NDF outright in CNY per USD used to mark the ticket. "
                + "Required and strictly positive.", example = "7.26")
        Double marketNdf,

        @Schema(description = "BUY_USD means buy USD / sell CNY at the contracted rate (s = +1). "
                + "SELL_USD means sell USD / buy CNY (s = -1).", example = "BUY_USD")
        String side,

        @Schema(description = "USD notional. Defaults to 10,000,000.", example = "10000000")
        Double usdNotional,

        @Schema(description = "Forward tenor from the spot date. Defaults to 3M.", example = "3M")
        String tenor,

        @Schema(description = "Optional value / settlement date check. When supplied it must "
                + "equal the service spot + tenor date.", example = "2027-03-03")
        LocalDate valueDate,

        @Schema(description = "Business days between fixing and value date on the joint calendar. "
                + "Defaults to 2.", example = "2")
        Integer fixingLagDays
) {
}
