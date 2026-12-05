package jquant.service.api.fxforward.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated outright USD/EUR FX forward template. Demo FX, contracted forward and "
        + "terms are not live market data; attach the USD SOFR session curve before analyzing.")
public record FxForwardPreset(
        String id,
        String name,
        String description,
        String usdCurrency,
        String usdOvernightIndex,
        String eurCurrency,
        String eurOvernightIndex,
        FxForwardRequest request
) {
}
