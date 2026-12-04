package jquant.service.api.equitytrs.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated equity total-return swap template. Demo spot and dividend levels, not live "
        + "market data; attach a session OIS curve before analyzing.")
public record EquityTrsPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        EquityTrsRequest request
) {
}
