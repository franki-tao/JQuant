package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Callable-bond model price, official OAS / effective duration / effective "
        + "convexity, and a callable vs option-free clean-price profile over a flat-yield grid.")
public record CallableAnalyzeResponse(
        LocalDate evaluationDate,
        LocalDate settlementDate,
        LocalDate maturityDate,
        double modelCleanPrice,
        double modelDirtyPrice,
        double accruedAmount,
        double optionFreeCleanPrice,
        double optionValue,
        double marketCleanPrice,
        double oas,
        double oasBps,
        double effectiveDuration,
        double effectiveConvexity,
        double durationBump,
        double hullWhiteMeanReversion,
        double hullWhiteVolatility,
        double discountRate,
        Double callPriceLevel,
        String engine,
        String shortRateModel,
        String oasCompounding,
        String oasFrequency,
        int timeSteps,
        List<YieldPoint> yieldProfile,
        double elapsedMs
) {
    @Schema(description = "Callable vs option-free clean prices at one flat yield")
    public record YieldPoint(
            double yield,
            double callableCleanPrice,
            double optionFreeCleanPrice
    ) {
    }
}
