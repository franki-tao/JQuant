package jquant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jquant.portfolio.MarketDataSnapshot;
import jquant.service.api.bond.BondPricingService;
import jquant.service.api.bond.dto.FixedRateBondRequest;
import jquant.service.api.curve.CurvePricingService;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.fxforward.FxForwardPricingService;
import jquant.service.api.fxforward.dto.FxForwardRequest;
import jquant.service.api.fxoption.FxOptionPricingService;
import jquant.service.api.fxoption.dto.FxOptionRequest;
import jquant.service.api.ois.OisPricingService;
import jquant.service.api.ois.dto.OisRequest;
import jquant.service.api.portfolio.PortfolioRequest;
import jquant.service.api.portfolio.PortfolioService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static jquant.service.api.portfolio.PortfolioRequest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "jquant.execution.pool-size=1")
@AutoConfigureMockMvc
class PortfolioIntegrationTest {
    @Autowired PortfolioService portfolios;
    @Autowired CurvePricingService curves;
    @Autowired OisCurveCache cache;
    @Autowired BondPricingService bonds;
    @Autowired OisPricingService ois;
    @Autowired FxForwardPricingService forwards;
    @Autowired FxOptionPricingService options;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private static final String RISK = "/api/v1/portfolios/risk";
    private static final String SNAP = "/api/v1/market/snapshots";

    private PortfolioRequest request(MarketDataSnapshot snapshot, List<Trade> trades, Currency ccy) {
        return new PortfolioRequest(snapshot, null, ccy, trades, false, false, List.of());
    }

    @Test
    void demoReconcilesAgainstExistingSingleTradeEngines() {
        var r = portfolios.example();
        var result = portfolios.evaluate(r).result();
        var items = result.positions();
        var date = r.snapshot().evaluationDate();
        var usd = curves.presets().get(0).request();
        var eur = curves.presets().get(1).request();
        var bond = bonds.analyzeFixedRateBond(new FixedRateBondRequest(date, date.minusYears(1), date.plusYears(5),
                1e6, .04, .04, 2, 100, "SEMIANNUAL", "ACT_ACT_ISMA", "US_GOV", "COMPOUNDED",
                "FOLLOWING", "OIS_CURVE", usd, null));
        assertEquals(bond.npv(), items.get(0).nativeNpv(), 1e-7);
        var pay = ois.analyze(new OisRequest(date, usd, "USD", "PAY_FIXED", 1e6, "5Y", .04, false));
        assertEquals(pay.npv(), items.get(1).nativeNpv(), 1e-7);
        assertEquals(pay.ir01(), items.get(1).risk().pnl().get("IR01:USD"), 1e-7);
        for (var bucket : pay.bucketedIr01()) {
            assertEquals(bucket.ir01(), items.get(1).risk().pnl().get("KEY:USD:" + bucket.tenor()), 1e-7);
        }
        var receive = ois.analyze(new OisRequest(date, eur, "EUR", "RECEIVE_FIXED", 2e6, "3Y", .025, false));
        assertEquals(receive.npv(), items.get(2).nativeNpv(), 1e-7);
        assertEquals(1.1 * receive.npv(), items.get(2).risk().npv(), 1e-7);
        assertEquals(.011 * receive.npv(), items.get(2).risk().pnl().get("FX:+1%"), 1e-7);
        var fwd = forwards.analyze(new FxForwardRequest(date, usd, eur, 1.1, null, "SELL_EUR",
                5e5 * 1.11, 5e5, "3M", null, 1.11));
        assertEquals(fwd.npvUsd(), items.get(3).nativeNpv(), 1e-7);
        assertEquals(fwd.fxDeltaUsd(), items.get(3).risk().pnl().get("FX:+1%"), 1e-7);
        var opt = options.analyze(new FxOptionRequest(date, usd, eur, "CALL", "BUY", "3M",
                null, null, 1e6, 1.1, 1.1, .1, null));
        assertEquals(opt.npvUsd(), items.get(4).nativeNpv(), 1e-7);
        assertEquals(opt.ir01Eur(), items.get(4).risk().pnl().get("IR01:EUR"), 1e-7);
        assertEquals(opt.fxDeltaUsd(), items.get(4).risk().pnl().get("FX:+1%"), 1e-7);
        assertTrue(items.get(4).risk().pnl().get("VOL:+1pt") > 0);
        assertEquals(result.nativeNpv().get("USD") + 1.1 * result.nativeNpv().get("EUR"),
                result.total().npv(), 1e-7);
        result.total().pnl().forEach((name, pnl) -> assertEquals(pnl,
                result.books().values().stream().mapToDouble(b -> b.pnl().get(name)).sum(), 1e-7));
    }

    @Test
    void quoteRiskRebootstrapsOncePerPillarAndLeavesBaseCacheUntouched() {
        cache.clear();
        var r = portfolios.example();
        var snapshot = r.snapshot();
        var instrument = r.trades().get(1);
        var book = List.of(instrument, new Trade("reverse", "Hedges", -1.0, instrument.terms()));
        var request = new PortfolioRequest(snapshot, null, Currency.USD, book, false, true, r.stresses());
        var result = portfolios.evaluate(request).result();
        assertEquals(2, cache.size());
        assertEquals(0, result.total().npv());
        result.total().pnl().values().forEach(amount -> assertEquals(0.0, amount, 1e-8));
        var usd = curves.presets().get(0).request();
        var bumped = new OisBootstrapRequest(usd.evaluationDate(), "USD", "SOFR", usd.interpolation(),
                usd.settlementDays(), usd.quotes().stream().map(q -> new OisBootstrapRequest.Quote(q.tenor(),
                q.rate() + (q.tenor().equals("5Y") ? .0001 : 0))).toList());
        var manual = ois.analyze(new OisRequest(usd.evaluationDate(), bumped, "USD", "PAY_FIXED",
                1e6, "5Y", .04, false));
        var base = result.positions().get(0).risk();
        assertEquals(manual.npv() - base.npv(), base.pnl().get("QUOTE:USD:5Y"), 1e-7);
        assertTrue(Math.abs(base.pnl().get("QUOTE:USD:5Y")) > 1);
        assertEquals(base.npv(), portfolios.evaluate(request(snapshot, List.of(instrument), Currency.USD))
                .result().total().npv(), 1e-8);
    }

