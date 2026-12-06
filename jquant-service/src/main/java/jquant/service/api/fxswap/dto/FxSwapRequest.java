package jquant.service.api.fxswap.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Spot-starting USD/EUR FX swap ticket. Official source = EUR and target = USD, "
        + "so spot, near/far outrights and swap points are USD per EUR and the book NPV is reported in "
        + "USD. Priced as two official FxForward instruments (near + far) with opposite sides and the "
        + "same EUR source notional. The USD curve must be USD + SOFR; the EUR curve must be EUR + ESTR "
        + "and is an EUR ESTR OIS curve (session or embedded demo), not a cross-currency implied discount curve.")
public record FxSwapRequest(
        @Schema(description = "Valuation date. Must match both curve as-of dates.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required target / book / USD discount curve: USD + SOFR. Used to "
                + "discount the USD delivery legs. There is no flat discount fallback.")
        OisBootstrapRequest usdCurve,

        @Schema(description = "Required source / EUR discount curve: EUR + ESTR (workbench session or "
                + "embedded demo for API/Swagger clients); not a cross-currency implied discount curve.")
        OisBootstrapRequest eurCurve,

        @Schema(description = "FX spot in USD per EUR (target per source). Required and strictly "
                + "positive; there is no silent FX = 1 fallback.", example = "1.10")
        Double fxSpot,

        @Schema(description = "FX quote convention. The only supported value is DOMESTIC_PER_FOREIGN, "
                + "meaning USD (domestic book currency) per EUR.", example = "DOMESTIC_PER_FOREIGN")
        String fxQuoteConvention,

        @Schema(description = "BUY_EUR_NEAR_SELL_EUR_FAR means buy EUR near / sell EUR far (receive "
                + "EUR near, pay EUR far); SELL_EUR_NEAR_BUY_EUR_FAR is the opposite. Defaults to "
                + "BUY_EUR_NEAR_SELL_EUR_FAR. Raw BUY/SELL, PAYER/RECEIVER and paySourceCurrency "
                + "aliases are rejected.", example = "BUY_EUR_NEAR_SELL_EUR_FAR")
        String side,

        @Schema(description = "EUR (source) notional, the primary ticket size. Defaults to "
                + "10,000,000.", example = "10000000")
        Double eurNotional,

        @Schema(description = "Near outright in USD per EUR. Required and strictly positive. The near "
                + "value date is the rolled T+2 spot date.", example = "1.10")
        Double nearOutright,

        @Schema(description = "Far swap points in signed EURUSD pips (rate difference x 10,000). "
                + "Points-primary: far outright = near outright + farPoints / 10,000. Defaults to 0, "
                + "so the demo far outright equals the near outright.", example = "0")
        Double farPoints,

        @Schema(description = "Optional explicit far outright override in USD per EUR. When supplied it "
                + "wins and the swap points are derived as (farOutright - nearOutright) x 10,000.",
                example = "1.10")
        Double farOutright,

        @Schema(description = "Far tenor from the spot date. Closed list: 1W, 1M, 2M, 3M, 6M, 9M, 1Y, "
                + "2Y. Defaults to 3M; ON/TN/SN and forward-starting near tickets are not supported.",
                example = "3M")
        String farTenor
) {
}
