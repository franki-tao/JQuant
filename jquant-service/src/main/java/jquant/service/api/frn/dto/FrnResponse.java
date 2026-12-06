package jquant.service.api.frn.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.risk.Ir01Bucket;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "USD SOFR compounded FRN pricing result on the session OIS curve. "
        + "Engine label is exactly \"Discounting\". NPV is the dirty settlement value "
        + "(money amount). Fair spread is the margin that makes settlement ≈ face.")
public record FrnResponse(
        LocalDate evaluationDate,
        String currency,
        String overnightIndex,
        LocalDate issueDate,
        LocalDate maturityDate,
        String tenor,
        double faceAmount,
        @Schema(description = "Applied coupon spread / margin (decimal).")
        double spread,
        @Schema(description = "Fair spread that makes dirty settlement ≈ face.")
        double fairSpread,
        @Schema(description = "Dirty settlement value in currency units (money NPV).")
        double npv,
        double cleanPrice,
        double dirtyPrice,
        double accruedAmount,
        @Schema(description = "Exact engine label: Discounting.")
        String engine,
        String paymentFrequency,
        String dayCounter,
        String calendar,
        String businessDayConvention,
        int paymentLag,
        int lookbackDays,
        int lockoutDays,
        boolean observationShift,
        String averagingMethod,
        boolean telescopicValueDates,
        CurveProvenance curve,
        List<CashFlowRow> cashFlows,
        String disclaimer,
        double elapsedMs,
        @Schema(description = "Parallel IR01: settlementValue(+1bp continuous zero spread) "
                + "minus base; spread / gearing / schedule frozen.")
        double ir01,
        @Schema(description = "Key-rate IR01 buckets (12 tenors).")
        List<Ir01Bucket> bucketedIr01
) {

    @Schema(description = "Session OIS curve provenance rebuilt on the pricing worker.")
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

    @Schema(description = "Remaining FRN cash flow (OVERNIGHT coupon or REDEMPTION).")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            String type,
            Double rate,
            double amount,
            double discountFactor,
            double presentValue) {
    }
}
