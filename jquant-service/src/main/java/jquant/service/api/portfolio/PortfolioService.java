package jquant.service.api.portfolio;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import jquant.portfolio.MarketDataSnapshot;
import jquant.portfolio.PortfolioRiskEngine;
import jquant.service.api.curve.CurvePricingService;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.execution.QuantExecutionGuard;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static jquant.service.api.portfolio.PortfolioRequest.*;

@Service
public class PortfolioService {
    public record Capture(String snapshotId, MarketDataSnapshot snapshot) {}
    public record Report(String snapshotId, LocalDate evaluationDate, Currency reportingCurrency,
                         PortfolioRiskEngine.Result result) {}

    private final QuantExecutionGuard guard;
    private final OisCurveCache cache;
    private final CurvePricingService curves;
    private final ObjectMapper mapper;
    private final Validator validator;
    private final Map<String, MarketDataSnapshot> snapshots = new LinkedHashMap<>(32, 0.75f, true);

    public PortfolioService(QuantExecutionGuard guard, OisCurveCache cache, CurvePricingService curves,
                            ObjectMapper mapper, Validator validator) {
        this.guard = guard;
        this.cache = cache;
        this.curves = curves;
        this.mapper = mapper;
        this.validator = validator;
    }

    public Capture capture(MarketDataSnapshot snapshot) {
        guard.execute(() -> {
            PortfolioMarket.build(snapshot, cache);
            return null;
        });
        String id = fingerprint(snapshot);
        remember(id, snapshot);
        return new Capture(id, snapshot);
    }

    private synchronized void remember(String id, MarketDataSnapshot snapshot) {
        snapshots.put(id, snapshot);
        if (snapshots.size() > 32) snapshots.remove(snapshots.keySet().iterator().next());
    }

    public synchronized Capture lookup(String id) {
        var snapshot = snapshots.get(id);
        if (snapshot == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Snapshot not found or evicted. Supply the saved snapshot to replay.");
        return new Capture(id, snapshot);
    }

    private String fingerprint(MarketDataSnapshot snapshot) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsBytes(snapshot)));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Unable to identify market snapshot", e);
        }
    }

    public Report evaluate(PortfolioRequest request) {
        var errors = validator.validate(request);
        if (!errors.isEmpty()) {
            var error = errors.iterator().next();
            throw new IllegalArgumentException(error.getPropertyPath() + " " + error.getMessage());
        }
        if ((request.snapshot() == null) == (request.snapshotId() == null)) {
            throw new IllegalArgumentException("provide exactly one of snapshot or snapshotId");
        }
        var snapshot = request.snapshot() != null ? request.snapshot() : lookup(request.snapshotId()).snapshot();
        String id = fingerprint(snapshot);
        var result = guard.execute(() -> {
            var positions = request.trades().stream()
                    .map(t -> PortfolioPricers.position(t, snapshot.evaluationDate())).toList();
            var base = PortfolioMarket.build(snapshot, cache);
            var scenarios = base.scenarios(request, snapshot, cache);
            String reporting = request.reportingCurrency().name();
            return PortfolioRiskEngine.evaluate(positions, base, scenarios,
                    (market, ccy) -> market.conversion(ccy, reporting));
        });
        remember(id, snapshot);
        return new Report(id, snapshot.evaluationDate(), request.reportingCurrency(), result);
    }

    public PortfolioRequest example() {
        var presets = curves.presets();
        var data = new LinkedHashMap<String, MarketDataSnapshot.Curve>();
        for (var preset : presets) {
            var r = preset.request();
            if (!r.currency().equals("USD") && !r.currency().equals("EUR")) continue;
            data.put(r.currency(), new MarketDataSnapshot.Curve(r.overnightIndex(), r.interpolation(),
                    r.settlementDays(), r.quotes().stream()
                    .map(q -> new MarketDataSnapshot.RateQuote(q.tenor(), q.rate())).toList()));
        }
        LocalDate date = presets.get(0).request().evaluationDate();
        var snapshot = new MarketDataSnapshot(date, data, 1.10, 0.10, List.of());
        LocalDate start = LocalDate.of(2026, 12, 3);
        return new PortfolioRequest(snapshot, null, Currency.USD, List.of(
                new Trade("UST-01", "Rates", 1.0, new Bond(Currency.USD, 1e6, date.minusYears(1),
                        date.plusYears(5), 0.04, 2, "SEMIANNUAL", "ACT_ACT_ISMA", "US_GOV", "FOLLOWING")),
                new Trade("SOFR-01", "Rates", 1.0, new Ois(Currency.USD, 1e6, start, start.plusYears(5), 0.04)),
                new Trade("ESTR-01", "Rates", -1.0, new Ois(Currency.EUR, 2e6, start, start.plusYears(3), 0.025)),
                new Trade("FWD-01", "FX", -1.0, new Forward(5e5, 1.11, start.plusMonths(3))),
                new Trade("CALL-01", "FX", 1.0, new FxOption(OptionType.CALL, 1e6, 1.10, date.plusMonths(3)))
        ), true, false, List.of(new Stress("Rates up 50bp", Map.of("USD", 50.0, "EUR", 50.0), null, null),
                new Stress("EUR down 5%, vol up 2pt", Map.of(), -0.05, 0.02)));
    }
}
