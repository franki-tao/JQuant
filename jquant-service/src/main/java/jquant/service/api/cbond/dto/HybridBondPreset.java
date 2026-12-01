package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated workbench template for the convertible & callable lab")
public record HybridBondPreset<T>(
        String id,
        String name,
        String description,
        T request
) {
}
