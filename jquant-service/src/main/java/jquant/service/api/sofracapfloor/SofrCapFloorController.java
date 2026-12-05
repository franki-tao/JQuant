package jquant.service.api.sofracapfloor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorPreset;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorRequest;
import jquant.service.api.sofracapfloor.dto.SofrCapFloorResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/sofr-capfloor")
@Tag(name = "SOFR Cap/Floor", description = "Spot-starting USD SOFR compounded Cap/Floor priced with the "
        + "official Black compounding overnight pricer (highly experimental and ad-hoc), not a classic "
        + "Ibor CapFloor")
public class SofrCapFloorController {

    private final SofrCapFloorPricingService sofrCapFloorPricingService;

    public SofrCapFloorController(SofrCapFloorPricingService sofrCapFloorPricingService) {
        this.sofrCapFloorPricingService = sofrCapFloorPricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List curated USD SOFR compounded Cap/Floor templates",
            description = "Returns a demo ticket. The flat Black vol and strike are not live market data; "
                    + "attach the USD SOFR session curve before analyzing.")
    public List<SofrCapFloorPreset> presets() {
        return sofrCapFloorPricingService.presets();
    }

    @PostMapping("/analyze")
    @Operation(summary = "Price a spot-starting USD SOFR compounded Cap/Floor",
            description = "Builds quarterly compounded overnight coupons on the session USD SOFR curve, "
                    + "wraps each coupon in a naked CappedFlooredOvernightIndexedCoupon and prices it with "
                    + "the official BlackCompoundingOvernightIndexedCouponPricer and a flat Black optionlet "
                    + "vol. The start is as-of + 2 US SOFR business days and the end is start + tenor. An "
                    + "omitted strike becomes ATM + 100 bp for a Cap or ATM - 100 bp for a Floor, rounded "
                    + "to 1 bp. The engine is highly experimental and ad-hoc; not a classic Ibor CapFloor.")
    public SofrCapFloorResponse analyze(@Valid @RequestBody SofrCapFloorRequest request) {
        return sofrCapFloorPricingService.analyze(request);
    }
}
