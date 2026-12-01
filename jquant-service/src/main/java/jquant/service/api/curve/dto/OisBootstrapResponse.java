package jquant.service.api.curve.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Bootstrapped OIS yield curve: pillars, dense samples, and interpolation metadata")
public record OisBootstrapResponse(
        LocalDate evaluationDate,
        LocalDate referenceDate,
        String currency,
        String overnightIndex,
        String interpolation,
        String interpolatorTrait,
        String curveDayCounter,
        String zeroRateCompounding,
        String zeroRateDayCounter,
        String forwardTenor,
        String forwardCompounding,
        String forwardDayCounter,
        int settlementDays,
        double maxAbsQuoteError,
        List<PillarPoint> pillars,
        List<CurveSample> samples,
        double elapsedMs
) {
    @Schema(description = "Market quote versus implied reprice at a helper pillar")
    public record PillarPoint(
            String tenor,
            LocalDate pillarDate,
            double yearFraction,
            double marketRate,
            double impliedRate,
            double quoteError,
            double zeroRate,
            double forwardRate,
            double discountFactor
    ) {
    }

    @Schema(description = "Dense curve sample used for plotting zero, forward, and discount factor")
    public record CurveSample(
            LocalDate date,
            double yearFraction,
            double zeroRate,
            double forwardRate,
            double discountFactor
    ) {
    }
}