    @Test
    void reportingEurUsesScenarioSpotAndJointStressIsFullRevaluation() {
        var r = portfolios.example();
        var s = r.snapshot();
        var trade = r.trades().get(4);
        var risk = portfolios.evaluate(new PortfolioRequest(s, null, Currency.EUR, List.of(trade),
                false, false, r.stresses())).result().total();
        var stressed = new MarketDataSnapshot(s.evaluationDate(), s.curves(), s.usdPerEur() * .95,
                s.fxVolatility() + .02, List.of());
        var pv = portfolios.evaluate(request(stressed, List.of(trade), Currency.USD)).result().total().npv();
        assertEquals(pv / stressed.usdPerEur() - risk.npv(),
                risk.pnl().get("STRESS:" + r.stresses().get(1).name()), 1e-7);
    }

    @Test
    void historicalFixingIsRequiredAndDoesNotLeakBetweenRequests() {
        var s = portfolios.example().snapshot();
        var date = s.evaluationDate();
        var swap = new Trade("seasoned", "Rates", 1.0, new Ois(Currency.USD, 1e6,
                date.minusDays(1), date.minusDays(1).plusYears(1), .04));
        var fixed = new MarketDataSnapshot(date, Map.of("USD", s.curves().get("USD")), null, null,
                List.of(new MarketDataSnapshot.Fixing("SOFR", date.minusDays(1), .042)));
        double first = portfolios.evaluate(request(fixed, List.of(swap), Currency.USD)).result().total().npv();
        var changed = new MarketDataSnapshot(date, fixed.curves(), null, null,
                List.of(new MarketDataSnapshot.Fixing("SOFR", date.minusDays(1), .052)));
        assertTrue(portfolios.evaluate(request(changed, List.of(swap), Currency.USD))
                .result().total().npv() > first + 20);
        assertThrows(IllegalArgumentException.class, () -> portfolios.evaluate(request(s, List.of(swap), Currency.USD)));
        assertEquals(first, portfolios.evaluate(request(fixed, List.of(swap), Currency.USD)).result().total().npv());
    }

    @Test
    void snapshotJsonCanBeSavedRetrievedAndReplayed() throws Exception {
        var example = mvc.perform(get("/api/v1/portfolios/example")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        ObjectNode input = (ObjectNode) mapper.readTree(example);
        var captured = mvc.perform(post(SNAP).contentType(APPLICATION_JSON).content(input.path("snapshot").toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(captured).path("snapshotId").asText();
        mvc.perform(get(SNAP + "/" + id)).andExpect(status().isOk()).andExpect(content().json(captured));
        var report = mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(example))
                .andExpect(status().isOk()).andExpect(jsonPath("$.snapshotId").value(id))
                .andReturn().getResponse().getContentAsString();
        input.put("snapshotId", id);
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString())).andExpect(status().isBadRequest());
        input.remove("snapshot");
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isOk()).andExpect(content().json(report, true));
        input.put("snapshotId", "missing");
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString())).andExpect(status().isNotFound());
        input.withArray("trades").removeAll();
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString())).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAmbiguousInputsAndInvalidStresses() throws Exception {
        ObjectNode input = mapper.valueToTree(portfolios.example());
        ObjectNode curve = (ObjectNode) input.at("/snapshot/curves/USD");
        curve.put("evaluationDate", "2026-11-30");
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isBadRequest());
        curve.remove("evaluationDate");
        ObjectNode terms = (ObjectNode) input.at("/trades/0/terms");
        terms.put("side", "SELL");
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isBadRequest());
        terms.remove("side");
        ((ObjectNode) input.at("/stresses/0")).put("spotRelative", -1.0);
        mvc.perform(post(RISK).contentType(APPLICATION_JSON).content(input.toString()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(
                        "invalid stressed spot or volatility: Rates up 50bp"));
    }

    @Test
    void rejectsMissingMarketAndDuplicateIdsBeforePublishingPartialTotals() {
        var r = portfolios.example();
        var s = r.snapshot();
        var usdOnly = new MarketDataSnapshot(s.evaluationDate(), Map.of("USD", s.curves().get("USD")), null, null, null);
        var eur = r.trades().get(2);
        assertThrows(IllegalArgumentException.class, () -> portfolios.evaluate(request(usdOnly, List.of(eur), Currency.USD)));
        assertThrows(IllegalArgumentException.class, () -> portfolios.evaluate(request(s, List.of(eur, eur), Currency.USD)));
        var quotes = new ArrayList<>(s.curves().get("USD").quotes());
        var copied = new MarketDataSnapshot.Curve("SOFR", "LOG_LINEAR_DISCOUNT", 2, quotes);
        quotes.clear();
        assertEquals(18, copied.quotes().size());
        assertThrows(UnsupportedOperationException.class, () -> s.curves().clear());
    }
}
