package jquant.service.api.cds.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Single-name CDS valuation: ticket echo, price, premium/default legs, par-spread CS01, "
        + "risky PV01, both curve provenance blocks, and premium cash flows")
public record CdsSingleNameResponse(
        LocalDate evaluationDate,
        @Schema(description = "BUY_PROTECTION or SELL_PROTECTION", example = "BUY_PROTECTION")
        String side,
        double notional,
        String tenor,
        LocalDate maturityDate,
        double runningCoupon,
        @Schema(description = "Effective upfront rate (0 in PAR_SPREAD quote mode)")
        double upfront,
        String quoteConvention,
        double recoveryRate,
        @Schema(description = "ISDA or Mid-point", example = "ISDA")
        String engine,
        String dateGenerationRule,

        double npv,
        double fairSpread,
        double fairUpfront,
        @Schema(description = "Premium (coupon) leg NPV, signed by the protection side")
        double couponLegNpv,
        @Schema(description = "Protection (default) leg NPV, signed by the protection side")
        double defaultLegNpv,
        double upfrontNpv,
        double accrualRebateNpv,
        @Schema(description = "Risky PV01 from the official couponLegBPS, signed by the protection side")
        double riskyPv01,
        @Schema(description = "1 bp parallel par-spread CS01; null in FLAT_HAZARD mode", example = "-1234.5")
        Double cs01,
        @Schema(description = "Conventional spread at the ticket recovery; null when it cannot be solved",
                example = "0.0091")
        Double conventionalSpread,

        DiscountCurveSummary discountCurve,
        CreditCurveSummary creditCurve,
        List<PillarRow> pillars,
        List<HazardNode> hazardNodes,
        List<CashFlowRow> cashFlows,
        double elapsedMs
) {
    @Schema(description = "Bootstrapped OIS discount curve provenance and cache status")
    public record DiscountCurveSummary(
            String currency,
            String overnightIndex,
            String interpolation,
            String interpolatorTrait,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            LocalDate curveEnd,
            int settlementDays,
            String curveDayCounter,
            boolean curveReused
    ) {
    }

    @Schema(description = "Credit curve provenance and cache status")
    public record CreditCurveSummary(
            String creditMode,
            String currency,
            double recoveryRate,
            @Schema(description = "Hazard-rate interpolation / trait", example = "BACKWARD_FLAT")
            String interpolation,
            String dayCounter,
            LocalDate evaluationDate,
            LocalDate referenceDate,
            @Schema(description = "Last credit-curve node; null for an unbounded flat hazard")
            LocalDate curveEnd,
            int pillarCount,
            @Schema(description = "Flat hazard rate when creditMode is FLAT_HAZARD; otherwise null")
            Double flatHazardRate,
            boolean creditCurveReused
    ) {
    }

    @Schema(description = "Echoed par-spread pillar")
    public record PillarRow(
            String tenor,
            double parSpread
    ) {
    }

    @Schema(description = "Rebuilt hazard-rate curve node")
    public record HazardNode(
            LocalDate date,
            double hazardRate
    ) {
    }

    @Schema(description = "Premium, upfront or accrual-rebate payment")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            @Schema(description = "PREMIUM, UPFRONT or ACCRUAL_REBATE")
            String type,
            double amount,
            double discountFactor,
            @Schema(description = "Survival probability to the payment date (1.0 for non-contingent flows)")
            double survivalProbability,
            double presentValue
    ) {
    }
}
