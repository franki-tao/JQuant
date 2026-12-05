package jquant.service.api.xccy.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Constant-notional USD/EUR overnight basis swap pricing result and provenance. "
        + "NPV and USD leg values are in USD; in-currency leg values are in the leg currency.")
public record XccyResponse(
        LocalDate evaluationDate,
        String side,
        double domesticNotional,
        double foreignNotional,
        LocalDate startDate,
        LocalDate endDate,
        String tenor,
        double foreignSpread,
        double domesticSpread,
        double gearing,
        double fxSpot,
        String fxQuoteConvention,
        String domesticCurrency,
        String foreignCurrency,
        String domesticIndex,
        String foreignIndex,

        double npv,
        double payLegNpvUsd,
        double receiveLegNpvUsd,
        double payLegNpvInCcy,
        double receiveLegNpvInCcy,
        double fairForeignSpread,
        double fairDomesticSpread,
        String engine,

        CurveProvenance domesticCurve,
        CurveProvenance foreignCurve,
        List<CashFlowRow> payLegCashFlows,
        List<CashFlowRow> receiveLegCashFlows,
        double elapsedMs
) {

    @Schema(description = "OIS curve provenance rebuilt request-locally on the pricing worker. fxSpot and "
            + "fxQuoteConvention are repeated here so each leg's provenance is self-contained.")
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
            boolean curveReused,
            double fxSpot,
            String fxQuoteConvention) {
    }

    @Schema(description = "One cash-flow row. NOTIONAL_EXCHANGE identifies the initial and final principal "
            + "exchanges; INTEREST identifies a compounded overnight coupon. Amounts are raw leg amounts, so "
            + "a notional paid on the pay leg is negative. presentValue is in the row currency and "
            + "presentValueUsd converts the foreign leg at fxSpot.")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            String type,
            String currency,
            double amount,
            double discountFactor,
            double presentValue,
            double presentValueUsd) {
    }
}
