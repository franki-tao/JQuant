package jquant.service.api.china;

import io.swagger.v3.oas.annotations.tags.Tag;
import jquant.china.CgbFutures;
import jquant.china.CnySwapCurve;
import jquant.service.execution.QuantExecutionGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static jquant.china.CgbFutures.*;
import static jquant.china.CnySwapCurve.*;
import static java.time.LocalDate.parse;

@RestController
@RequestMapping("/api/v1/china")
@Tag(name = "CNY curves and government bond futures")
public class ChinaController {
    private final QuantExecutionGuard guard;

    public ChinaController(QuantExecutionGuard guard) {
        this.guard = guard;
    }

    public record CurveRequest(LocalDate tradeDate, Index index, List<Quote> quotes) {}

    @PostMapping("/curves/bootstrap")
    public CnySwapCurve.Report bootstrapCurve(@RequestBody CurveRequest input) {
        return guard.execute(() -> bootstrap(input.tradeDate, input.index, input.quotes).report());
    }

    @PostMapping("/futures/analyze")
    public CgbFutures.Report futures(@RequestBody CgbFutures.Request input) {
        return guard.execute(() -> analyze(input));
    }

    @GetMapping("/curves/example")
    public CurveRequest curveExample(@RequestParam(defaultValue = "FR007") Index index) {
        var quotes = index == Index.FR007
                ? List.of(new Quote(1, .0141), new Quote(3, .0143), new Quote(6, .0145),
                    new Quote(9, .0147), new Quote(12, .0149), new Quote(24, .0155),
                    new Quote(36, .0161), new Quote(60, .0173), new Quote(84, .0182), new Quote(120, .0193))
                : List.of(new Quote(6, .0158), new Quote(9, .0160), new Quote(12, .0162),
                    new Quote(24, .0168), new Quote(36, .0173), new Quote(60, .0185),
                    new Quote(84, .0194), new Quote(120, .0205));
        return new CurveRequest(parse("2026-05-18"), index, quotes);
    }

    @GetMapping("/futures/example")
    public CgbFutures.Request futuresExample(@RequestParam(defaultValue = "T") Contract contract) {
        List<Bond> basket = switch (contract) {
            case TS -> List.of(
                    new Bond("TS-A", parse("2025-03-15"), parse("2028-03-15"), .016, 1, 100.21),
                    new Bond("TS-B", parse("2026-04-20"), parse("2028-04-20"), .015, 1, 100.10));
            case TF -> List.of(
                    new Bond("260008", parse("2026-04-15"), parse("2031-04-15"), .015, 1, 99.82),
                    new Bond("TF-B", parse("2025-11-10"), parse("2030-11-10"), .017, 1, 100.61));
            case T -> List.of(
                    new Bond("260005", parse("2026-02-25"), parse("2036-02-25"), .0175, 2, 99.71),
                    new Bond("T-B", parse("2025-06-10"), parse("2035-06-10"), .018, 2, 100.51),
                    new Bond("T-C", parse("2024-09-15"), parse("2034-09-15"), .021, 2, 103.12));
            case TL -> List.of(
                    new Bond("TL-A", parse("2025-10-20"), parse("2055-10-20"), .022, 2, 100.65),
                    new Bond("TL-B", parse("2024-04-15"), parse("2054-04-15"), .025, 2, 107.45));
        };
        double price = switch (contract) {
            case TS -> 102.93;
            case TF -> 106.93;
            case T -> 111.32;
            case TL -> 119.08;
        };
        return new CgbFutures.Request(contract, parse("2026-05-18"), parse("2026-06-12"), price, .014, basket);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> invalidExample(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest().body(Map.of("message", "Unknown example " + ex.getName()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> invalidJson(HttpMessageNotReadableException ex) {
        String reason = ex.getMostSpecificCause() instanceof IllegalArgumentException cause
                ? cause.getMessage() : "Check CNY input dates, contract, index and numeric fields";
        return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(reason)));
    }
}
