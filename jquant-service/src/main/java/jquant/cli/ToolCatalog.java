package jquant.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validator;
import jquant.china.CgbFutures;
import jquant.china.CnySwapCurve;
import jquant.portfolio.MarketDataSnapshot;
import jquant.service.api.bond.BondPricingService;
import jquant.service.api.bond.dto.FixedRateBondRequest;
import jquant.service.api.cbond.ConvertibleBondPricingService;
import jquant.service.api.cbond.dto.CallableAnalyzeRequest;
import jquant.service.api.cbond.dto.ConvertibleAnalyzeRequest;
import jquant.service.api.cds.CdsPricingService;
import jquant.service.api.cds.CreditCurveCache;
import jquant.service.api.cds.dto.CdsSingleNameRequest;
import jquant.service.api.china.ChinaController;
import jquant.service.api.curve.CurvePricingService;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.equitytrs.EquityTrsPricingService;
import jquant.service.api.equitytrs.dto.EquityTrsRequest;
import jquant.service.api.frn.FrnPricingService;
import jquant.service.api.frn.dto.FrnRequest;
import jquant.service.api.fxforward.FxForwardPricingService;
import jquant.service.api.fxforward.dto.FxForwardRequest;
import jquant.service.api.fxoption.FxOptionPricingService;
import jquant.service.api.fxoption.dto.FxOptionRequest;
import jquant.service.api.fxswap.FxSwapPricingService;
import jquant.service.api.fxswap.dto.FxSwapRequest;
import jquant.service.api.ndf.NdfPricingService;
import jquant.service.api.ndf.dto.NdfRequest;
import jquant.service.api.ois.OisPricingService;
import jquant.service.api.ois.dto.OisRequest;
import jquant.service.api.option.OptionPricingService;
import jquant.service.api.option.dto.VanillaOptionRequest;
import jquant.service.api.portfolio.PortfolioRequest;
import jquant.service.api.portfolio.PortfolioService;
import jquant.service.api.sofracapfloor.SofrCapFloorPricingService;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorRequest;
import jquant.service.api.swap.SwapPricingService;
import jquant.service.api.swap.dto.SwapAnalyzeRequest;
import jquant.service.api.swaption.SwaptionPricingService;
import jquant.service.api.swaption.SwaptionVolCache;
import jquant.service.api.swaption.dto.EuropeanSwaptionRequest;
import jquant.service.api.xccy.XccyPricingService;
import jquant.service.api.xccy.dto.XccyRequest;
import jquant.service.execution.QuantExecutionGuard;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/** Explicit allowlist. A CLI invocation owns its pricing worker, curves and snapshot cache. */
final class ToolCatalog implements AutoCloseable {
    record Preset(String id, String name, Object request) {}
    record Tool<T>(String name, String description, Class<T> inputType,
                   Supplier<List<?>> examples, Function<T, ?> calculate) {}

    private final QuantExecutionGuard worker = new QuantExecutionGuard(15, 1);
    private final Map<String, Tool<?>> tools = new LinkedHashMap<>();
    private final ObjectMapper mapper;

