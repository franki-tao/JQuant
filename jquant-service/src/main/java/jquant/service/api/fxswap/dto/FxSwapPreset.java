package jquant.service.api.fxswap.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated spot-starting USD/EUR FX swap template. Demo FX, swap points and terms "
        + "are not live market data; attach the USD SOFR session curve before analyzing.")
public record FxSwapPreset(
        String id,
        String name,
        String description,
        String usdCurrency,
        String usdOvernightIndex,
        String eurCurrency,
        String eurOvernightIndex,
        FxSwapRequest request
) {
}
