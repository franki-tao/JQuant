package jquant.portfolio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.DoubleSummaryStatistics;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;

/**
 * CompositeInstrument-style signed NPV and full revaluation. A scenario is
 * shared by the whole book. Conversion is performed in that same scenario.
 * Pricers supply a single unit's NPV in the position's valuation currency.
 * The conversion function returns reporting units per unit of that currency.
 */
public final class PortfolioRiskEngine {
    private PortfolioRiskEngine() {}

    public record Position<M>(String id, String book, String currency, double quantity,
                              ToDoubleFunction<M> price) {
        public Position {
            if (id == null || id.isBlank() || book == null || book.isBlank()
                    || currency == null || currency.isBlank() || price == null
                    || !Double.isFinite(quantity) || quantity == 0) {
                throw new IllegalArgumentException("position requires id, book, currency, nonzero quantity and pricer");
            }
        }
    }

    /** All changes are signed P&L in reporting currency, never derivatives. */
    public record Risk(double npv, Map<String, Double> pnl) {}
    public record Line(String id, String book, String currency, double quantity,
                       double nativeNpv, Risk risk) {}
    public record Result(List<Line> positions, Map<String, Double> nativeNpv,
                         Map<String, Risk> books, Risk total) {}

    public static <M> Result evaluate(List<Position<M>> positions, M base, Map<String, M> scenarios,
                                      ToDoubleBiFunction<M, String> conversion) {
        if (positions == null || positions.isEmpty()) throw new IllegalArgumentException("empty portfolio");
        var ids = new HashSet<String>();
        for (var p : positions) {
            if (!ids.add(p.id())) throw new IllegalArgumentException("duplicate trade id: " + p.id());
        }

        var lines = new ArrayList<Line>();
        var nativeSums = new LinkedHashMap<String, DoubleSummaryStatistics>();
        var books = new LinkedHashMap<String, Totals>();
        var total = new Totals();
        for (var p : positions) {
            String scenario = "BASE";
            try {
                double local = finite(p.quantity() * p.price().applyAsDouble(base));
                double pv = convert(local, conversion.applyAsDouble(base, p.currency()));
                var pnl = new LinkedHashMap<String, Double>();
                for (var entry : scenarios.entrySet()) {
                    scenario = entry.getKey();
                    M state = entry.getValue();
                    double shocked = convert(p.quantity() * p.price().applyAsDouble(state),
                            conversion.applyAsDouble(state, p.currency()));
                    pnl.put(scenario, finite(shocked - pv));
                }

                var risk = new Risk(pv, Collections.unmodifiableMap(pnl));
                lines.add(new Line(p.id(), p.book(), p.currency(), p.quantity(), local, risk));
                nativeSums.computeIfAbsent(p.currency(), k -> new DoubleSummaryStatistics()).accept(local);
                books.computeIfAbsent(p.book(), k -> new Totals()).add(risk);
                total.add(risk);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("trade " + p.id() + " [" + scenario + "]: " + e.getMessage(), e);
            }
        }
        var summaries = new LinkedHashMap<String, Risk>();
        books.forEach((name, sum) -> summaries.put(name, sum.result()));
        return new Result(List.copyOf(lines), sums(nativeSums), Collections.unmodifiableMap(summaries), total.result());
    }

    private static double convert(double value, double rate) {
        if (finite(rate) <= 0) throw new IllegalArgumentException("non-positive conversion rate");
        return finite(value * rate);
    }

    private static double finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("non-finite portfolio value");
        return value;
    }

    private static Map<String, Double> sums(Map<String, DoubleSummaryStatistics> stats) {
        var result = new LinkedHashMap<String, Double>();
        stats.forEach((name, values) -> result.put(name, finite(values.getSum())));
        return Collections.unmodifiableMap(result);
    }

    // Compensated sums keep small residuals visible in offsetting books.
    private static final class Totals {
        private final DoubleSummaryStatistics npv = new DoubleSummaryStatistics();
        private final Map<String, DoubleSummaryStatistics> pnl = new LinkedHashMap<>();

        void add(Risk risk) {
            npv.accept(risk.npv());
            risk.pnl().forEach((id, value) ->
                    pnl.computeIfAbsent(id, k -> new DoubleSummaryStatistics()).accept(value));
        }

        Risk result() {
            return new Risk(finite(npv.getSum()), sums(pnl));
        }
    }
}
