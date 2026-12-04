package jquant.service.api.cds.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated single-name CDS template. Demo spread levels and demo terms, not live market "
        + "data; attach a session OIS curve before analyzing.")
public record CdsPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        String creditMode,
        CdsSingleNameRequest request
) {
}
