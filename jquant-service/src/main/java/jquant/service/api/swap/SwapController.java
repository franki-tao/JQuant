package jquant.service.api.swap;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.swap.dto.SwapAnalyzeRequest;
import jquant.service.api.swap.dto.SwapAnalyzeResponse;
import jquant.service.api.swap.dto.SwapPreset;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/swaps")
@Tag(name = "Interest Rate Swaps", description = "OIS and single-curve vanilla IRS pricing on a bootstrapped OIS curve")
public class SwapController {

    private final SwapPricingService swapPricingService;

    public SwapController(SwapPricingService swapPricingService) {
        this.swapPricingService = swapPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated OIS and single-curve IRS templates aligned with the yield-curve booth",
            description = "Templates reuse the USD SOFR, EUR ESTR, and GBP SONIA demo quote levels, not live market data.")
    public List<SwapPreset> presets() {
        return swapPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(
            summary = "Price an OIS or single-curve vanilla IRS",
            description = "Bootstraps the submitted OIS quotes, then prices an overnight-indexed swap or a "
                    + "fixed-vs-Ibor vanilla IRS with official DiscountingSwapEngine. Vanilla IRS uses an honest "
                    + "single-curve mode: the floating leg is forecast on the same OIS/RFR curve used for "
                    + "discounting, not a separate Ibor forwarding curve. Returns NPV, fair/par rate, "
                    + "central parallel-quote DV01, and remaining cashflows.")
    public SwapAnalyzeResponse analyze(@Valid @RequestBody SwapAnalyzeRequest request) {
        return swapPricingService.analyze(request);
    }
}
