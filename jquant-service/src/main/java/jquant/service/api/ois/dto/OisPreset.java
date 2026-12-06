package jquant.service.api.ois.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated OIS template. Demo rates are illustrative; attach the matching "
        + "session curve before analyzing on the workbench. Preset payloads embed a demo curve "
        + "for API/Swagger clients only.")
public record OisPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        OisRequest request
) {
}
