package jquant.service.api.curve.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated OIS market-quote template for the yield-curve workbench")
public record OisCurvePreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        OisBootstrapRequest request
) {
}
