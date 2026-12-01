package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDate;

@Schema(description = "Request payload for the convertible-bond three-line profile "
        + "(theoretical price, bond floor, conversion parity) over a grid of underlying spots. "
        + "Rates are decimals (0.15 = 15%). The library forces convertible notional to 100.")
public record ConvertibleAnalyzeRequest(
        @Schema(description = "Valuation date (YYYY-MM-DD)", example = "2026-12-01")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Bond issue date", example = "2026-12-03")
        @NotNull LocalDate issueDate,

        @Schema(description = "Bond maturity date", example = "2036-12-03")
        @NotNull LocalDate maturityDate,

        @Schema(description = "Current underlying stock price", example = "50.0")
        @Positive double spot,

        @Schema(description = "Conversion ratio: shares per 100 face", example = "2.0")
        @Positive double conversionRatio,

        @Schema(description = "Fixed coupon rate as a decimal (e.g. 0.05 = 5%)", example = "0.05")
        @PositiveOrZero double couponRate,

        @Schema(description = "Flat risk-free rate as a continuously compounded decimal", example = "0.05")
        double riskFreeRate,

        @Schema(description = "Flat continuous dividend yield as a decimal", example = "0.02")
        @PositiveOrZero double dividendYield,

        @Schema(description = "Flat Black volatility as a decimal (e.g. 0.15 = 15%)", example = "0.15")
        @Positive double volatility,

        @Schema(description = "Credit spread as a decimal, added to the risk-free curve for the bond floor "
                + "and to the Tsiveriotis-Fernandes tree", example = "0.005")
        @PositiveOrZero double creditSpread,

        @Schema(description = "Settlement delay in business days. Defaults to 3.", example = "3")
        @PositiveOrZero Integer settlementDays,

        @Schema(description = "Redemption value per 100 face. Defaults to 100.", example = "100.0")
        @Positive Double redemption,

        @Schema(description = "Coupon frequency: ANNUAL, SEMIANNUAL, QUARTERLY, MONTHLY", example = "ANNUAL")
        String frequency,

        @Schema(description = "Accrual / curve day count, e.g. ACT_360", example = "ACT_360")
        String dayCounter,

        @Schema(description = "Holiday calendar, e.g. TARGET", example = "TARGET")
        String calendar,

        @Schema(description = "Conversion exercise style: AMERICAN or EUROPEAN. Defaults to AMERICAN.",
                example = "AMERICAN")
        String exerciseStyle,

        @Schema(description = "Binomial tree: COX_ROSS_RUBINSTEIN (default), JARROW_RUDD, TRIGEORGIS, "
                + "TIAN, ADDITIVE_EQP, LEISEN_REIMER, JOSHI",
                example = "COX_ROSS_RUBINSTEIN")
        String treeType,

        @Schema(description = "Binomial time steps. Defaults to 121.", example = "121")
        @Positive Integer timeSteps,

        @Schema(description = "Number of underlying spots in the profile. Defaults to 25.", example = "25")
        @Positive Integer spotPoints,

        @Schema(description = "Lowest stock price in the profile. Defaults to 20% of spot.")
        @Positive Double spotMin,

        @Schema(description = "Highest stock price in the profile. Defaults to 240% of spot.")
        @Positive Double spotMax
) {
}
