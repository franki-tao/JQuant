package jquant.service.api.ndf.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Cash-settled USD NDF ticket for USD/CNY, USD/KRW, USD/TWD or USD/BRL. "
        + "Cash settlement is in USD. Spot, contracted NDF and market NDF are required "
        + "outrights in quote currency per USD for the selected pair. The USD curve must "
        + "be USD + SOFR; there is no EUR or local-currency discount curve. Omitted pair "
        + "defaults to USD/CNY. Per-pair holiday caveats apply (China tables end in 2025; "
        + "Taiwan tables end in 2026).")
public record NdfRequest(
        @Schema(description = "Valuation date. Must match usdCurve as-of.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required USD discount curve: USD + SOFR. Used to discount the "
                + "USD cash settlement on the value date. There is no flat discount fallback.")
        OisBootstrapRequest usdCurve,

        @Schema(description = "Optional pair label. Omitted defaults to USD/CNY. When present "
                + "must be one of USD/CNY, USD/KRW, USD/TWD, USD/BRL.", example = "USD/CNY")
        String pair,

        @Schema(description = "Optional settlement currency. When present must be USD.",
                example = "USD")
        String settlementCurrency,

        @Schema(description = "Optional quote convention. Omitted defaults to the selected "
                + "pair's convention (e.g. CNY_PER_USD). When present must match that pair.",
                example = "CNY_PER_USD")
        String quoteConvention,

        @Schema(description = "FX spot in quote currency per USD. Required and strictly positive.",
                example = "7.25")
        Double fxSpot,

        @Schema(description = "Contracted NDF outright in quote currency per USD. Required and "
                + "strictly positive.", example = "7.25")
        Double contractedNdf,

        @Schema(description = "Market NDF outright in quote currency per USD used to mark the "
                + "ticket. Required and strictly positive.", example = "7.26")
        Double marketNdf,

        @Schema(description = "BUY_USD means buy USD / sell the quote currency at the contracted "
                + "rate (s = +1). SELL_USD means sell USD / buy the quote currency (s = -1).",
                example = "BUY_USD")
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
