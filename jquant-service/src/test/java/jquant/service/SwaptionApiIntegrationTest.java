package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.swaption.SwaptionVolCache;
import jquant.service.api.swaption.SwaptionVolSpec;
import jquant.service.execution.QuantExecutionGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SwaptionApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-sofr-atm-normal-demo";
    private static final double DEMO_5Y_10Y_VOL = 0.0090;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OisCurveCache oisCurveCache;

    @Autowired
    private SwaptionVolCache swaptionVolCache;

    @Autowired
    private QuantExecutionGuard executionGuard;

    @BeforeEach
    void clearCaches() {
        oisCurveCache.clear();
        swaptionVolCache.clear();
    }

    @Test
    void healthListsSwaptionsAfterExistingModules() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.modules[3]").value("convertibles"))
                .andExpect(jsonPath("$.modules[5]").value("swaptions"));
    }

    @Test
    void demoPresetIsClearlyDemoAndCarriesTheNormalAtmGrid() throws Exception {
        mockMvc.perform(get("/api/v1/swaptions/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].volMode").value("ATM_MATRIX"))
                .andExpect(jsonPath("$[0].volatilityType").value("NORMAL"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.side").value("PAYER"))
                .andExpect(jsonPath("$[0].request.optionTenor").value("5Y"))
                .andExpect(jsonPath("$[0].request.swapTenor").value("10Y"))
                .andExpect(jsonPath("$[0].request.notional").value(10_000_000.0))
                .andExpect(jsonPath("$[0].request.discountCurve").doesNotExist())
                .andExpect(jsonPath("$[0].request.volSurface.optionTenors.length()").value(9))
                .andExpect(jsonPath("$[0].request.volSurface.swapTenors.length()").value(9))
                .andExpect(jsonPath("$[0].request.volSurface.volatilities.length()").value(9))
                .andExpect(jsonPath("$[0].request.volSurface.volatilities[6][5]").value(DEMO_5Y_10Y_VOL));
    }

    @Test
    void atm5y10yPayerPricesWithInternalConsistency() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("side").asText()).isEqualTo("PAYER");
        assertThat(response.path("notional").asDouble()).isEqualTo(10_000_000.0);
        assertThat(response.path("optionTenor").asText()).isEqualTo("5Y");
        assertThat(response.path("swapTenor").asText()).isEqualTo("10Y");
        assertThat(response.path("exerciseDate").asText()).isEqualTo("2031-12-01");
        assertThat(response.path("swapStartDate").asText()).isEqualTo("2031-12-03");
        assertThat(response.path("swapMaturityDate").asText()).startsWith("2041-12-");

        assertThat(response.path("volMode").asText()).isEqualTo("ATM_MATRIX");
        assertThat(response.path("volatilityType").asText()).isEqualTo("NORMAL");
        assertThat(response.path("engine").asText()).isEqualTo("BachelierSwaptionEngine");
        assertThat(response.path("settlementType").asText()).isEqualTo("Physical");
        assertThat(response.path("settlementMethod").asText()).isEqualTo("PhysicalOTC");

        assertThat(response.path("npv").asDouble()).isGreaterThan(0.0).isFinite();
        assertThat(response.path("underlyingSwapNpv").asDouble()).isFinite();
        assertThat(response.path("annuity").asDouble()).isGreaterThan(0.0);
        assertThat(response.path("vega").asDouble()).isGreaterThan(0.0);
        double ir01 = response.path("ir01").asDouble();
        assertThat(ir01).isFinite();
        assertThat(ir01).isNotEqualTo(0.0);
        JsonNode buckets = response.path("bucketedIr01");
        assertThat(buckets.isArray()).isTrue();
        assertThat(buckets.size()).isEqualTo(12);
        boolean anyNonZero = false;
        for (JsonNode row : buckets) {
            assertThat(row.path("ir01").asDouble()).isFinite();
            if (Math.abs(row.path("ir01").asDouble()) > 1.0e-8) {
                anyNonZero = true;
            }
        }
        assertThat(anyNonZero).isTrue();
        assertThat(response.path("atmForward").asDouble()).isBetween(0.005, 0.10);
        assertThat(response.path("timeToExpiry").asDouble()).isCloseTo(5.0, within(0.05));
        assertThat(response.path("swapLength").asDouble()).isCloseTo(10.0, within(0.05));
        assertThat(response.path("elapsedMs").asDouble()).isGreaterThanOrEqualTo(0.0);

        // 5Y x 10Y is an exact node: the ATM-normal interpolated input vol is 90 bp.
        assertThat(response.path("interpolatedVolatility").asDouble())
                .isCloseTo(DEMO_5Y_10Y_VOL, within(1.0e-12));
        assertThat(response.path("interpolatedVolatilityBps").asDouble())
                .isCloseTo(90.0, within(1.0e-9));

        // Omitted strike means ATM: the engine's strike is the fair forward.
        assertThat(response.path("strikeWasAtm").asBoolean()).isTrue();
        assertThat(response.path("strike").asDouble())
                .isCloseTo(response.path("atmForward").asDouble(), within(1.0e-12));

        JsonNode curve = response.path("discountCurve");
        assertThat(curve.path("currency").asText()).isEqualTo("USD");
        assertThat(curve.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(curve.path("curveEnd").asText()).isNotBlank();
        assertThat(curve.path("curveReused").asBoolean()).isFalse();

        JsonNode vol = response.path("volSurface");
        assertThat(vol.path("currency").asText()).isEqualTo("USD");
        assertThat(vol.path("volatilityType").asText()).isEqualTo("NORMAL");
        assertThat(vol.path("interpolation").asText()).isEqualTo("BILINEAR");
        assertThat(vol.path("dayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(vol.path("calendar").asText()).isEqualTo("US_SOFR");
        assertThat(vol.path("gridSize").asInt()).isEqualTo(81);
        assertThat(vol.path("optionTenors").size()).isEqualTo(9);
        assertThat(vol.path("swapTenors").size()).isEqualTo(9);
        assertThat(vol.path("flatExtrapolation").asBoolean()).isFalse();
        assertThat(vol.path("volReused").asBoolean()).isFalse();
        assertThat(vol.path("lookup").path("exactNode").asBoolean()).isTrue();
        assertThat(vol.path("lookup").path("interpolation").asText()).isEqualTo("EXACT_NODE");
        assertThat(vol.path("lookup").path("volatility").asDouble())
                .isCloseTo(DEMO_5Y_10Y_VOL, within(1.0e-12));
        assertThat(vol.path("quotes").size()).isEqualTo(81);
        long pricedCells = 0;
        for (JsonNode quote : vol.path("quotes")) {
            if (quote.path("pricedCell").asBoolean()) {
                pricedCells++;
                assertThat(quote.path("optionTenor").asText()).isEqualTo("5Y");
                assertThat(quote.path("swapTenor").asText()).isEqualTo("10Y");
                assertThat(quote.path("volatility").asDouble()).isCloseTo(DEMO_5Y_10Y_VOL, within(1.0e-15));
            }
        }
        assertThat(pricedCells).isEqualTo(1);
        assertThat(response.path("marketPremium").isNull()).isTrue();
        assertThat(response.path("impliedVolatility").isNull()).isTrue();
        assertThat(response.path("impliedVolatilityBps").isNull()).isTrue();

        assertCashflowsMatchUnderlyingSwap(response);
    }

    @Test
    void evaluationDatesMustAgree() throws Exception {
        ObjectNode surfaceMismatch = demoRequest();
        ((ObjectNode) surfaceMismatch.path("volSurface")).put("evaluationDate", "2026-11-30");
        expectBadRequest(surfaceMismatch, "volSurface.evaluationDate");

        ObjectNode curveMismatch = demoRequest();
        ((ObjectNode) curveMismatch.path("discountCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(curveMismatch, "discountCurve.evaluationDate");

        ObjectNode ticketMismatch = demoRequest();
        ticketMismatch.put("evaluationDate", "2026-12-02");
        expectBadRequest(ticketMismatch, "evaluationDate");
    }

    @Test
    void missingCurveOrAtmMatrixIsRejected() throws Exception {
        ObjectNode missingCurve = demoRequest();
        missingCurve.putNull("discountCurve");
        expectBadRequest(missingCurve, "discountCurve is required");

        ObjectNode missingMatrix = demoRequest();
        missingMatrix.putNull("volSurface");
        expectBadRequest(missingMatrix, "volSurface is required");

        ObjectNode incomplete = demoRequest();
        ObjectNode surface = (ObjectNode) incomplete.path("volSurface");
        surface.putNull("volatilities");
        surface.putArray("quotes").addObject()
                .put("optionTenor", "5Y").put("swapTenor", "10Y").put("volatility", 0.009);
        expectBadRequest(incomplete, "incomplete ATM vol matrix");
    }

    @Test
    void constantVolatilityModePricesWithoutCachingAGrid() throws Exception {
        ObjectNode request = demoRequest();
        request.put("volMode", "CONSTANT");
        request.put("constantVolatility", 0.009);
        request.putNull("volSurface");

        JsonNode response = analyze(request);
        assertThat(response.path("volMode").asText()).isEqualTo("CONSTANT");
        assertThat(response.path("volatilityType").asText()).isEqualTo("NORMAL");
        assertThat(response.path("engine").asText()).isEqualTo("BachelierSwaptionEngine");
        assertThat(response.path("npv").asDouble()).isGreaterThan(0.0);
        assertThat(response.path("interpolatedVolatility").asDouble()).isCloseTo(0.009, within(1.0e-15));
        assertThat(response.path("volSurface").path("interpolation").asText()).isEqualTo("CONSTANT");
        assertThat(response.path("volSurface").path("volReused").asBoolean()).isFalse();
        assertThat(response.path("volSurface").path("lookup").path("interpolation").asText())
                .isEqualTo("CONSTANT");

        ObjectNode withoutVol = demoRequest();
        withoutVol.put("volMode", "CONSTANT");
        withoutVol.putNull("volSurface");
        withoutVol.putNull("constantVolatility");
        expectBadRequest(withoutVol, "constantVolatility is required");
    }

    @Test
    void quoteListGridPricesAndFillsTheDenseMatrix() throws Exception {
        ObjectNode request = demoRequest();
        ObjectNode surface = (ObjectNode) request.path("volSurface");
        surface.putArray("optionTenors").add("1Y").add("2Y");
        surface.putArray("swapTenors").add("1Y").add("2Y");
        surface.putNull("volatilities");
        ArrayNode quotes = surface.putArray("quotes");
        quotes.addObject().put("optionTenor", "1Y").put("swapTenor", "1Y").put("volatility", 0.0095);
        quotes.addObject().put("optionTenor", "1Y").put("swapTenor", "2Y").put("volatility", 0.0100);
        quotes.addObject().put("optionTenor", "2Y").put("swapTenor", "1Y").put("volatility", 0.0105);
        quotes.addObject().put("optionTenor", "2Y").put("swapTenor", "2Y").put("volatility", 0.0110);
        request.put("optionTenor", "1Y");
        request.put("swapTenor", "2Y");

        JsonNode response = analyze(request);
        assertThat(response.path("volSurface").path("gridSize").asInt()).isEqualTo(4);
        assertThat(response.path("volSurface").path("lookup").path("exactNode").asBoolean()).isTrue();
        assertThat(response.path("interpolatedVolatility").asDouble()).isCloseTo(0.0100, within(1.0e-12));
        assertThat(response.path("volSurface").path("quotes").size()).isEqualTo(4);
    }

    @Test
    void curveAndVolCachesAreReusedAndQuoteChangesMiss() throws Exception {
        ObjectNode request = demoRequest();
        JsonNode first = analyze(request);
        assertThat(first.path("discountCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(first.path("volSurface").path("volReused").asBoolean()).isFalse();

        JsonNode second = analyze(demoRequest());
        assertThat(second.path("discountCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("volSurface").path("volReused").asBoolean()).isTrue();
        assertThat(second.path("npv").asDouble())
                .isCloseTo(first.path("npv").asDouble(), within(1.0e-9));
        assertThat(oisCurveCache.size()).isEqualTo(1);
        assertThat(swaptionVolCache.size()).isEqualTo(1);

        ObjectNode bumped = demoRequest();
        ArrayNode matrix = (ArrayNode) bumped.path("volSurface").path("volatilities");
        ((ArrayNode) matrix.get(6)).set(5, objectMapper.getNodeFactory().numberNode(0.0095));
        JsonNode bumpedResponse = analyze(bumped);
        assertThat(bumpedResponse.path("discountCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(bumpedResponse.path("volSurface").path("volReused").asBoolean()).isFalse();
        assertThat(bumpedResponse.path("interpolatedVolatility").asDouble())
                .isCloseTo(0.0095, within(1.0e-12));
        assertThat(bumpedResponse.path("npv").asDouble())
                .isGreaterThan(first.path("npv").asDouble());
        assertThat(oisCurveCache.size()).isEqualTo(1);
        assertThat(swaptionVolCache.size()).isEqualTo(2);

        JsonNode bumpedAgain = analyze(bumped);
        assertThat(bumpedAgain.path("volSurface").path("volReused").asBoolean()).isTrue();
        assertThat(bumpedAgain.path("npv").asDouble())
                .isCloseTo(bumpedResponse.path("npv").asDouble(), within(1.0e-9));
        assertThat(swaptionVolCache.size()).isEqualTo(2);
    }

    @Test
    void resolveUncachedNeverEntersTheLru() {
        SwaptionVolSpec spec = new SwaptionVolSpec(
                LocalDate.of(2026, 12, 1),
                "USD",
                "NORMAL",
                "BILINEAR",
                "ACT_365F",
                "US_SOFR",
                "MODIFIED_FOLLOWING",
                List.of("1Y", "2Y"),
                List.of("1Y", "2Y"),
                new double[][]{{0.0090, 0.0095}, {0.0100, 0.0105}},
                null,
                false,
                false);

        executionGuard.execute(() -> {
            assertThat(swaptionVolCache.size()).isZero();
            SwaptionVolCache.ResolvedVol uncached = swaptionVolCache.resolveUncached(spec);
            assertThat(uncached.reused()).isFalse();
            assertThat(swaptionVolCache.size()).isZero();

            SwaptionVolCache.ResolvedVol miss = swaptionVolCache.resolve(spec);
            assertThat(miss.reused()).isFalse();
            assertThat(swaptionVolCache.size()).isEqualTo(1);

            SwaptionVolCache.ResolvedVol hit = swaptionVolCache.resolve(spec);
            assertThat(hit.reused()).isTrue();
            assertThat(swaptionVolCache.size()).isEqualTo(1);

            swaptionVolCache.resolveUncached(spec);
            assertThat(swaptionVolCache.size()).isEqualTo(1);
            return null;
        });
    }

    @Test
    void payerAndReceiverFlipDeltaAndUnderlyingSwapSign() throws Exception {
        ObjectNode payerRequest = demoRequest();
        payerRequest.put("strike", 0.02);
        JsonNode payer = analyze(payerRequest);

        ObjectNode receiverRequest = demoRequest();
        receiverRequest.put("strike", 0.02);
        receiverRequest.put("side", "RECEIVER");
        JsonNode receiver = analyze(receiverRequest);

        assertThat(payer.path("strikeWasAtm").asBoolean()).isFalse();
        assertThat(receiver.path("strikeWasAtm").asBoolean()).isFalse();
        assertThat(payer.path("strike").asDouble()).isCloseTo(0.02, within(1.0e-15));

        assertThat(payer.path("delta").asDouble()).isGreaterThan(0.0);
        assertThat(receiver.path("delta").asDouble()).isLessThan(0.0);
        // Forward-delta parity at the same strike: payer delta - receiver delta = annuity.
        assertThat(payer.path("delta").asDouble() - receiver.path("delta").asDouble())
                .isCloseTo(payer.path("annuity").asDouble(),
                        within(Math.abs(payer.path("annuity").asDouble()) * 1.0e-9));

        // Swaption NPVs are option prices, so both stay non-negative; the
        // payer/receiver sign flip is visible in delta and the underlying swap NPV.
        assertThat(payer.path("npv").asDouble()).isGreaterThan(0.0);
        assertThat(receiver.path("npv").asDouble()).isGreaterThan(0.0);
        assertThat(payer.path("underlyingSwapNpv").asDouble()).isGreaterThan(0.0);
        assertThat(receiver.path("underlyingSwapNpv").asDouble()).isLessThan(0.0);

        // Put-call parity at the same strike: payer - receiver = underlying payer swap NPV.
        assertThat(payer.path("npv").asDouble() - receiver.path("npv").asDouble())
                .isCloseTo(payer.path("underlyingSwapNpv").asDouble(), within(1.0));
        assertThat(payer.path("annuity").asDouble())
                .isCloseTo(receiver.path("annuity").asDouble(),
                        within(Math.abs(payer.path("annuity").asDouble()) * 1.0e-12));
    }

    @Test
    void outOfGridOptionTenorRequiresFlatExtrapolation() throws Exception {
        ObjectNode strict = demoRequest();
        strict.put("optionTenor", "12Y");
        expectBadRequest(strict, "outside the vol grid");

        ObjectNode flat = demoRequest();
        flat.put("optionTenor", "12Y");
        ((ObjectNode) flat.path("volSurface")).put("flatExtrapolation", true);
        JsonNode response = analyze(flat);
        assertThat(response.path("volSurface").path("flatExtrapolation").asBoolean()).isTrue();
        assertThat(response.path("volSurface").path("lookup").path("interpolation").asText())
                .isEqualTo("FLAT_EXTRAPOLATION");
        // Flat extrapolation holds the last option slice (10Y row) at 10Y swap: 86 bp.
        assertThat(response.path("interpolatedVolatility").asDouble())
                .isCloseTo(0.0086, within(1.0e-12));
        assertThat(response.path("npv").asDouble()).isGreaterThan(0.0);
    }

    @Test
    void marketPremiumRunsTheOfficialSolverBackToTheInputVol() throws Exception {
        JsonNode baseline = analyze(demoRequest());
        double premium = baseline.path("npv").asDouble();

        ObjectNode withPremium = demoRequest();
        withPremium.put("marketPremium", premium);
        JsonNode solved = analyze(withPremium);

        assertThat(solved.path("marketPremium").asDouble()).isCloseTo(premium, within(1.0e-9));
        assertThat(solved.path("impliedVolatility").isNull()).isFalse();
        assertThat(solved.path("impliedVolatility").asDouble())
                .isCloseTo(baseline.path("interpolatedVolatility").asDouble(), within(1.0e-7));
        assertThat(solved.path("impliedVolatilityBps").asDouble())
                .isCloseTo(90.0, within(1.0e-3));
        // The solver result is the headline implied vol; the interpolated input stays untouched.
        assertThat(solved.path("interpolatedVolatility").asDouble())
                .isCloseTo(DEMO_5Y_10Y_VOL, within(1.0e-12));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = swaptionPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("discountCurve", usdSofrCurveRequest());
        return request;
    }

    private JsonNode swaptionPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/swaptions/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing swaption preset " + DEMO_PRESET_ID);
    }

    private ObjectNode usdSofrCurveRequest() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/curves/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if ("usd-sofr".equals(preset.path("id").asText())) {
                return (ObjectNode) preset.path("request").deepCopy();
            }
        }
        throw new AssertionError("missing curve preset usd-sofr");
    }

    private JsonNode analyze(JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/swaptions/european/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/swaptions/european/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }

    private static void assertCashflowsMatchUnderlyingSwap(JsonNode response) {
        JsonNode cashFlows = response.path("cashFlows");
        assertThat(cashFlows.size()).isGreaterThan(2);
        double pvSum = 0.0;
        boolean sawFixed = false;
        boolean sawOvernight = false;
        for (JsonNode row : cashFlows) {
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("type").asText()).isIn("FIXED", "OVERNIGHT");
            assertThat(row.path("discountFactor").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            assertThat(row.path("amount").asDouble()).isFinite();
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(row.path("amount").asDouble() * row.path("discountFactor").asDouble(),
                            within(1.0e-6));
            pvSum += row.path("presentValue").asDouble();
            if ("FIXED".equals(row.path("type").asText())) {
                sawFixed = true;
            } else {
                sawOvernight = true;
            }
        }
        assertThat(sawFixed).isTrue();
        assertThat(sawOvernight).isTrue();
        assertThat(pvSum).isCloseTo(response.path("underlyingSwapNpv").asDouble(), within(1.0));
    }
}
