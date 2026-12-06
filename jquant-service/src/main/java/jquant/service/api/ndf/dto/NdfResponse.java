package jquant.service.api.ndf.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "USD/CNY non-deliverable forward pricing result. Settlement is cash in USD; "
        + "spot and NDF marks are CNY per USD. Engine label is exactly \"Cash Settlement\". "
        + "China holiday tables in the library currently end in 2025.")
public record NdfResponse(
        LocalDate evaluationDate,
        String pair,
        String settlementCurrency,
        String quoteConvention,
        String side,
        String sideLabel,
        double usdNotional,
        String tenor,
        LocalDate spotDate,
        LocalDate fixingDate,
        LocalDate valueDate,
        int fixingLagDays,
        double fxSpot,
        double contractedNdf,
        double marketNdf,
        @Schema(description = "(contractedNdf - fxSpot) * 10,000, dimensionless pip count.")
        double contractedPoints,
        @Schema(description = "(marketNdf - fxSpot) * 10,000, dimensionless pip count.")
        double marketPoints,
        @Schema(description = "Discounted USD cash settlement NPV.")
        double npvUsd,
        @Schema(description = "Undiscounted USD settlement amount at the value date.")
        double undiscountedSettlementUsd,
        @Schema(description = "USD discount factor to the value / settlement date.")
        double usdDiscountFactor,
        @Schema(description = "Exact engine label: Cash Settlement.")
        String engine,
        CurveProvenance usdCurve,
        List<SettlementRow> settlements,
        double elapsedMs,
        @Schema(description = "FX delta: npvUsd(marketNdf × 1.01) minus base npvUsd")
        double fxDeltaUsd,
        @Schema(description = "Parallel USD IR01: npvUsd(curve + 1bp) minus base npvUsd")
        double ir01
) {

    @Schema(description = "OIS curve provenance request-locally rebuilt on the pricing worker.")
    public record CurveProvenance(
            String currency,
            String overnightIndex,
            String interpolation,
            String interpolatorTrait,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            LocalDate curveEnd,
            int settlementDays,
            String curveDayCounter,
            boolean curveReused) {
    }

    @Schema(description = "One cash-settlement row: fixing, value date, marks and USD amount.")
    public record SettlementRow(
            int index,
            LocalDate fixingDate,
            LocalDate valueDate,
            double contractedNdf,
            double marketNdf,
            double settlementAmountUsd) {
    }
}
