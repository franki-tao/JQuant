package jquant.service.api.swaption;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.swaption.dto.EuropeanSwaptionRequest;
import jquant.service.api.swaption.dto.EuropeanSwaptionResponse;
import jquant.service.api.swaption.dto.SwaptionPreset;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/swaptions")
@Tag(name = "Swaptions", description = "European OIS swaption pricing on a bootstrapped OIS curve")
public class SwaptionController {

    private final SwaptionPricingService swaptionPricingService;

    public SwaptionController(SwaptionPricingService swaptionPricingService) {
        this.swaptionPricingService = swaptionPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated European swaption templates aligned with the yield-curve booth",
            description = "Templates use illustrative demo volatility levels, not live market data. "
                    + "Attach a session OIS curve before analyzing.")
    public List<SwaptionPreset> presets() {
        return swaptionPricingService.presets();
    }

    @PostMapping("/european/analyze")
    @Operation(
            summary = "Price a European OIS swaption",
            description = "Bootstraps or reuses the submitted OIS curve, resolves an ATM normal/shifted-lognormal "
                    + "volatility matrix (or an explicit constant vol), builds the official forward-starting OIS and "
                    + "European exercise, and prices with BachelierSwaptionEngine or BlackSwaptionEngine. Returns the "
                    + "ticket echo, NPV, annuity, ATM forward, interpolated input volatility, analytic vega and delta, "
                    + "vol provenance, and the underlying fixed/overnight cashflows. The curve is used for both "
                    + "discounting and forecasting (single-curve mode); the volatility matrix is ATM only and has no "
                    + "strike/smile dimension.")
    public EuropeanSwaptionResponse analyze(@Valid @RequestBody EuropeanSwaptionRequest request) {
        return swaptionPricingService.analyze(request);
    }
}
