package jquant.service.api.ndf.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated USD NDF template for one supported pair. Demo spot and NDF "
        + "outrights are illustrative and not a live fix; attach the USD SOFR session curve "
        + "before analyzing on the workbench.")
public record NdfPreset(
        String id,
        String name,
        String description,
        String usdCurrency,
        String usdOvernightIndex,
        NdfRequest request
) {
}
