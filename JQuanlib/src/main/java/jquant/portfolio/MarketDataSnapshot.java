package jquant.portfolio;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Collections;

/**
 * Replayable inputs, never live handles, quotes, or observable curves. One as-of
 * date applies to all curves. Rates and volatilities are absolute decimals.
 */
public record MarketDataSnapshot(LocalDate evaluationDate, Map<String, Curve> curves,
                                 Double usdPerEur, Double fxVolatility, List<Fixing> fixings) {
    public MarketDataSnapshot {
        require(evaluationDate != null, "evaluationDate is required");
        require(curves != null && !curves.isEmpty(), "curves are required");
        curves.forEach((ccy, curve) -> require(ccy != null && !ccy.isBlank() && curve != null,
                "invalid curve entry"));
        curves = Collections.unmodifiableMap(new TreeMap<>(curves));
        require(usdPerEur == null || (Double.isFinite(usdPerEur) && usdPerEur > 0),
                "usdPerEur must be positive and finite");
        require(fxVolatility == null || (Double.isFinite(fxVolatility) && fxVolatility > 0),
                "fxVolatility must be positive and finite");
        fixings = fixings == null ? List.of() : List.copyOf(fixings);
        var seen = new HashSet<String>();
        for (Fixing f : fixings) {
            require(!f.date().isAfter(evaluationDate), "future fixing: " + f.date());
            require(seen.add(f.index() + "/" + f.date()), "duplicate fixing: " + f.index() + "/" + f.date());
        }
    }

    public record Curve(String overnightIndex, String interpolation, Integer settlementDays,
                        List<RateQuote> quotes) {
        public Curve {
            require(overnightIndex != null && !overnightIndex.isBlank(), "overnightIndex is required");
            require(interpolation != null && !interpolation.isBlank(), "interpolation is required");
            require(settlementDays != null && settlementDays >= 0, "non-negative settlementDays is required");
            require(quotes != null && quotes.size() >= 2, "at least two quotes are required");
            quotes = List.copyOf(quotes);
            var tenors = new HashSet<String>();
            for (var q : quotes) {
                require(tenors.add(q.tenor()), "duplicate quote tenor: " + q.tenor());
            }
        }
    }

    public record RateQuote(String tenor, Double rate) {
        public RateQuote {
            require(tenor != null && !tenor.isBlank() && rate != null && Double.isFinite(rate),
                    "quote requires a tenor and finite rate");
        }
    }

    public record Fixing(String index, LocalDate date, Double rate) {
        public Fixing {
            require(index != null && !index.isBlank() && date != null && rate != null && Double.isFinite(rate),
                    "fixing requires index, date and finite rate");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
