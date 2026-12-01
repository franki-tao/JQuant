package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Convertible-bond value at the requested spot, plus a three-line profile "
        + "over a stock-price grid. Prices are settlement values per 100 face, matching "
        + "ConvertibleBond.NPV() and the vanilla bond floor's settlementValue().")
public record ConvertibleAnalyzeResponse(
        LocalDate evaluationDate,
        LocalDate settlementDate,
        LocalDate maturityDate,
        double spot,
        double conversionRatio,
        double conversionParity,
        String conversionParityConvention,
        double convertibleNpv,
        double convertibleCleanPrice,
        double bondFloor,
        double bondFloorCleanPrice,
        double premiumOverParity,
        double premiumOverFloor,
        String engine,
        String treeType,
        String exerciseStyle,
        int timeSteps,
        List<SpotPoint> profile,
        double elapsedMs
) {
    @Schema(description = "One sample of the classic convertible three-line chart")
    public record SpotPoint(
            double spot,
            double convertiblePrice,
            double bondFloor,
            double conversionParity
    ) {
    }
}
