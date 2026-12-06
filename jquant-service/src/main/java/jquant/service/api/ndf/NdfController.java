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
@Tag(name = "FX NDF", description = "Cash-settled USD/CNY non-deliverable forward on the "
        + "session USD SOFR curve only; spot and NDF outrights are CNY per USD. China "
        + "holiday tables in the library currently end in 2025.")
public class NdfController {

    private final NdfPricingService ndfPricingService;

    public NdfController(NdfPricingService ndfPricingService) {
        this.ndfPricingService = ndfPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD/CNY NDF templates",
            description = "Returns demo tickets. Spot and NDF outrights are not live market "
                    + "data; the preset embeds a demo USD SOFR curve for API/Swagger clients. "
                    + "Attach the USD SOFR session curve before analyzing on the workbench. "
                    + "China holiday tables currently end in 2025.")
    public List<NdfPreset> presets() {
        return ndfPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a cash-settled USD/CNY NDF",
            description = "Marks the ticket to the requested market NDF outright and discounts "
                    + "the USD cash settlement on the USD SOFR curve (value date, not fixing "
                    + "date). Engine label is exactly \"Cash Settlement\". EUR is not required. "
                    + "Joint calendar is US SOFR + China IB (China holiday tables end in 2025).")
    public NdfResponse analyze(@Valid @RequestBody NdfRequest request) {
        return ndfPricingService.analyze(request);
    }
}
