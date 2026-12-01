package jquant.service.api.cbond;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jquant.service.api.cbond.dto.CallableAnalyzeRequest;
import jquant.service.api.cbond.dto.CallableAnalyzeResponse;
import jquant.service.api.cbond.dto.ConvertibleAnalyzeRequest;
import jquant.service.api.cbond.dto.ConvertibleAnalyzeResponse;
import jquant.service.api.cbond.dto.HybridBondPresets;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cbonds")
@Tag(name = "Convertible & Callable Bonds",
        description = "Convertible three-line profiles and callable-bond OAS / effective risk / yield cap charts")
public class ConvertibleBondController {

    private final ConvertibleBondPricingService pricingService;

    public ConvertibleBondController(ConvertibleBondPricingService pricingService) {
        this.pricingService = pricingService;
    }

    @GetMapping("/presets")
    @Operation(summary = "List official-style convertible and callable bond templates",
            description = "Templates follow ConvertibleBondTest CommonVars and CallableBondTest cached / OAS setups.")
    public HybridBondPresets presets() {
        return pricingService.presets();
    }

    @PostMapping("/convertible/analyze")
    @Operation(
            summary = "Analyze a convertible fixed-coupon bond",
            description = "Prices ConvertibleFixedCouponBond with BinomialConvertibleEngine "
                    + "(Tsiveriotis-Fernandes) on a grid of underlying spots. Returns the theoretical "
                    + "convertible value, the pure-debt bond floor (DiscountingBondEngine on a "
                    + "ForwardSpreadedTermStructure of the risk-free curve plus credit spread), and "
                    + "conversion parity = conversionRatio × spot per 100 face.")
    public ConvertibleAnalyzeResponse analyzeConvertible(
            @Valid @RequestBody ConvertibleAnalyzeRequest request) {
        return pricingService.analyzeConvertible(request);
    }

    @PostMapping("/callable/analyze")
    @Operation(
            summary = "Analyze a callable or puttable fixed-rate bond",
            description = "Prices CallableFixedRateBond with TreeCallableFixedRateBondEngine under a "
                    + "Hull-White short-rate model. Returns official OAS, effective duration and "
                    + "effective convexity, plus a callable vs option-free clean-price profile over a "
                    + "flat-yield grid that shows the call cap / negative convexity.")
    public CallableAnalyzeResponse analyzeCallable(
            @Valid @RequestBody CallableAnalyzeRequest request) {
        return pricingService.analyzeCallable(request);
    }
}
