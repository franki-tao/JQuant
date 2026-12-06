package jquant.service.api.fxoption.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "USD/EUR European FX option ticket (Garman–Kohlhagen). Spot and strike are "
        + "USD per EUR. The USD curve must be USD + SOFR (domestic); the EUR curve must be EUR + ESTR "
        + "(foreign). Volatility is absolute Black vol (e.g. 0.10 = 10%). Side BUY/SELL refers to the "
        + "option, not to EUR cash.")
public record FxOptionRequest(
        @Schema(description = "Valuation date. Must match both curve as-of dates.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required domestic / USD discount curve: USD + SOFR. There is no flat "
                + "discount fallback.")
        OisBootstrapRequest usdCurve,

        @Schema(description = "Required foreign / EUR curve: EUR + ESTR (workbench session or embedded "
                + "demo for API/Swagger clients).")
        OisBootstrapRequest eurCurve,

        @Schema(description = "CALL or PUT.", example = "CALL")
        String optionType,

        @Schema(description = "BUY or SELL of the option (not BUY_EUR / SELL_EUR).", example = "BUY")
        String side,

        @Schema(description = "Closed tenor from spot: 1M, 2M, 3M, 6M, 9M, 1Y, 2Y. Defaults to 3M.",
                example = "3M")
        String tenor,

        @Schema(description = "Optional expiry check. When supplied it must equal the derived expiry "
                + "(two joint-calendar business days before delivery).", example = "2027-03-01")
        LocalDate expiryDate,

        @Schema(description = "Optional delivery check. When supplied it must equal the FX Forward "
                + "value date for the same tenor (spot + tenor, Modified Following).",
                example = "2027-03-03")
        LocalDate deliveryDate,

        @Schema(description = "EUR (foreign) notional. Defaults to 1,000,000.", example = "1000000")
        Double eurNotional,

        @Schema(description = "FX spot in USD per EUR. Required and strictly positive.", example = "1.10")
        Double fxSpot,

        @Schema(description = "Strike in USD per EUR. Required and strictly positive. Demo is ATM-spot "
                + "(strike = spot).", example = "1.10")
        Double strike,

        @Schema(description = "Absolute Black volatility (e.g. 0.10 = 10%). Required and strictly "
                + "positive.", example = "0.10")
        Double volatility,

        @Schema(description = "FX quote convention. Locked to \"USD per EUR\".", example = "USD per EUR")
        String fxQuoteConvention
) {
}
