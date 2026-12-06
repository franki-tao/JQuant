package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jquant.service.api.curve.OisCurveCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SofrCapFloorApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-sofr-compounded-cap-demo";
    private static final double DEMO_NOTIONAL = 10_000_000.0;
    private static final double DEMO_FLAT_VOL = 0.50;
    private static final String DEMO_START_DATE = "2026-12-03";
    private static final String DEMO_END_DATE = "2031-12-03";
    private static final String ENGINE = "Black compounding overnight (experimental)";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OisCurveCache oisCurveCache;

    @BeforeEach
    void clearCaches() {
        oisCurveCache.clear();
    }

    @Test
    void healthListsSofrCapFloorLastAndPresetIsClearlyDemo() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[7]").value("equity-trs"))
                .andExpect(jsonPath("$.modules[8]").value("xccy"))
                .andExpect(jsonPath("$.modules[9]").value("fx-forward"))
                .andExpect(jsonPath("$.modules[10]").value("sofr-capfloor"))
                .andExpect(jsonPath("$.modules[11]").value("fx-swap"))
                .andExpect(jsonPath("$.modules[12]").value("fx-ndf"));

        mockMvc.perform(get("/api/v1/sofr-capfloor/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].demoFlatVol").value(DEMO_FLAT_VOL))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("highly experimental and ad-hoc")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("compounded SOFR Cap/Floor")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not a classic Ibor CapFloor")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString(
                                "Attach the USD SOFR session curve")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.type").value("CAP"))
                .andExpect(jsonPath("$[0].request.side").value("BUY"))
                .andExpect(jsonPath("$[0].request.notional").value(DEMO_NOTIONAL))
                .andExpect(jsonPath("$[0].request.tenor").value("5Y"))
                .andExpect(jsonPath("$[0].request.flatVol").value(DEMO_FLAT_VOL))
                .andExpect(jsonPath("$[0].request.strike").doesNotExist())
                .andExpect(jsonPath("$[0].request.usdCurve").doesNotExist());
    }

    @Test
    void fiveYearCapBuyPricesWithAtmPlusOneHundredBasisPoints() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("type").asText()).isEqualTo("CAP");
        assertThat(response.path("side").asText()).isEqualTo("BUY");
        assertThat(response.path("notional").asDouble()).isEqualTo(DEMO_NOTIONAL);
        assertThat(response.path("tenor").asText()).isEqualTo("5Y");
        assertThat(response.path("startDate").asText()).isEqualTo(DEMO_START_DATE);
        assertThat(response.path("endDate").asText()).isEqualTo(DEMO_END_DATE);
        assertThat(response.path("engine").asText()).isEqualTo(ENGINE);
        assertThat(response.path("strikeSource").asText()).isEqualTo("ATM_PLUS_100BP");
        assertThat(response.path("flatVol").asDouble()).isEqualTo(DEMO_FLAT_VOL);
        assertThat(response.path("elapsedMs").asDouble()).isGreaterThanOrEqualTo(0.0);

        double atmRate = response.path("atmRate").asDouble();
        double strike = response.path("strike").asDouble();
        assertThat(atmRate).isFinite().isGreaterThan(0.0);
        assertThat(strike).isFinite().isCloseTo(atmRate + 0.01, within(6.0e-5));

        double npv = response.path("npvUsd").asDouble();
        double premiumBp = response.path("premiumBp").asDouble();
        assertThat(npv).isFinite().isGreaterThan(0.0);
        assertThat(premiumBp).isFinite().isGreaterThan(0.0);
        assertThat(premiumBp).isCloseTo(npv / DEMO_NOTIONAL * 10_000.0, within(1.0e-9));
        double ir01 = response.path("ir01").asDouble();
        assertThat(ir01).isFinite();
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

        JsonNode curve = response.path("usdCurve");
        assertThat(curve.path("currency").asText()).isEqualTo("USD");
        assertThat(curve.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(curve.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(curve.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(curve.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(curve.path("curveDayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(curve.path("curveReused").asBoolean()).isFalse();

        JsonNode volatility = response.path("volatility");
        assertThat(volatility.path("flatVol").asDouble()).isEqualTo(DEMO_FLAT_VOL);
        assertThat(volatility.path("model").asText()).isEqualTo("Black");
        assertThat(volatility.path("volatilityType").asText()).isEqualTo("SHIFTED_LOGNORMAL");
        assertThat(volatility.path("live").asBoolean()).isFalse();

        assertThat(response.path("disclaimer").asText())
                .contains("highly experimental and ad-hoc");
        assertCashFlowTable(response, npv);
    }

    @Test
    void fiveYearFloorUsesAtmMinusOneHundredBasisPoints() throws Exception {
        ObjectNode request = demoRequest();
        request.put("type", "FLOOR");
        JsonNode response = analyze(request);

        assertThat(response.path("type").asText()).isEqualTo("FLOOR");
        assertThat(response.path("strikeSource").asText()).isEqualTo("ATM_MINUS_100BP");
        double atmRate = response.path("atmRate").asDouble();
        double strike = response.path("strike").asDouble();
        assertThat(strike).isFinite().isCloseTo(atmRate - 0.01, within(6.0e-5));
        assertThat(response.path("npvUsd").asDouble()).isFinite().isGreaterThan(0.0);
        assertThat(response.path("premiumBp").asDouble()).isFinite().isGreaterThan(0.0);
        assertCashFlowTable(response, response.path("npvUsd").asDouble());
    }

    @Test
    void sellFlipsTheNpvSignWithTheSameStrike() throws Exception {
        JsonNode buy = analyze(demoRequest());

        ObjectNode sellRequest = demoRequest();
        sellRequest.put("side", "SELL");
        JsonNode sell = analyze(sellRequest);

        assertThat(sell.path("side").asText()).isEqualTo("SELL");
        assertThat(sell.path("atmRate").asDouble())
                .isCloseTo(buy.path("atmRate").asDouble(), within(1.0e-12));
        assertThat(sell.path("strike").asDouble())
                .isCloseTo(buy.path("strike").asDouble(), within(1.0e-12));
        assertThat(sell.path("npvUsd").asDouble())
                .isCloseTo(-buy.path("npvUsd").asDouble(), within(1.0e-6));
        assertThat(sell.path("premiumBp").asDouble())
                .isCloseTo(-buy.path("premiumBp").asDouble(), within(1.0e-9));
    }

    @Test
    void capAndFloorAreBothFiniteAtTheirDefaultOffMarketStrikes() throws Exception {
        ObjectNode floorRequest = demoRequest();
        floorRequest.put("type", "FLOOR");

        JsonNode cap = analyze(demoRequest());
        JsonNode floor = analyze(floorRequest);

        assertThat(cap.path("npvUsd").asDouble()).isFinite();
        assertThat(floor.path("npvUsd").asDouble()).isFinite();
        assertThat(cap.path("premiumBp").asDouble()).isFinite();
        assertThat(floor.path("premiumBp").asDouble()).isFinite();
        assertThat(cap.path("strike").asDouble())
                .isGreaterThan(cap.path("atmRate").asDouble());
        assertThat(floor.path("strike").asDouble())
                .isLessThan(floor.path("atmRate").asDouble());
    }

    @Test
    void explicitStrikeIsHonoured() throws Exception {
        ObjectNode request = demoRequest();
        request.put("strike", 0.05);
        JsonNode response = analyze(request);

        assertThat(response.path("strike").asDouble()).isEqualTo(0.05);
        assertThat(response.path("strikeSource").asText()).isEqualTo("EXPLICIT");
        assertThat(response.path("npvUsd").asDouble()).isFinite();
    }

    @Test
    void missingCurveAndVolAreRejected() throws Exception {
        ObjectNode missingCurve = demoRequest();
        missingCurve.remove("usdCurve");
        expectBadRequest(missingCurve, "usdCurve is required");

        ObjectNode missingVol = demoRequest();
        missingVol.remove("flatVol");
        expectBadRequest(missingVol, "flatVol is required");
    }

    @Test
    void nonPositiveVolNotionalAndStrikeAreRejected() throws Exception {
        ObjectNode negativeVol = demoRequest();
        negativeVol.put("flatVol", -0.10);
        expectBadRequest(negativeVol, "flatVol must be a non-negative finite number");

        ObjectNode zeroNotional = demoRequest();
        zeroNotional.put("notional", 0.0);
        expectBadRequest(zeroNotional, "notional must be a positive finite number");

        ObjectNode negativeNotional = demoRequest();
        negativeNotional.put("notional", -1.0);
        expectBadRequest(negativeNotional, "notional must be a positive finite number");

        ObjectNode zeroStrike = demoRequest();
        zeroStrike.put("strike", 0.0);
        expectBadRequest(zeroStrike, "strike must be a positive finite number");
    }

    @Test
    void nonUsdSofrCurveEvaluationMismatchAndBadSelectorsAreRejected() throws Exception {
        ObjectNode wrongIndex = demoRequest();
        ((ObjectNode) wrongIndex.path("usdCurve")).put("overnightIndex", "ESTR");
        expectBadRequest(wrongIndex, "usdCurve must be USD + SOFR");

        ObjectNode wrongCurrency = demoRequest();
        ((ObjectNode) wrongCurrency.path("usdCurve")).put("currency", "EUR");
        expectBadRequest(wrongCurrency, "usdCurve must be USD + SOFR");

        ObjectNode evaluationMismatch = demoRequest();
        ((ObjectNode) evaluationMismatch.path("usdCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(evaluationMismatch,
                "usdCurve.evaluationDate 2026-11-30 must match the SOFR Cap/Floor evaluationDate 2026-12-01");

        ObjectNode badType = demoRequest();
        badType.put("type", "STRADDLE");
        expectBadRequest(badType, "Unsupported type");

        ObjectNode badSide = demoRequest();
        badSide.put("side", "HOLD");
        expectBadRequest(badSide, "Unsupported side");

        ObjectNode badTenor = demoRequest();
        badTenor.put("tenor", "4Y");
        expectBadRequest(badTenor, "Unsupported tenor");
    }

    @Test
    void maturityPastTheUsdOisCurveEndIsRejected() throws Exception {
        ObjectNode shortCurve = demoRequest();
        JsonNode allQuotes = shortCurve.path("usdCurve").path("quotes");
        ArrayNode shortened = objectMapper.createArrayNode();
        for (int i = 0; i < 8; i++) {
            shortened.add(allQuotes.get(i));
        }
        ((ObjectNode) shortCurve.path("usdCurve")).set("quotes", shortened);

        expectBadRequest(shortCurve, "past the USD OIS curve end");
    }

    @Test
    void repeatedAnalyzeReusesTheSessionUsdCurve() throws Exception {
        JsonNode first = analyze(demoRequest());
        assertThat(first.path("usdCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(oisCurveCache.size()).isEqualTo(1);

        JsonNode second = analyze(demoRequest());
        assertThat(second.path("usdCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("npvUsd").asDouble())
                .isCloseTo(first.path("npvUsd").asDouble(), within(1.0e-9));
        assertThat(oisCurveCache.size()).isEqualTo(1);
    }

    @Test
    void zeroVolGivesANearZeroCapWhenTheDefaultStrikeIsAboveAtm() throws Exception {
        ObjectNode request = demoRequest();
        request.put("flatVol", 0.0);
        JsonNode response = analyze(request);

        assertThat(response.path("flatVol").asDouble()).isZero();
        assertThat(response.path("strike").asDouble())
                .isGreaterThanOrEqualTo(response.path("atmRate").asDouble());
        // On this 10mm demo ticket the zero-vol premium is intrinsic value only.
        assertThat(response.path("npvUsd").asDouble()).isCloseTo(0.0, within(1.0));
        assertThat(response.path("premiumBp").asDouble()).isCloseTo(0.0, within(0.01));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = sofrCapFloorPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("usdCurve", usdSofrCurveRequest());
        return request;
    }

    private JsonNode sofrCapFloorPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/sofr-capfloor/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing SOFR Cap/Floor preset " + DEMO_PRESET_ID);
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
        MvcResult result = mockMvc.perform(post("/api/v1/sofr-capfloor/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/sofr-capfloor/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }

    private static void assertCashFlowTable(JsonNode response, double expectedNpv) {
        JsonNode cashFlows = response.path("cashFlows");
        assertThat(cashFlows.size()).isEqualTo(20);
        double sum = 0.0;
        for (JsonNode row : cashFlows) {
            assertThat(row.path("index").asInt()).isPositive();
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("accrualStart").asText()).isNotBlank();
            assertThat(row.path("accrualEnd").asText()).isNotBlank();
            assertThat(row.path("fixingDate").asText()).isNotBlank();
            assertThat(row.path("rate").asDouble()).isFinite().isGreaterThanOrEqualTo(0.0);
            assertThat(row.path("discountFactor").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            double presentValue = row.path("presentValue").asDouble();
            assertThat(presentValue).isFinite().isGreaterThanOrEqualTo(0.0);
            sum += presentValue;
        }
        assertThat(sum).isCloseTo(expectedNpv, within(1.0e-4));
    }
}
