package jquant.service.api.bond.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.risk.Ir01Bucket;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Full valuation, risk analytics, cash-flow schedule, and price-yield curve for a fixed-rate bond")
public record FixedRateBondResponse(
        LocalDate evaluationDate,
        LocalDate settlementDate,
        LocalDate maturityDate,
        double faceAmount,
        double cleanPrice,
        double dirtyPrice,
        double accruedAmount,
        double settlementValue,
        double npv,
        double yieldToMaturity,
        double macaulayDuration,
        double modifiedDuration,
        double convexity,
        double basisPointValue,
        double yieldValueBasisPoint,
        double zSpreadBps,
        QuoteBumpSummary quoteBump,
        List<CashFlowRow> cashFlows,
        List<PriceYieldPoint> priceYieldCurve,
        double elapsedMs,
        @Schema(description = "Discounting mode used: FLAT or OIS_CURVE", example = "OIS_CURVE")
        String discountMode,
        @Schema(description = "Bootstrapped OIS curve provenance; null in FLAT mode")
        DiscountCurveSummary discountCurve,
        @Schema(description = "Z-spread in bp that reprices the bond at par (clean 100) on the discount curve")
        double parZSpreadBps,
        @Schema(description = "Observed clean price echoed back when supplied by the request")
        Double marketCleanPrice,
        @Schema(description = "Z-spread in bp at marketCleanPrice; null unless marketCleanPrice was supplied")
        Double marketZSpreadBps,
        @Schema(description = "Human-readable description of the quote-bump risk method")
        String dv01Method,
        @Schema(description = "Parallel IR01: settlementValue(+1bp continuous zero spread via ZeroSpreadedTermStructure) minus base settlementValue; distinct from quoteBump central DV01")
        double ir01,
        @Schema(description = "Key-rate IR01 buckets (12 tenors) on the OIS discount curve; null in FLAT mode")
        List<Ir01Bucket> bucketedIr01
) {
    @Schema(description = "Bootstrapped OIS curve provenance and cache status")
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

    @Schema(description = "Central +1bp / -1bp quote bump-and-revalue result on settlementValue()")
    public record QuoteBumpSummary(
            double bumpBps,
            double baseSettlementValue,
            double upSettlementValue,
            double downSettlementValue,
            double centralPvChange,
            double upDelta,
            double downDelta
    ) {
    }

    @Schema(description = "Single cash-flow row in the bond schedule")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            String type,
            double amount,
            double discountFactor,
            double presentValue
    ) {
    }

    @Schema(description = "Clean and dirty price at a given flat yield level")
    public record PriceYieldPoint(
            double yieldPct,
            double cleanPrice,
            double dirtyPrice
    ) {
    }
}
