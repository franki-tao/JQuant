package jquant.service.api.portfolio;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jquant.portfolio.MarketDataSnapshot;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Each contract carries fixed dates and cash amounts. No live market overrides on a trade. */
public record PortfolioRequest(
        MarketDataSnapshot snapshot, String snapshotId,
        @NotNull Currency reportingCurrency,
        @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Trade> trades,
        boolean keyRates, boolean quoteRisk,
        @Size(max = 10) List<@NotNull @Valid Stress> stresses) {

    public PortfolioRequest {
        if (trades != null) trades = Collections.unmodifiableList(new ArrayList<>(trades));
        stresses = stresses == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(stresses));
    }

    public enum Currency { USD, EUR }
    public enum OptionType { CALL, PUT }

    /** Positive quantity means pay fixed / long bond / buy EUR forward / long option. */
    public record Trade(@NotBlank @Size(max = 80) String id, @NotBlank @Size(max = 80) String book,
                        @NotNull Double quantity, @NotNull @Valid Terms terms) {}

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = Ois.class, name = "OIS"),
            @JsonSubTypes.Type(value = Bond.class, name = "FIXED_BOND"),
            @JsonSubTypes.Type(value = Forward.class, name = "FX_FORWARD"),
            @JsonSubTypes.Type(value = FxOption.class, name = "FX_OPTION")
    })
    public sealed interface Terms permits Ois, Bond, Forward, FxOption {}

    public record Ois(@NotNull Currency currency, @NotNull Double notional,
                      @NotNull LocalDate startDate, @NotNull LocalDate maturityDate,
                      @NotNull Double fixedRate) implements Terms {}

    public record Bond(@NotNull Currency currency, @NotNull Double faceAmount,
                       @NotNull LocalDate issueDate, @NotNull LocalDate maturityDate,
                       @NotNull Double couponRate, @NotNull Integer settlementDays,
                       String frequency, String dayCounter, String calendar,
                       String businessDayConvention) implements Terms {}

    public record Forward(@NotNull Double eurNotional, @NotNull Double contractedForward,
                          @NotNull LocalDate valueDate) implements Terms {}

    public record FxOption(@NotNull OptionType optionType, @NotNull Double eurNotional,
                           @NotNull Double strike, @NotNull LocalDate expiryDate) implements Terms {}

    /** zeroBp is in basis points, spotRelative is fractional and volAbsolute is additive. */
    public record Stress(@NotBlank @Size(max = 64) String name, Map<String, Double> zeroBp,
                         Double spotRelative, Double volAbsolute) {
        public Stress {
            zeroBp = zeroBp == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(zeroBp));
        }
    }
}
