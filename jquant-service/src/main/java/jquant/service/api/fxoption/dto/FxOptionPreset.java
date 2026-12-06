package jquant.service.api.fxoption.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated USD/EUR European FX option template. Demo spot, strike and vol are "
        + "not live market data; attach the USD SOFR and EUR ESTR session curves before analyzing.")
public record FxOptionPreset(
        String id,
        String name,
        String description,
        String usdCurrency,
        String usdOvernightIndex,
        String eurCurrency,
        String eurOvernightIndex,
        FxOptionRequest request
) {
}
