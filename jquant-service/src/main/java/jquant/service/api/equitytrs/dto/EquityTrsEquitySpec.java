package jquant.service.api.equitytrs.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Equity market inputs for the total-return swap. Spot and dividend yield are explicit "
        + "ticket inputs; the session OIS curve is the equity interest / repo curve.")
public record EquityTrsEquitySpec(
        @Schema(description = "Equity index name. Defaults to USD-DEMO-LARGECAP when omitted.",
                example = "USD-DEMO-LARGECAP")
        String name,

        @Schema(description = "Equity currency. Optional; defaults to the discount-curve currency and must "
                + "match it when supplied.", example = "USD")
        String currency,

        @Schema(description = "Equity fixing calendar. Defaults to US_NYSE.", example = "US_NYSE")
        String calendar,

        @Schema(description = "Spot index level. Required and strictly positive.", example = "5800")
        Double spot,

        @Schema(description = "Continuously compounded dividend yield used to forecast the equity forward. "
                + "Required as an explicit field; 0 is valid. It is not the cash dividend received.",
                example = "0.0140")
        Double dividendYield,

        @Schema(description = "Dividend-curve day counter. Defaults to ACT_365F.", example = "ACT_365F")
        String dividendDayCounter
) {
}
