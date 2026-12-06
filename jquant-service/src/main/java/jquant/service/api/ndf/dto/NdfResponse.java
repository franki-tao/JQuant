package jquant.service.api.ndf.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Cash-settled USD NDF pricing result. Settlement is cash in USD; spot "
        + "and NDF marks are quote currency per USD for the selected pair. Engine label is "
        + "exactly \"Cash Settlement\". Per-pair holiday caveats may apply.")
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
        @Schema(description = "(contractedNdf - fxSpot) * pipScale, dimensionless pip count.")
        double contractedPoints,
        @Schema(description = "(marketNdf - fxSpot) * pipScale, dimensionless pip count.")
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
        double ir01,
        @Schema(description = "Pair pip scale used for points display "
                + "(CNY/BRL 10000, TWD 1000, KRW 100).")
        double pipScale,
        @Schema(description = "Human joint-calendar label, e.g. US SOFR + China IB.")
        String calendarName,
        @Schema(description = "Optional holiday-table caveat; empty when none applies.")
        String holidayCaveat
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
