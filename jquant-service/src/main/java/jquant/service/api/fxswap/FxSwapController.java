package jquant.service.api.fxswap;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.fxswap.dto.FxSwapPreset;
import jquant.service.api.fxswap.dto.FxSwapRequest;
import jquant.service.api.fxswap.dto.FxSwapResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fx-swap")
@Tag(name = "FX Swap", description = "Spot-starting USD/EUR FX swap on the session USD SOFR curve "
        + "and a session EUR ESTR curve; priced as two official FxForwards (near + far), "
        + "not FxSwapRateHelper. Spot, outrights and swap points are USD per EUR")
public class FxSwapController {

    private final FxSwapPricingService fxSwapPricingService;

    public FxSwapController(FxSwapPricingService fxSwapPricingService) {
        this.fxSwapPricingService = fxSwapPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated spot-starting USD/EUR FX swap templates",
            description = "Returns demo tickets. FX spot, swap points and outrights are not live "
                    + "market data; attach the USD SOFR and EUR ESTR session curves before analyzing.")
    public List<FxSwapPreset> presets() {
        return fxSwapPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a spot-starting USD/EUR FX swap",
            description = "Prices as two official FxForward instruments (near + far) with opposite "
                    + "sides and the same EUR source notional, on the session USD SOFR curve and the "
                    + "request EUR ESTR curve (workbench session or embedded demo for API/Swagger clients). Official source = EUR and target "
                    + "= USD, so spot, outrights and swap points are USD per EUR; NPV is returned in "
                    + "USD (book) and EUR, with near and far leg contributions. The spot date is T+2, "
                    + "near = spot and far = spot + far tenor on the joint US SOFR / TARGET calendar. "
                    + "FxSwapRateHelper is not used as the ticket pricer.")
    public FxSwapResponse analyze(@Valid @RequestBody FxSwapRequest request) {
        return fxSwapPricingService.analyze(request);
    }
}
