package jquant.service.api.swaption.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated European swaption template. Demo terms and demo volatility levels, "
        + "not live market data; attach a session OIS curve before analyzing.")
public record SwaptionPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        String volMode,
        String volatilityType,
        EuropeanSwaptionRequest request
) {
}
