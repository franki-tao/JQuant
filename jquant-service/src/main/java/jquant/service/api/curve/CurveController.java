package jquant.service.api.curve;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.curve.dto.OisBootstrapResponse;
import jquant.service.api.curve.dto.OisCurvePreset;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/curves")
@Tag(name = "Yield Curves", description = "OIS yield-curve bootstrap from RFR market quotes, with interpolation comparison")
public class CurveController {

    private final CurvePricingService curvePricingService;

    public CurveController(CurvePricingService curvePricingService) {
        this.curvePricingService = curvePricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List USD SOFR, EUR ESTR, and GBP SONIA OIS quote templates",
            description = "Templates use realistic demo quote levels, not live market data.")
    public List<OisCurvePreset> presets() {
        return curvePricingService.presets();
    }

    @PostMapping("/ois/bootstrap")
    @Operation(
            summary = "Bootstrap an OIS yield curve",
            description = "Builds a piecewise OIS curve from the supplied quotes using LogLinear Discount, "
                    + "Cubic Spline (zero-yield, Hyman monotonic natural spline), or Convex Monotone "
                    + "(forward-rate) interpolation. Returns pillar reprices plus dense zero, 3M simple "
                    + "forward, and discount-factor samples.")
    public OisBootstrapResponse bootstrapOis(@Valid @RequestBody OisBootstrapRequest request) {
        return curvePricingService.bootstrapOis(request);
    }
}
