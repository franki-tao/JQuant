package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Official-style convertible and callable bond templates for the workbench")
public record HybridBondPresets(
        List<HybridBondPreset<ConvertibleAnalyzeRequest>> convertibles,
        List<HybridBondPreset<CallableAnalyzeRequest>> callables
) {
}
