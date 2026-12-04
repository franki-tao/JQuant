package jquant.service.api.swap.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated OIS or single-curve IRS template aligned with the yield-curve booth")
public record SwapPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        String productType,
        SwapAnalyzeRequest request
) {
}
