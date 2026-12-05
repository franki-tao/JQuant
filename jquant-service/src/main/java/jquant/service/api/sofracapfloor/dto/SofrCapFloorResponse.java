package jquant.service.api.sofracapfloor.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.risk.Ir01Bucket;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "USD SOFR compounded Cap/Floor result and provenance. The engine is the official "
        + "Black compounding overnight pricer, which is labelled highly experimental and ad-hoc. The "
        + "product is a compounded SOFR Cap/Floor, not a classic Ibor CapFloor.")
public record SofrCapFloorResponse(
        LocalDate evaluationDate,
        String type,
        String side,
        double notional,
        String tenor,
        LocalDate startDate,
        LocalDate endDate,
        @Schema(description = "ATM rate computed with CashFlows.atmRate on the uncapped overnight leg.")
        double atmRate,
        @Schema(description = "Absolute strike actually used by the naked optionlet coupons.")
        double strike,
        @Schema(description = "EXPLICIT, ATM_PLUS_100BP, or ATM_MINUS_100BP.")
        String strikeSource,
        double flatVol,
        @Schema(description = "Exact engine label: Black compounding overnight (experimental).")
        String engine,
        @Schema(description = "NPV in USD from CashFlows.npv on the naked optionlet leg. Sell flips the sign.")
        double npvUsd,
        @Schema(description = "npvUsd / notional * 10,000.")
        double premiumBp,
        String conventions,
        CurveProvenance usdCurve,
        VolatilityProvenance volatility,
        List<OptionletCashFlowRow> cashFlows,
        String disclaimer,
        double elapsedMs,
        @Schema(description = "Parallel IR01 on the signed headline NPV: signedNpv(+1bp continuous zero spread) minus base; Sell flips with NPV")
        double ir01,
        @Schema(description = "Key-rate IR01 buckets (12 tenors) on signed NPV")
        List<Ir01Bucket> bucketedIr01
) {

    @Schema(description = "Request-local session USD SOFR curve provenance.")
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

    @Schema(description = "Request-local flat Black optionlet volatility provenance.")
    public record VolatilityProvenance(
            double flatVol,
            String model,
            String volatilityType,
            double displacement,
            boolean live,
            String note) {
    }

    @Schema(description = "One naked optionlet coupon. Present values are from the Buy perspective; "
            + "the Sell side flips only the headline NPV and premium bp.")
    public record OptionletCashFlowRow(
            int index,
            LocalDate paymentDate,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            LocalDate fixingDate,
            double rate,
            double discountFactor,
            double presentValue) {
    }
}
