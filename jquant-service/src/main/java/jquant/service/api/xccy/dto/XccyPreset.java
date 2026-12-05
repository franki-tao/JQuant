package jquant.service.api.xccy.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated constant-notional USD/EUR overnight basis swap template. Demo FX and basis "
        + "levels, not live market data; attach the USD SOFR session curve before analyzing.")
public record XccyPreset(
        String id,
        String name,
        String description,
        String domesticCurrency,
        String domesticOvernightIndex,
        String foreignCurrency,
        String foreignOvernightIndex,
        XccyRequest request
) {
}
