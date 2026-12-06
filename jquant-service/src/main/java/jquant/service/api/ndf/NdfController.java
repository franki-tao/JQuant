package jquant.service.api.ndf;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.ndf.dto.NdfPreset;
import jquant.service.api.ndf.dto.NdfRequest;
import jquant.service.api.ndf.dto.NdfResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fx-ndf")
@Tag(name = "FX NDF", description = "Cash-settled USD NDF on the session USD SOFR curve "
        + "only for USD/CNY, USD/KRW, USD/TWD and USD/BRL. Spot and NDF outrights are "
        + "quote currency per USD. Omitted pair defaults to USD/CNY. Per-pair holiday "
        + "caveats apply (China tables end in 2025; Taiwan tables end in 2026).")
public class NdfController {

    private final NdfPricingService ndfPricingService;

    public NdfController(NdfPricingService ndfPricingService) {
        this.ndfPricingService = ndfPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD NDF templates",
            description = "Returns one demo ticket per supported pair (USD/CNY first). "
                    + "Spot and NDF outrights are illustrative and not a live fix; each "
                    + "preset embeds a demo USD SOFR curve for API/Swagger clients. "
                    + "Attach the USD SOFR session curve before analyzing on the "
                    + "workbench. EUR is not required.")
    public List<NdfPreset> presets() {
        return ndfPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a cash-settled USD NDF",
            description = "Marks the ticket to the requested market NDF outright and "
                    + "discounts the USD cash settlement on the USD SOFR curve (value "
                    + "date, not fixing date). Engine label is exactly \"Cash Settlement\". "
                    + "EUR is not required. Joint calendar is US SOFR + the pair's local "
                    + "calendar. Supported pairs: USD/CNY, USD/KRW, USD/TWD, USD/BRL.")
    public NdfResponse analyze(@Valid @RequestBody NdfRequest request) {
        return ndfPricingService.analyze(request);
    }
}
