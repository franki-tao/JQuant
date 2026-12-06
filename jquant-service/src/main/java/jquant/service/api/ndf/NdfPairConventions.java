package jquant.service.api.ndf;

import jquant.time.calendars.Brazil;
import jquant.time.calendars.China;
import jquant.time.calendars.SouthKorea;
import jquant.time.calendars.Taiwan;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Supported cash-settled USD NDF pairs for the workbench ticket.
 *
 * <p>USD/CNY remains the default when {@code pair} is omitted. USD/INR is
 * deferred (no JQuanlib India calendar). Pip scales and illustrative demo
 * marks are Donald locks from DON-89.
 */
public final class NdfPairConventions {

    public static final String DEFAULT_PAIR = "USD/CNY";

    private static final Map<String, NdfPairConvention> BY_PAIR = new LinkedHashMap<>();

    static {
        register(new NdfPairConvention(
                "USD/CNY",
                "CNY_PER_USD",
                "CNY",
                "CNY per USD",
                "US SOFR + China IB",
                "China SSE/IB holiday tables in the library currently end in 2025, so "
                        + "2026–2027 variable holidays (including Spring Festival) may be incomplete.",
                10_000.0,
                4,
                "usd-cny-ndf-demo",
                "USD/CNY 3M NDF demo",
                7.2500,
                7.2500,
                7.2600,
                "CFETS",
                () -> new China(China.Market.IB)));

        register(new NdfPairConvention(
                "USD/KRW",
                "KRW_PER_USD",
                "KRW",
                "KRW per USD",
                "US SOFR + South-Korean settlement",
                "",
                100.0,
                2,
                "usd-krw-ndf-demo",
                "USD/KRW 3M NDF demo",
                1350.00,
                1350.00,
                1351.00,
                "KFTC",
                () -> new SouthKorea(SouthKorea.Market.SETTLEMENT)));

        register(new NdfPairConvention(
                "USD/TWD",
                "TWD_PER_USD",
                "TWD",
                "TWD per USD",
                "US SOFR + Taiwan TSEC",
                "Taiwan TSEC variable-holiday tables in the library currently end in 2026, so "
                        + "2027 lunar festivals may be incomplete.",
                1_000.0,
                3,
                "usd-twd-ndf-demo",
                "USD/TWD 3M NDF demo",
                32.000,
                32.000,
                32.100,
                "TAIFX",
                () -> new Taiwan(Taiwan.Market.TSEC)));

        register(new NdfPairConvention(
                "USD/BRL",
                "BRL_PER_USD",
                "BRL",
                "BRL per USD",
                "US SOFR + Brazil settlement",
                "",
                10_000.0,
                4,
                "usd-brl-ndf-demo",
                "USD/BRL 3M NDF demo",
                5.2500,
                5.2500,
                5.2600,
                "PTAX",
                () -> new Brazil(Brazil.Market.Settlement)));
    }

    private NdfPairConventions() {
    }

    private static void register(NdfPairConvention convention) {
        BY_PAIR.put(convention.pair(), convention);
    }

    public static NdfPairConvention defaultConvention() {
        return BY_PAIR.get(DEFAULT_PAIR);
    }

    public static NdfPairConvention require(String pair) {
        NdfPairConvention convention = BY_PAIR.get(pair);
        if (convention == null) {
            throw new IllegalArgumentException(
                    "Unsupported pair: " + pair
                            + " (expected one of " + supportedPairsCsv() + ")");
        }
        return convention;
    }

    /**
     * Resolve an optional request pair. Blank / null → USD/CNY. Otherwise the
     * trimmed upper-case id must be an in-scope pair.
     */
    public static NdfPairConvention resolvePair(String raw) {
        if (raw == null || raw.isBlank()) {
            return defaultConvention();
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        NdfPairConvention convention = BY_PAIR.get(upper);
        if (convention == null) {
            throw new IllegalArgumentException(
                    "Unsupported pair: " + raw
                            + " (expected one of " + supportedPairsCsv() + ")");
        }
        return convention;
    }

    public static Collection<NdfPairConvention> all() {
        return List.copyOf(BY_PAIR.values());
    }

    public static String supportedPairsCsv() {
        return BY_PAIR.keySet().stream().collect(Collectors.joining(", "));
    }

    public static String supportedQuoteConventionsCsv() {
        return BY_PAIR.values().stream()
                .map(NdfPairConvention::quoteConvention)
                .collect(Collectors.joining(", "));
    }
}
