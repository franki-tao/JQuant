package jquant.service.api.xccy;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.xccy.dto.XccyPreset;
import jquant.service.api.xccy.dto.XccyRequest;
import jquant.service.api.xccy.dto.XccyResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/xccy")
@Tag(name = "Cross-Currency Basis", description = "USD SOFR / EUR ESTR overnight basis swap, "
        + "constant-notional or mark-to-market, on session USD SOFR and session EUR ESTR curves")
public class XccyController {

    private final XccyPricingService xccyPricingService;

    public XccyController(XccyPricingService xccyPricingService) {
        this.xccyPricingService = xccyPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated XCCY basis swap templates",
            description = "Returns demo tickets. FX spot and basis levels are not live market data; "
                    + "attach the USD SOFR and EUR ESTR session curves before analyzing.")
    public List<XccyPreset> presets() {
        return xccyPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a constant-notional or mark-to-market USD/EUR overnight basis swap",
            description = "Prices on a USD SOFR domestic curve and an EUR ESTR foreign curve, both "
                    + "supplied in the request. mode=CONSTANT_NOTIONAL is the default; "
                    + "mode=MARK_TO_MARKET resets the USD (domestic) leg each period and returns "
                    + "projected FX resets. FX spot is request-local; fair foreign and domestic "
                    + "spreads are returned in decimal rate units.")
    public XccyResponse analyze(@Valid @RequestBody XccyRequest request) {
        return xccyPricingService.analyze(request);
    }
}