    ToolCatalog(ObjectMapper mapper, Validator validator) {
        this.mapper = mapper;
        var cache = new OisCurveCache();
        var curves = new CurvePricingService(worker);
        var china = new ChinaController(worker);
        var portfolio = new PortfolioService(worker, cache, curves, mapper, validator);
        var bonds = new BondPricingService(worker, cache);
        var hybrid = new ConvertibleBondPricingService(worker);
        var frn = new FrnPricingService(worker, cache);
        var swap = new SwapPricingService(worker, curves);
        var ois = new OisPricingService(worker, cache);
        var swaptions = new SwaptionPricingService(worker, cache, new SwaptionVolCache());
        var cap = new SofrCapFloorPricingService(worker, cache);
        var cds = new CdsPricingService(worker, cache, new CreditCurveCache());
        var equity = new EquityTrsPricingService(worker, cache);
        var options = new OptionPricingService(worker);
        var xccy = new XccyPricingService(worker, cache);
        var forward = new FxForwardPricingService(worker, cache);
        var fxSwap = new FxSwapPricingService(worker, cache);
        var ndf = new NdfPricingService(worker, cache);
        var fxOption = new FxOptionPricingService(worker, cache);

        add("curve.ois", "Bootstrap a USD, EUR or GBP OIS curve", OisBootstrapRequest.class,
                curves::presets, curves::bootstrapOis);
        add("curve.cny", "Bootstrap FR007 or Shibor 3M par swaps with decimal rates", ChinaController.CurveRequest.class,
                () -> Arrays.stream(CnySwapCurve.Index.values())
                        .map(i -> new Preset(i.name(), i.name(), china.curveExample(i))).toList(), china::bootstrapCurve);
        add("futures.cgb", "Rank a TS, TF, T or TL basket by implied repo, using prices per CNY 100",
                CgbFutures.Request.class, () -> Arrays.stream(CgbFutures.Contract.values())
                        .map(c -> new Preset(c.name(), c.name(), china.futuresExample(c))).toList(), china::futures);
        add("market.snapshot", "Validate a USD/EUR snapshot and cache it for this process", MarketDataSnapshot.class,
                () -> List.of(new Preset("demo", "USD and EUR", portfolio.example().snapshot())), portfolio::capture);
        add("portfolio.risk", "Revalue a portfolio and calculate scenario P&L", PortfolioRequest.class,
                () -> List.of(new Preset("demo", "Rates and FX", portfolio.example())), portfolio::evaluate);
        add("bond.fixed", "Price a fixed-rate bond and compute risk", FixedRateBondRequest.class,
                bonds::presets, bonds::analyzeFixedRateBond);
        add("bond.frn", "Price a compounded SOFR floating-rate note", FrnRequest.class, frn::presets, frn::analyze);
        add("bond.convertible", "Analyze a convertible bond", ConvertibleAnalyzeRequest.class,
                () -> hybrid.presets().convertibles(), hybrid::analyzeConvertible);
        add("bond.callable", "Analyze a callable or puttable bond", CallableAnalyzeRequest.class,
                () -> hybrid.presets().callables(), hybrid::analyzeCallable);
        add("swap.price", "Price a swap on an embedded curve", SwapAnalyzeRequest.class, swap::presets, swap::analyze);
        add("swap.ois", "Price an overnight indexed swap", OisRequest.class, ois::presets, ois::analyze);
        add("swap.xccy", "Price a cross-currency basis swap", XccyRequest.class, xccy::presets, xccy::analyze);
        add("rates.swaption", "Price a European swaption", EuropeanSwaptionRequest.class,
                swaptions::presets, swaptions::analyze);
        add("rates.capfloor", "Price a compounded SOFR cap or floor", SofrCapFloorRequest.class,
                cap::presets, cap::analyze);
        add("credit.cds", "Analyze a single-name CDS", CdsSingleNameRequest.class, cds::presets, cds::analyze);
        add("equity.trs", "Price an equity total return swap", EquityTrsRequest.class, equity::presets, equity::analyze);
        add("option.vanilla", "Compare European or American option engines", VanillaOptionRequest.class,
                options::presets, options::compareVanillaEngines);
        add("fx.forward", "Price a deliverable FX forward", FxForwardRequest.class, forward::presets, forward::analyze);
        add("fx.swap", "Price an FX swap", FxSwapRequest.class, fxSwap::presets, fxSwap::analyze);
        add("fx.ndf", "Price a non-deliverable forward", NdfRequest.class, ndf::presets, ndf::analyze);
        add("fx.option", "Price a European FX option", FxOptionRequest.class, fxOption::presets, fxOption::analyze);
    }

    private <T> void add(String name, String description, Class<T> type, Supplier<List<?>> presets,
                         Function<T, ?> calculate) {
        if (tools.putIfAbsent(name, new Tool<>(name, description, type, presets, calculate)) != null)
            throw new IllegalStateException("Duplicate tool " + name);
    }

    Collection<Tool<?>> all() { return tools.values(); }

    Tool<?> get(String name) {
        var tool = tools.get(name);
        if (tool == null) throw new IllegalArgumentException("Unknown tool " + name + ". Run jquant list");
        return tool;
    }

    JsonNode presets(Tool<?> tool) {
        return mapper.valueToTree(tool.examples().get());
    }

    JsonNode example(Tool<?> tool, String id) {
        for (JsonNode preset : presets(tool)) {
            if (id != null && !id.equals(preset.path("id").asText())) continue;
            ObjectNode request = (ObjectNode) preset.required("request");
            // These tickets normally take their USD curve from the browser session.
            // Only complete explicit demos. Never inject market data into user requests.
            String slot = switch (tool.name()) {
                case "swap.xccy" -> "domesticCurve";
                case "fx.forward", "fx.swap", "rates.capfloor" -> "usdCurve";
                case "rates.swaption", "credit.cds", "equity.trs" -> "discountCurve";
                default -> null;
            };
            if (slot != null && request.required(slot).isNull())
                request.set(slot, example(get("curve.ois"), "usd-sofr"));
            return request;
        }
        throw new IllegalArgumentException("Unknown preset for " + tool.name() + ". Run jquant describe " + tool.name());
    }

    @Override public void close() { worker.shutdown(); }
}
