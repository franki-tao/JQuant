package jquant.service.api.equitytrs;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.equitytrs.dto.EquityTrsPreset;
import jquant.service.api.equitytrs.dto.EquityTrsRequest;
import jquant.service.api.equitytrs.dto.EquityTrsResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/equity-trs")
@Tag(name = "Equity TRS", description = "Equity total-return swap pricing on a bootstrapped OIS curve")
public class EquityTrsController {

    private final EquityTrsPricingService equityTrsPricingService;

    public EquityTrsController(EquityTrsPricingService equityTrsPricingService) {
        this.equityTrsPricingService = equityTrsPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated equity total-return swap templates aligned with the yield-curve booth",
            description = "Templates use illustrative demo spot and dividend levels, not live market data. "
                    + "Attach a session OIS curve before analyzing.")
    public List<EquityTrsPreset> presets() {
        return equityTrsPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(
            summary = "Price an equity total-return swap",
            description = "Bootstraps or reuses the submitted OIS curve, rebuilds the request-local equity "
                    + "spot, a one-node dividend curve and an EquityIndex on the pricing worker, then prices "
                    + "the TRS with compounding SOFR funding and a DiscountingMultiLegSwapEngine. The same "
                    + "OIS curve is used for discounting, overnight funding and the equity interest / repo "
                    + "curve. Returns the ticket echo, NPV, both leg NPVs, fair margin, start/end equity "
                    + "levels and their sources, implied equity return, both cash-flow tables and the OIS / "
                    + "equity provenance.")
    public EquityTrsResponse analyze(@Valid @RequestBody EquityTrsRequest request) {
        return equityTrsPricingService.analyze(request);
    }
}
