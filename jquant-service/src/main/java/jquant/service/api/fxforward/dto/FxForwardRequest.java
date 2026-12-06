package jquant.service.api.fxforward.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jquant.service.api.curve.dto.OisBootstrapRequest;

import java.time.LocalDate;

@Schema(description = "Outright USD/EUR FX forward ticket. Official source = EUR and target = USD, so "
        + "spot and contracted forward are USD per EUR and the book NPV is reported in USD. The USD "
        + "curve must be USD + SOFR; the EUR curve must be EUR + ESTR (session or embedded demo), "
        + "not a cross-currency implied discount curve.")
public record FxForwardRequest(
        @Schema(description = "Valuation date. Must match both curve as-of dates.", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Required target / book / USD discount curve: USD + SOFR. Used to "
                + "discount the USD delivery leg. There is no flat discount fallback.")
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

        @Schema(description = "BUY_EUR means buy EUR / sell USD (receive source, pay target). "
                + "SELL_EUR means sell EUR / buy USD (pay source, receive target).",
                example = "BUY_EUR")
        String side,

        @Schema(description = "USD (target) notional. Defaults to 10,000,000.", example = "10000000")
        Double usdNotional,

        @Schema(description = "EUR (source) notional. Optional; defaults to usdNotional / "
                + "contractedForward. An explicit value is kept, so unmatched notionals are allowed.",
                example = "9090909.0909")
        Double eurNotional,

        @Schema(description = "Forward tenor from the spot date. Defaults to 3M.", example = "3M")
        String tenor,

        @Schema(description = "Optional value date check. When supplied it must equal the service "
                + "spot + tenor date; the default POST omits it and sends only tenor.",
                example = "2027-03-03")
        LocalDate valueDate,

        @Schema(description = "Contracted outright in USD per EUR. Required and strictly positive. "
                + "Defaults are not implied: the demo preset uses 1.10, not the fair forward.",
                example = "1.10")
        Double contractedForward
) {
}
