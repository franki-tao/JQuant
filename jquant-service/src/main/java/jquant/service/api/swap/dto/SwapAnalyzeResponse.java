package jquant.service.api.swap.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "OIS or single-curve vanilla IRS pricing: NPV, fair rate, DV01, and cashflows")
public record SwapAnalyzeResponse(
        LocalDate evaluationDate,
        LocalDate referenceDate,
        LocalDate startDate,
        LocalDate maturityDate,
        String productType,
        String currency,
        String overnightIndex,
        String floatingIndex,
        String curveAssumption,
        String interpolation,
        String side,
        double notional,
        double fixedRate,
        double fairRate,
        double npv,
        double fixedLegNpv,
        double floatingLegNpv,
        double pv01,
        double dv01,
        double dv01BumpBps,
        String dv01Method,
        String fixedFrequency,
        String floatingFrequency,
        String fixedDayCounter,
        String calendar,
        String businessDayConvention,
        int settlementDays,
        List<CashFlowRow> cashFlows,
        double elapsedMs
) {
    @Schema(description = "A remaining swap cash flow")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            String type,
            Double rate,
            double amount,
            double discountFactor,
            double presentValue
    ) {
    }
}
