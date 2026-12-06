package jquant.service.api.ois.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jquant.service.api.risk.Ir01Bucket;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Overnight-indexed swap pricing result on a session OIS curve. "
        + "Engine label is exactly \"Discounting\".")
public record OisResponse(
        LocalDate evaluationDate,
        String currency,
        String overnightIndex,
        String side,
        String sideLabel,
        double notional,
        String tenor,
        LocalDate startDate,
        LocalDate maturityDate,
        double fixedRate,
        double fairRate,
        double npv,
        double fixedLegNpv,
        double floatingLegNpv,
        @Schema(description = "Exact engine label: Discounting.")
        String engine,
        CurveProvenance curve,
        String fixedFrequency,
        String floatingFrequency,
        String fixedDayCounter,
        String calendar,
        String businessDayConvention,
        List<CashFlowRow> cashFlows,
        String disclaimer,
        double elapsedMs,
        @Schema(description = "Parallel IR01: NPV(+1bp continuous zero spread) minus base NPV; "
                + "fixed rate frozen at the priced coupon")
        double ir01,
        @Schema(description = "Key-rate IR01 buckets (12 tenors)")
        List<Ir01Bucket> bucketedIr01
) {

    @Schema(description = "Session OIS curve provenance request-locally rebuilt on the pricing worker.")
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

    @Schema(description = "A remaining OIS cash flow (FIXED or OVERNIGHT), signed for the ticket side.")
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
