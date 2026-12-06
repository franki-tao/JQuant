package jquant.service.api.ois;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.ois.dto.OisPreset;
import jquant.service.api.ois.dto.OisRequest;
import jquant.service.api.ois.dto.OisResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/ois")
@Tag(name = "OIS", description = "Overnight-indexed swaps on the session USD SOFR or EUR ESTR "
        + "curve. Official MakeOIS / DiscountingSwapEngine. The quote-bootstrap /api/v1/swaps "
        + "API remains available for Swagger clients that submit pillars.")
public class OisController {

    private final OisPricingService oisPricingService;

    public OisController(OisPricingService oisPricingService) {
        this.oisPricingService = oisPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD SOFR / EUR ESTR OIS templates",
            description = "Returns demo tickets. Fixed rates and embedded curve pillars are not "
                    + "live market data. Attach the matching session curve before analyzing on "
                    + "the workbench; the workbench does not copy pillars from the preset.")
    public List<OisPreset> presets() {
        return oisPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price an overnight-indexed swap on a session OIS curve",
            description = "Builds an official OvernightIndexedSwap with MakeOIS and prices it "
                    + "with DiscountingSwapEngine. USD requires USD+SOFR; EUR requires EUR+ESTR. "
                    + "Returns NPV, fair/par rate, parallel IR01, twelve-tenor bucketed IR01, and "
                    + "cashflows. Engine label is exactly \"Discounting\".")
    public OisResponse analyze(@Valid @RequestBody OisRequest request) {
        return oisPricingService.analyze(request);
    }
}
