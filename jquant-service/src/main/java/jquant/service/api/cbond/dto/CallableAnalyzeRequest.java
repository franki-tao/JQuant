package jquant.service.api.cbond.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDate;
import java.util.List;

@Schema(description = "Request payload for a callable/puttable fixed-rate bond: OAS, effective "
        + "duration/convexity, and a callable vs option-free price profile over a flat-yield grid. "
        + "Rates are decimals (0.032 = 3.2%).")
public record CallableAnalyzeRequest(
        @Schema(description = "Valuation date (YYYY-MM-DD)", example = "2004-06-03")
        @NotNull LocalDate evaluationDate,

        @Schema(description = "Bond issue date", example = "2004-02-24")
        @NotNull LocalDate issueDate,

        @Schema(description = "Bond maturity date", example = "2014-02-24")
        @NotNull LocalDate maturityDate,

        @Schema(description = "Fixed coupon rate as a decimal", example = "0.05")
        @PositiveOrZero double couponRate,

        @Schema(description = "Flat discount/reference rate as a continuously compounded decimal",
                example = "0.032")
        @PositiveOrZero double discountRate,

        @Schema(description = "Hull-White mean reversion a. Defaults to 0.1 (library default).",
                example = "0.1")
        @PositiveOrZero Double hullWhiteMeanReversion,

        @Schema(description = "Hull-White short-rate volatility sigma as a decimal. Defaults to 0.01.",
                example = "0.01")
        @Positive Double hullWhiteVolatility,

        @Schema(description = "Settlement delay in business days. Defaults to 3.", example = "3")
        @PositiveOrZero Integer settlementDays,

        @Schema(description = "Face amount. Clean prices are per 100. Defaults to 100.", example = "100.0")
        @Positive Double faceAmount,

        @Schema(description = "Redemption value per 100 face. Defaults to 100.", example = "100.0")
        @Positive Double redemption,

        @Schema(description = "Coupon frequency", example = "SEMIANNUAL")
        String frequency,

        @Schema(description = "Accrual day count, e.g. THIRTY_360_BOND or ACT_365F",
                example = "THIRTY_360_BOND")
        String dayCounter,

        @Schema(description = "Day count of the flat discount curve used by Hull-White. "
                + "Official CallableBondTest Globals use ACT_365F even when the bond accrues 30/360. "
                + "Defaults to ACT_365F.",
                example = "ACT_365F")
        String curveDayCounter,

        @Schema(description = "Holiday calendar", example = "TARGET")
        String calendar,

        @Schema(description = "Payment convention", example = "MODIFIED_FOLLOWING")
        String businessDayConvention,

        @Schema(description = "Compounding used for OAS / effective duration. Defaults to COMPOUNDED.",
                example = "COMPOUNDED")
        String compounding,

        @Schema(description = "Coupon frequency used to quote OAS. Defaults to the bond frequency.",
                example = "SEMIANNUAL")
        String oasFrequency,

        @Schema(description = "Market clean price used to solve OAS. Defaults to the model clean price "
                + "(so OAS is near zero).")
        @Positive Double marketCleanPrice,

        @Schema(description = "Parallel OAS bump for effective duration/convexity. Defaults to 0.001.",
                example = "0.001")
        @Positive Double durationBump,

        @Schema(description = "Lattice time steps. Defaults to 120.", example = "120")
        @Positive Integer timeSteps,

        @Schema(description = "Number of flat-yield samples in the comparison chart. Defaults to 17.",
                example = "17")
        @Positive Integer yieldPoints,

        @Schema(description = "Lowest flat yield in the comparison chart (decimal).")
        @PositiveOrZero Double yieldMin,

        @Schema(description = "Highest flat yield in the comparison chart (decimal).")
        @Positive Double yieldMax,

        @Schema(description = "Call and put schedule. Empty means an option-free (bullet) bond.")
        @Valid List<CallabilitySpec> callSchedule
) {
}
