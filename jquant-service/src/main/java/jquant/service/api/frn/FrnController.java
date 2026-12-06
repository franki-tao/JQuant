package jquant.service.api.frn;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.frn.dto.FrnPreset;
import jquant.service.api.frn.dto.FrnRequest;
import jquant.service.api.frn.dto.FrnResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/frn")
@Tag(name = "FRN", description = "USD SOFR compounded-in-arrears floating-rate notes on the "
        + "session USD SOFR curve. Assembled from OvernightLeg + Bond + DiscountingBondEngine. "
        + "The fixed-rate /api/v1/bonds API is unchanged.")
public class FrnController {

    private final FrnPricingService frnPricingService;

    public FrnController(FrnPricingService frnPricingService) {
        this.frnPricingService = frnPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD SOFR FRN templates",
            description = "Returns demo tickets. Spreads and embedded curve pillars are not "
                    + "live market data. Attach the USD SOFR session curve before analyzing "
                    + "on the workbench; the workbench does not copy pillars from the preset.")
    public List<FrnPreset> presets() {
        return frnPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a USD SOFR compounded FRN on the session OIS curve",
            description = "Builds an OvernightLeg with ARRC-style lookback/observation shift, "
                    + "wraps it in Bond (redemption appended), and prices with "
                    + "DiscountingBondEngine. Returns dirty/clean prices, money NPV "
                    + "(settlement value), fair spread, parallel IR01, and twelve-tenor "
                    + "bucketed IR01. Engine label is exactly \"Discounting\".")
    public FrnResponse analyze(@Valid @RequestBody FrnRequest request) {
        return frnPricingService.analyze(request);
    }
}
