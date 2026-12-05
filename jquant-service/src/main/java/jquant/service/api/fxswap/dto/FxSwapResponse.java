package jquant.service.api.fxswap.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "USD/EUR FX swap pricing result and provenance. Spot, near/far outrights and "
        + "swap points are USD per EUR. NPV is reported in both USD (book) and EUR (source-currency "
        + "engine value), with the near and far leg contributions shown separately. The engine label "
        + "is 'Discounting x 2' because the ticket is two official FxForward instruments.")
public record FxSwapResponse(
        LocalDate evaluationDate,
        String side,
        String sideLabel,
        double eurNotional,
        @Schema(description = "Near USD notional = EUR notional x near outright.")
        double nearUsdNotional,
        @Schema(description = "Far USD notional = EUR notional x far outright.")
        double farUsdNotional,
        LocalDate spotDate,
        LocalDate nearDate,
        LocalDate farDate,
        String farTenor,
        double fxSpot,
        String fxQuoteConvention,
        double contractedNearOutright,
        double contractedFarOutright,
        @Schema(description = "(contractedFarOutright - contractedNearOutright) * 10,000, in signed "
                + "EURUSD pips.")
        double contractedSwapPoints,
        double fairNearOutright,
        double fairFarOutright,
        @Schema(description = "(fairFarOutright - fairNearOutright) * 10,000, in signed EURUSD pips.")
        double fairSwapPoints,
        String usdCurrency,
        String eurCurrency,

        @Schema(description = "Book NPV in USD: the sum of both legs' official npvTargetCurrency().")
        double npvUsd,
        @Schema(description = "Source-currency NPV in EUR: the sum of both legs' official "
                + "npvSourceCurrency().")
        double npvEur,
        double nearPvUsd,
        double farPvUsd,
        double nearPvEur,
        double farPvEur,
        @Schema(description = "Human engine label: Discounting x 2 (two official FxForwards).")
        String engine,

        CurveProvenance usdCurve,
        CurveProvenance eurCurve,
        FxProvenance fx,
        List<DeliveryRow> deliveries,
        String disclaimer,
        double elapsedMs,
        @Schema(description = "FX delta: npvUsd(spot × 1.01) minus base npvUsd, USD per +1% relative spot")
        double fxDeltaUsd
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

    @Schema(description = "Request-local FX quote provenance. Source = EUR, target = USD, quote = "
            + "USD per EUR; spot is T+2 on the joint US SOFR / TARGET calendar and near = spot.")
    public record FxProvenance(
            String sourceCurrency,
            String targetCurrency,
            String quote,
            double spot,
            String quoteConvention,
            LocalDate spotDate,
            LocalDate nearDate,
            LocalDate farDate) {
    }

    @Schema(description = "One delivery leg. Notional and present values are positive magnitudes; "
            + "leg is NEAR or FAR and direction is PAY or RECEIVE.")
    public record DeliveryRow(
            int index,
            String leg,
            String currency,
            String direction,
            double notional,
            LocalDate valueDate,
            double discountFactor,
            double presentValue,
            double presentValueUsd) {
    }
}
