package jquant.service.api.fxoption;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.fxoption.dto.FxOptionPreset;
import jquant.service.api.fxoption.dto.FxOptionRequest;
import jquant.service.api.fxoption.dto.FxOptionResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fx-option")
@Tag(name = "FX Option", description = "USD/EUR European FX option (Garman–Kohlhagen) on the "
        + "session USD SOFR and EUR ESTR curves; spot and strike are USD per EUR")
public class FxOptionController {

    private final FxOptionPricingService fxOptionPricingService;

    public FxOptionController(FxOptionPricingService fxOptionPricingService) {
        this.fxOptionPricingService = fxOptionPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD/EUR FX option templates",
            description = "Returns demo tickets. Spot, strike and vol are not live market data; "
                    + "attach the USD SOFR and EUR ESTR session curves before analyzing.")
    public List<FxOptionPreset> presets() {
        return fxOptionPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a USD/EUR European FX option",
            description = "Prices with GarmanKohlagenProcess + AnalyticEuropeanEngine against the "
                    + "session USD SOFR (domestic) and EUR ESTR (foreign) curves. Delivery matches "
                    + "the FX Forward value date; expiry is two joint-calendar business days before "
                    + "delivery. Side BUY/SELL refers to the option.")
    public FxOptionResponse analyze(@Valid @RequestBody FxOptionRequest request) {
        return fxOptionPricingService.analyze(request);
    }
}
