package jquant.service.api.sofracapfloor.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Curated USD SOFR compounded Cap/Floor template. The demo flat vol and implicit "
        + "ATM +/- 100 bp strike are not live market data; the request omits the USD curve and the caller "
        + "must attach the USD SOFR session curve before analyzing.")
public record SofrCapFloorPreset(
        String id,
        String name,
        String description,
        String currency,
        String overnightIndex,
        double demoFlatVol,
        SofrCapFloorRequest request
) {
}
