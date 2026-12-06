package jquant.service.api.fxforward;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.fxforward.dto.FxForwardPreset;
import jquant.service.api.fxforward.dto.FxForwardRequest;
import jquant.service.api.fxforward.dto.FxForwardResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fx-forward")
@Tag(name = "FX Forward", description = "Outright USD/EUR FX forward on the session USD SOFR curve "
        + "and a session EUR ESTR curve; spot, contracted and fair forwards are USD per EUR")
public class FxForwardController {

    private final FxForwardPricingService fxForwardPricingService;

    public FxForwardController(FxForwardPricingService fxForwardPricingService) {
        this.fxForwardPricingService = fxForwardPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD/EUR FX forward templates",
            description = "Returns demo tickets. FX spot and contracted forwards are not live market "
                    + "data; attach the USD SOFR and EUR ESTR session curves before analyzing.")
    public List<FxForwardPreset> presets() {
        return fxForwardPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price an outright USD/EUR FX forward",
            description = "Prices on the session USD SOFR curve and the request EUR ESTR curve "
                    + "(workbench session or embedded demo for API/Swagger clients). Official source = EUR and target = USD, so spot, contracted and "
                    + "fair forwards are USD per EUR; NPV is returned in USD (book) and EUR. The spot "
                    + "date is T+2 and the value date is spot + tenor on the joint US SOFR / TARGET "
                    + "calendar.")
    public FxForwardResponse analyze(@Valid @RequestBody FxForwardRequest request) {
        return fxForwardPricingService.analyze(request);
    }
}
