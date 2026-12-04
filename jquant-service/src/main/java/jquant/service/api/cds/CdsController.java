package jquant.service.api.cds;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.cds.dto.CdsPreset;
import jquant.service.api.cds.dto.CdsSingleNameRequest;
import jquant.service.api.cds.dto.CdsSingleNameResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cds")
@Tag(name = "CDS", description = "Single-name standard CDS pricing on a bootstrapped OIS curve")
public class CdsController {

    private final CdsPricingService cdsPricingService;

    public CdsController(CdsPricingService cdsPricingService) {
        this.cdsPricingService = cdsPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated single-name CDS templates aligned with the yield-curve booth",
            description = "Templates use illustrative demo par-spread levels, not live market data. "
                    + "Attach a session OIS curve before analyzing.")
    public List<CdsPreset> presets() {
        return cdsPricingService.presets();
    }

    @PostMapping("/single-name/analyze")
    @Operation(
            summary = "Price a single-name standard CDS",
            description = "Bootstraps or reuses the submitted OIS curve, bootstraps or reuses a par-spread "
                    + "credit curve (or builds an explicit flat hazard), rebuilds request-local Act/365F "
                    + "discount and hazard curves, and prices the standard CDS with IsdaCdsEngine (default) "
                    + "or MidPointCdsEngine. Returns the ticket echo, NPV, fair spread, fair upfront, premium "
                    + "and default legs, risky PV01, 1 bp par-spread CS01, conventional spread, both curve "
                    + "provenance blocks and the premium cash flows.")
    public CdsSingleNameResponse analyze(@Valid @RequestBody CdsSingleNameRequest request) {
        return cdsPricingService.analyze(request);
    }
}
