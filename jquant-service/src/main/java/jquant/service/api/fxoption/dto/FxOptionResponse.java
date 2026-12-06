package jquant.service.api.fxoption.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

@Schema(description = "USD/EUR European FX option pricing result (Garman–Kohlhagen). Spot, strike "
        + "and fair forward are USD per EUR. Ticket NPV is in USD. Analytic Greeks are scaled by "
        + "sideSign × eurNotional unless labelled unit*. Vega is per 1.00 absolute vol. fxDeltaUsd "
        + "is a +1% relative spot bump; IR01 USD/EUR are +1bp continuous zero bumps.")
public record FxOptionResponse(
        LocalDate evaluationDate,
        String optionType,
        String side,
        String sideLabel,
        double eurNotional,
        @Schema(description = "Implied USD notional ≈ eurNotional × fxSpot (read-only).")
        double impliedUsdNotional,
        LocalDate spotDate,
        LocalDate expiryDate,
        LocalDate deliveryDate,
        String tenor,
        double fxSpot,
        double strike,
        double volatility,
        String fxQuoteConvention,
        @Schema(description = "Cash-and-carry fair forward to delivery: fxSpot × DF_EUR(delivery) / "
                + "DF_USD(delivery).")
        double fairForward,
        @Schema(description = "Forward moneyness: fairForward / strike.")
        double moneyness,
        @Schema(description = "Ticket NPV in USD = sideSign × eurNotional × unitPremiumUsd.")
        double npvUsd,
        @Schema(description = "Unit premium: engine NPV per 1 EUR notional (USD).")
        double unitPremiumUsd,
        @Schema(description = "Scaled analytic spot delta (USD per 1.00 spot).")
        double delta,
        @Schema(description = "Unscaled analytic spot delta (per 1 EUR).")
        double unitDelta,
        double gamma,
        @Schema(description = "Scaled analytic vega per 1.00 absolute vol.")
        double vega,
        double theta,
        @Schema(description = "Scaled analytic domestic (USD) rho.")
        double rhoUsd,
        @Schema(description = "Scaled analytic foreign (EUR) dividendRho.")
        double rhoEur,
        @Schema(description = "Desk FX delta: ticket NPV(spot × 1.01) − base, USD per +1% spot.")
        double fxDeltaUsd,
        @Schema(description = "Parallel IR01 on the USD SOFR curve, per +1bp.")
        double ir01Usd,
        @Schema(description = "Parallel IR01 on the EUR ESTR curve, per +1bp.")
        double ir01Eur,
        @Schema(description = "Exact engine label: GarmanKohlhagen.")
        String engine,
        CurveProvenance usdCurve,
        CurveProvenance eurCurve,
        FxProvenance fx,
        double elapsedMs,
        String disclaimer
) {

    @Schema(description = "OIS curve provenance request-locally resolved on the pricing worker.")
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

    @Schema(description = "Request-local FX quote provenance. Pair USD/EUR, quote = USD per EUR; "
            + "spot date T+2; delivery = spot + tenor; expiry = two business days before delivery.")
    public record FxProvenance(
            String pair,
            String quote,
            double spot,
            String quoteConvention,
            LocalDate spotDate,
            LocalDate expiryDate,
            LocalDate deliveryDate) {
    }
}
