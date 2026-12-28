package jquant.portfolio;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static jquant.portfolio.PortfolioRiskEngine.*;
import static org.junit.jupiter.api.Assertions.*;

class PortfolioRiskEngineTest {
    @Test
    void weightsAreAppliedBeforeScenarioConversion() {
        var positions = List.of(new Position<Double>("A", "options", "EUR", 2, s -> s * 10),
                new Position<Double>("B", "hedge", "USD", -3, s -> 5));
        var report = evaluate(positions, 1.0, Map.of("joint", 1.5),
                (s, ccy) -> ccy.equals("EUR") ? s : 1.0);
        assertEquals(Map.of("EUR", 20.0, "USD", -15.0), report.nativeNpv());
        assertEquals(5, report.total().npv());
        assertEquals(25, report.total().pnl().get("joint"));
        assertEquals(0, report.books().get("hedge").pnl().get("joint"));
        assertThrows(UnsupportedOperationException.class, () -> report.total().pnl().clear());
    }

    @Test
    void invalidResultsAreNotSilentlyReportedAsZero() {
        var position = new Position<Double>("A", "rates", "USD", 1, s -> s);
        var ex = assertThrows(IllegalArgumentException.class, () -> evaluate(List.of(position),
                1.0, Map.of("bad", Double.NaN), (s, c) -> 1));
        assertTrue(ex.getMessage().contains("A [bad]"));
        assertThrows(IllegalArgumentException.class, () ->
                evaluate(List.of(position), 1.0, Map.of(), (s, c) -> 0));
    }

    @Test
    void rejectsDuplicateOrFutureFixings() {
        var date = LocalDate.of(2026, 12, 1);
        var f = new MarketDataSnapshot.Fixing("SOFR", date.minusDays(1), .04);
        var curve = new MarketDataSnapshot.Curve("SOFR", "LOG_LINEAR_DISCOUNT", 2, List.of(
                new MarketDataSnapshot.RateQuote("1Y", .04), new MarketDataSnapshot.RateQuote("2Y", .045)));
        var data = Map.of("USD", curve);
        assertThrows(IllegalArgumentException.class, () ->
                new MarketDataSnapshot(date, data, null, null, List.of(f, f)));
        assertThrows(IllegalArgumentException.class, () ->
                new MarketDataSnapshot(date.minusDays(2), data, null, null, List.of(f)));
    }
}
