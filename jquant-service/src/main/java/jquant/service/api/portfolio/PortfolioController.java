package jquant.service.api.portfolio;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jquant.portfolio.MarketDataSnapshot;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Portfolio risk")
public class PortfolioController {
    private final PortfolioService service;

    public PortfolioController(PortfolioService service) {
        this.service = service;
    }

    @PostMapping("/market/snapshots")
    @Operation(summary = "Validate, bootstrap and capture replayable market inputs")
    public PortfolioService.Capture capture(@RequestBody MarketDataSnapshot snapshot) {
        return service.capture(snapshot);
    }

    @GetMapping("/market/snapshots/{id}")
    public PortfolioService.Capture lookup(@PathVariable String id) {
        return service.lookup(id);
    }

    @GetMapping("/portfolios/example")
    public PortfolioRequest example() {
        return service.example();
    }

    @PostMapping("/portfolios/risk")
    @Operation(summary = "Revalue signed positions under shared curve, FX and volatility shocks")
    public PortfolioService.Report risk(@RequestBody PortfolioRequest request) {
        return service.evaluate(request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> invalidInput(HttpMessageNotReadableException ex) {
        String message = ex.getMostSpecificCause() instanceof IllegalArgumentException cause
                ? cause.getMessage() : "Invalid portfolio JSON, dates, currency or trade type";
        return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(message)));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> missingSnapshot(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message", String.valueOf(ex.getReason())));
    }
}
