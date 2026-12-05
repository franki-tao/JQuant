package jquant.service.api.fxforward.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Outright USD/EUR FX forward pricing result and provenance. Spot, contracted "
        + "forward and fair forward are USD per EUR. NPV is reported in both USD (book) and EUR "
        + "(source-currency engine value).")
public record FxForwardResponse(
        LocalDate evaluationDate,
        String side,
        String sideLabel,
        double usdNotional,
        double eurNotional,
        LocalDate spotDate,
        LocalDate valueDate,
        String tenor,
        double fxSpot,
        String fxQuoteConvention,
        double contractedForward,
        double fairForward,
        @Schema(description = "(fairForward - fxSpot) * 10,000, in signed EURUSD pips.")
        double forwardPoints,
        String usdCurrency,
        String eurCurrency,

        @Schema(description = "Book NPV in USD from official npvTargetCurrency().")
        double npvUsd,
        @Schema(description = "Source-currency NPV in EUR from official npvSourceCurrency().")
        double npvEur,
        @Schema(description = "Human engine label: Discounting.")
        String engine,

        CurveProvenance usdCurve,
        CurveProvenance eurCurve,
        FxProvenance fx,
        List<DeliveryRow> deliveries,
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
            + "USD per EUR; the spot date is T+2 on the joint US SOFR / TARGET calendar.")
    public record FxProvenance(
            String sourceCurrency,
            String targetCurrency,
            String quote,
            double spot,
            String quoteConvention,
            LocalDate spotDate,
            LocalDate valueDate) {
    }

    @Schema(description = "One of the two delivery legs at the value date. Notional and present "
            + "values are positive magnitudes; direction is PAY or RECEIVE.")
    public record DeliveryRow(
            int index,
            String currency,
            String direction,
            double notional,
            LocalDate valueDate,
            double discountFactor,
            double presentValue,
            double presentValueUsd) {
    }
}
