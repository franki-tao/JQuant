package jquant.service.api.ndf.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated USD/CNY NDF template. Demo spot and NDF outrights are not live "
        + "market data; attach the USD SOFR session curve before analyzing on the workbench.")
public record NdfPreset(
        String id,
        String name,
        String description,
        String usdCurrency,
        String usdOvernightIndex,
        NdfRequest request
) {
}
