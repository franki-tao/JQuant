package jquant.service.api.equitytrs.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Equity total-return swap pricing result and provenance.")
public record EquityTrsResponse(
        LocalDate evaluationDate,
        String side,
        double notional,
        LocalDate startDate,
        LocalDate endDate,
        String tenor,
        double margin,
        double gearing,
        String equityPaymentFrequency,
        String fundingDayCounter,
        String fundingIndex,
        String paymentConvention,
        int paymentDelay,
        String equityName,
        String equityCalendar,
        String equityCurrency,
        double spot,
        double dividendYield,
        String dividendDayCounter,

        double npv,
        double equityLegNpv,
        double interestRateLegNpv,
        double fairMargin,
        double equityStartLevel,
        double equityEndLevel,
        String startLevelSource,
        String endLevelSource,
        Double impliedEquityReturn,
        String engine,

        OisCurveSummary discountCurve,
        EquityProvenance equity,
        List<CashFlowRow> equityCashFlows,
        List<CashFlowRow> fundingCashFlows,
        double elapsedMs
) {

    @Schema(description = "Session OIS curve provenance used for discounting, funding and the equity "
            + "interest / repo curve.")
    public record OisCurveSummary(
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

    @Schema(description = "Equity and dividend inputs rebuilt request-locally on the pricing worker.")
    public record EquityProvenance(
            String indexName,
            String calendar,
            String currency,
            LocalDate evaluationDate,
            double spot,
            double dividendYield,
            String dividendDayCounter,
            String dividendCompounding) {
    }

    @Schema(description = "One cash-flow row. Equity rows carry the period start/end levels; funding rows "
            + "leave those fields null. Amounts and present values are unsigned leg amounts.")
    public record CashFlowRow(
            int index,
            LocalDate paymentDate,
            String type,
            double amount,
            double discountFactor,
            double presentValue,
            LocalDate periodStart,
            LocalDate periodEnd,
            Double startLevel,
            Double endLevel) {
    }
}
