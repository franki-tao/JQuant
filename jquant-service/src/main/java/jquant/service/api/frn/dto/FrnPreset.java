package jquant.service.api.frn.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated USD SOFR FRN template. Demo spreads and embedded curve "
        + "pillars are illustrative; attach the USD SOFR session curve before analyzing "
        + "on the workbench. Preset payloads embed a demo curve for API/Swagger clients only.")
public record FrnPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        FrnRequest request
) {
}
