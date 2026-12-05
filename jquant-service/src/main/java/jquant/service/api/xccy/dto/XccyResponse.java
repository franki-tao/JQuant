package jquant.service.api.xccy.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.risk.Ir01Bucket;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "USD/EUR overnight basis swap pricing result and provenance. The constant-notional "
        + "and mark-to-market modes share the same NPV and fair-spread fields; the mark-to-market mode "
        + "adds the USD resettable-leg description and projected FX resets. NPV and USD leg values are in "
        + "USD; in-currency leg values are in the leg currency.")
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
        String mode,
        String resettableLeg,
        Integer fxResetFixingDays,
        List<FxResetRow> fxResets,

        CurveProvenance domesticCurve,
        CurveProvenance foreignCurve,
        List<CashFlowRow> payLegCashFlows,
        List<CashFlowRow> receiveLegCashFlows,
        double elapsedMs,
        @Schema(description = "USD IR01: NPV(+1bp continuous zero on USD SOFR) minus base NPV, USD per +1bp")
        double usdIr01,
        @Schema(description = "EUR IR01: NPV(+1bp continuous zero on EUR ESTR) minus base NPV, USD per +1bp")
        double eurIr01,
        @Schema(description = "FX delta: NPV_USD(spot × 1.01) minus base NPV, USD per +1% relative spot")
        double fxDeltaUsd,
        @Schema(description = "USD SOFR key-rate IR01 buckets (12 tenors)")
        List<Ir01Bucket> usdBucketedIr01,
        @Schema(description = "EUR ESTR key-rate IR01 buckets (12 tenors)")
        List<Ir01Bucket> eurBucketedIr01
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

    @Schema(description = "One projected FX reset on the USD resettable leg. resetDate is the FX fixing "
            + "date, valueDate the reset value date, fxRate is USD per EUR and notionalUsd is the reset USD "
            + "notional. Empty in constant-notional mode.")
    public record FxResetRow(
            int index,
            LocalDate resetDate,
            LocalDate valueDate,
            double fxRate,
            double notionalUsd) {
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
