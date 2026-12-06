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
import static org.assertj.core.api.Assertions.withinPercentage;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FxForwardApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-eur-fx-forward-demo";
    private static final double DEMO_FX_SPOT = 1.10;
    private static final double DEMO_CONTRACTED_FORWARD = 1.10;
    private static final double DEMO_USD_NOTIONAL = 10_000_000.0;
    private static final String DEMO_SPOT_DATE = "2026-12-03";
    private static final String DEMO_VALUE_DATE = "2027-03-03";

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
    void healthListsFxForwardLastAndPresetIsClearlyDemo() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[5]").value("swaptions"))
                .andExpect(jsonPath("$.modules[6]").value("cds"))
                .andExpect(jsonPath("$.modules[7]").value("equity-trs"))
                .andExpect(jsonPath("$.modules[8]").value("xccy"))
                .andExpect(jsonPath("$.modules[9]").value("fx-forward"))
                .andExpect(jsonPath("$.modules[10]").value("sofr-capfloor"))
                .andExpect(jsonPath("$.modules[11]").value("fx-swap"))
                .andExpect(jsonPath("$.modules[12]").value("fx-ndf"));

        mockMvc.perform(get("/api/v1/fx-forward/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].usdCurrency").value("USD"))
                .andExpect(jsonPath("$[0].usdOvernightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].eurCurrency").value("EUR"))
                .andExpect(jsonPath("$[0].eurOvernightIndex").value("ESTR"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("FX 1.10 USD per EUR")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("embeds a demo EUR ESTR")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString(
                                "not a cross-currency implied discount curve")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("Attach the USD SOFR and EUR ESTR session curves")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.fxSpot").value(DEMO_FX_SPOT))
                .andExpect(jsonPath("$[0].request.fxQuoteConvention").value("DOMESTIC_PER_FOREIGN"))
                .andExpect(jsonPath("$[0].request.side").value("BUY_EUR"))
                .andExpect(jsonPath("$[0].request.usdNotional").value(DEMO_USD_NOTIONAL))
                .andExpect(jsonPath("$[0].request.eurNotional").doesNotExist())
                .andExpect(jsonPath("$[0].request.tenor").value("3M"))
                .andExpect(jsonPath("$[0].request.valueDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.contractedForward").value(DEMO_CONTRACTED_FORWARD))
                .andExpect(jsonPath("$[0].request.usdCurve").doesNotExist())
                .andExpect(jsonPath("$[0].request.eurCurve.currency").value("EUR"))
                .andExpect(jsonPath("$[0].request.eurCurve.overnightIndex").value("ESTR"))
                .andExpect(jsonPath("$[0].request.eurCurve.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.eurCurve.quotes.length()").value(18));
    }

    @Test
    void threeMonthBuyEurForwardPricesWithInternalConsistency() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("side").asText()).isEqualTo("BUY_EUR");
        assertThat(response.path("sideLabel").asText()).isEqualTo("Buy EUR / sell USD");
        assertThat(response.path("usdNotional").asDouble()).isEqualTo(DEMO_USD_NOTIONAL);
        double eurNotional = response.path("eurNotional").asDouble();
        assertThat(eurNotional)
                .isCloseTo(DEMO_USD_NOTIONAL / DEMO_CONTRACTED_FORWARD, within(1.0e-6));
        assertThat(response.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(response.path("valueDate").asText()).isEqualTo(DEMO_VALUE_DATE);
        assertThat(response.path("tenor").asText()).isEqualTo("3M");
        assertThat(response.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(response.path("fxQuoteConvention").asText()).isEqualTo("DOMESTIC_PER_FOREIGN");
        assertThat(response.path("contractedForward").asDouble())
                .isCloseTo(DEMO_CONTRACTED_FORWARD, within(1.0e-12));
        assertThat(response.path("usdCurrency").asText()).isEqualTo("USD");
        assertThat(response.path("eurCurrency").asText()).isEqualTo("EUR");
        assertThat(response.path("engine").asText()).isEqualTo("Discounting");
        assertThat(response.path("elapsedMs").asDouble()).isNotNegative();

        double fairForward = response.path("fairForward").asDouble();
        assertThat(fairForward).isFinite().isGreaterThan(0.0);
        assertThat(response.path("forwardPoints").asDouble())
                .isCloseTo((fairForward - DEMO_FX_SPOT) * 10_000.0, within(1.0e-9));

        double npvUsd = response.path("npvUsd").asDouble();
        double npvEur = response.path("npvEur").asDouble();
        assertThat(npvUsd).isFinite();
        assertThat(npvEur).isFinite();
        assertThat(response.path("fxDeltaUsd").asDouble()).isFinite().isNotEqualTo(0.0);
        // Source-currency NPV divided by the USD book NPV is spot, up to the
        // two-day settlement-versus-reference discount stub.
        assertThat(npvEur)
                .isCloseTo(npvUsd / DEMO_FX_SPOT, withinPercentage(0.1));

        JsonNode deliveries = response.path("deliveries");
        assertThat(deliveries.size()).isEqualTo(2);
        JsonNode eurRow = deliveries.get(0);
        JsonNode usdRow = deliveries.get(1);
        assertThat(eurRow.path("index").asInt()).isEqualTo(1);
        assertThat(eurRow.path("currency").asText()).isEqualTo("EUR");
        assertThat(eurRow.path("direction").asText()).isEqualTo("RECEIVE");
        assertThat(eurRow.path("valueDate").asText()).isEqualTo(DEMO_VALUE_DATE);
        assertThat(eurRow.path("notional").asDouble()).isCloseTo(eurNotional, within(1.0e-6));
        double eurDf = eurRow.path("discountFactor").asDouble();
        double usdDf = usdRow.path("discountFactor").asDouble();
        assertThat(eurDf).isGreaterThan(0.0);
        assertThat(usdDf).isGreaterThan(0.0);
        assertThat(eurRow.path("presentValue").asDouble())
                .isCloseTo(eurNotional * eurDf, within(1.0e-6));
        assertThat(eurRow.path("presentValueUsd").asDouble())
                .isCloseTo(eurRow.path("presentValue").asDouble() * DEMO_FX_SPOT,
                        within(1.0e-6));
        assertThat(usdRow.path("index").asInt()).isEqualTo(2);
        assertThat(usdRow.path("currency").asText()).isEqualTo("USD");
        assertThat(usdRow.path("direction").asText()).isEqualTo("PAY");
        assertThat(usdRow.path("notional").asDouble()).isEqualTo(DEMO_USD_NOTIONAL);
        assertThat(usdRow.path("presentValue").asDouble())
                .isCloseTo(DEMO_USD_NOTIONAL * usdDf, within(1.0e-6));
        assertThat(usdRow.path("presentValueUsd").asDouble())
                .isCloseTo(usdRow.path("presentValue").asDouble(), within(1.0e-12));

        JsonNode usdCurve = response.path("usdCurve");
        assertThat(usdCurve.path("currency").asText()).isEqualTo("USD");
        assertThat(usdCurve.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(usdCurve.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(usdCurve.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(usdCurve.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(usdCurve.path("curveDayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(usdCurve.path("curveReused").asBoolean()).isFalse();

        JsonNode eurCurve = response.path("eurCurve");
        assertThat(eurCurve.path("currency").asText()).isEqualTo("EUR");
        assertThat(eurCurve.path("overnightIndex").asText()).isEqualTo("ESTR");
        assertThat(eurCurve.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(eurCurve.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(eurCurve.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(eurCurve.path("curveReused").asBoolean()).isFalse();

        JsonNode fx = response.path("fx");
        assertThat(fx.path("sourceCurrency").asText()).isEqualTo("EUR");
        assertThat(fx.path("targetCurrency").asText()).isEqualTo("USD");
        assertThat(fx.path("quote").asText()).isEqualTo("USD per EUR");
        assertThat(fx.path("spot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(fx.path("quoteConvention").asText()).isEqualTo("DOMESTIC_PER_FOREIGN");
        assertThat(fx.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(fx.path("valueDate").asText()).isEqualTo(DEMO_VALUE_DATE);
    }

    @Test
    void evaluationDateMustMatchBothCurveAsOf() throws Exception {
        ObjectNode usdMismatch = demoRequest();
        ((ObjectNode) usdMismatch.path("usdCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(usdMismatch,
                "usdCurve.evaluationDate 2026-11-30 must match the FX forward evaluationDate 2026-12-01");

        ObjectNode eurMismatch = demoRequest();
        ((ObjectNode) eurMismatch.path("eurCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(eurMismatch,
                "eurCurve.evaluationDate 2026-11-30 must match the FX forward evaluationDate 2026-12-01");
    }

    @Test
    void missingRequiredInputsAreRejected() throws Exception {
        ObjectNode missingUsdCurve = demoRequest();
        missingUsdCurve.remove("usdCurve");
        expectBadRequest(missingUsdCurve, "usdCurve is required");

        ObjectNode missingEurCurve = demoRequest();
        missingEurCurve.remove("eurCurve");
        expectBadRequest(missingEurCurve, "eurCurve is required");

        ObjectNode missingFx = demoRequest();
        missingFx.remove("fxSpot");
        expectBadRequest(missingFx, "fxSpot is required");

        ObjectNode missingContracted = demoRequest();
        missingContracted.remove("contractedForward");
        expectBadRequest(missingContracted, "contractedForward is required");
    }

    @Test
    void nonPositiveFxContractedAndNotionalsAreRejected() throws Exception {
        ObjectNode zeroFx = demoRequest();
        zeroFx.put("fxSpot", 0.0);
        expectBadRequest(zeroFx, "fxSpot must be a positive finite number");

        ObjectNode negativeFx = demoRequest();
        negativeFx.put("fxSpot", -1.10);
        expectBadRequest(negativeFx, "fxSpot must be a positive finite number");

        ObjectNode zeroContracted = demoRequest();
        zeroContracted.put("contractedForward", 0.0);
        expectBadRequest(zeroContracted, "contractedForward must be a positive finite number");

        ObjectNode negativeContracted = demoRequest();
        negativeContracted.put("contractedForward", -1.10);
        expectBadRequest(negativeContracted, "contractedForward must be a positive finite number");

        ObjectNode zeroUsdNotional = demoRequest();
        zeroUsdNotional.put("usdNotional", 0.0);
        expectBadRequest(zeroUsdNotional, "usdNotional must be a positive finite number");

        ObjectNode negativeEurNotional = demoRequest();
        negativeEurNotional.put("eurNotional", -1.0);
        expectBadRequest(negativeEurNotional, "eurNotional must be a positive finite number");
    }

    @Test
    void currencyIndexAndSideMismatchesAreRejected() throws Exception {
        ObjectNode wrongUsdCurrency = demoRequest();
        ((ObjectNode) wrongUsdCurrency.path("usdCurve")).put("currency", "EUR");
        expectBadRequest(wrongUsdCurrency, "usdCurve must be USD + SOFR");

        ObjectNode wrongEurIndex = demoRequest();
        ((ObjectNode) wrongEurIndex.path("eurCurve")).put("overnightIndex", "SOFR");
        expectBadRequest(wrongEurIndex, "eurCurve must be EUR + ESTR");

        ObjectNode rawBuyAlias = demoRequest();
        rawBuyAlias.put("side", "BUY");
        expectBadRequest(rawBuyAlias, "Unsupported side");
    }

    @Test
    void maturityPastEitherCurveEndIsRejected() throws Exception {
        ObjectNode tooLong = demoRequest();
        tooLong.put("tenor", "31Y");
        expectBadRequest(tooLong, "past the USD OIS curve end");

        ObjectNode shortEurCurve = demoRequest();
        JsonNode allQuotes = shortEurCurve.path("eurCurve").path("quotes");
        ArrayNode shortened = objectMapper.createArrayNode();
        for (int i = 0; i < 6; i++) {
            shortened.add(allQuotes.get(i));
        }
        ((ObjectNode) shortEurCurve.path("eurCurve")).set("quotes", shortened);
        shortEurCurve.put("tenor", "2Y");
        expectBadRequest(shortEurCurve, "past the EUR OIS curve end");
    }

    @Test
    void suppliedValueDateMustMatchSpotPlusTenor() throws Exception {
        ObjectNode beforeAsOf = demoRequest();
        beforeAsOf.put("valueDate", "2026-11-30");
        expectBadRequest(beforeAsOf,
                "must not be before the evaluationDate 2026-12-01");

        ObjectNode atSpot = demoRequest();
        atSpot.put("valueDate", DEMO_SPOT_DATE);
        expectBadRequest(atSpot,
                "must be strictly after the rolled spot date " + DEMO_SPOT_DATE);

        ObjectNode notSpotPlusTenor = demoRequest();
        notSpotPlusTenor.put("valueDate", "2027-03-04");
        expectBadRequest(notSpotPlusTenor,
                "must match the spot + tenor value date " + DEMO_VALUE_DATE);

        ObjectNode matching = demoRequest();
        matching.put("valueDate", DEMO_VALUE_DATE);
        JsonNode response = analyze(matching);
        assertThat(response.path("valueDate").asText()).isEqualTo(DEMO_VALUE_DATE);
    }

    @Test
    void secondIdenticalRequestReusesBothCurves() throws Exception {
        JsonNode first = analyze(demoRequest());
        assertThat(oisCurveCache.size()).isEqualTo(2);
        assertThat(first.path("usdCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(first.path("eurCurve").path("curveReused").asBoolean()).isFalse();

        JsonNode second = analyze(demoRequest());
        assertThat(oisCurveCache.size()).isEqualTo(2);
        assertThat(second.path("usdCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("eurCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("npvUsd").asDouble())
                .isCloseTo(first.path("npvUsd").asDouble(), within(1.0e-9));
    }

    @Test
    void flippingSideNegatesNpvAndFlipsDeliveries() throws Exception {
        JsonNode buyEur = analyze(demoRequest());

        ObjectNode sellEurRequest = demoRequest();
        sellEurRequest.put("side", "SELL_EUR");
        JsonNode sellEur = analyze(sellEurRequest);

        assertThat(sellEur.path("side").asText()).isEqualTo("SELL_EUR");
        assertThat(sellEur.path("sideLabel").asText()).isEqualTo("Sell EUR / buy USD");
        assertThat(sellEur.path("npvUsd").asDouble())
                .isCloseTo(-buyEur.path("npvUsd").asDouble(), within(1.0e-6));
        assertThat(sellEur.path("npvEur").asDouble())
                .isCloseTo(-buyEur.path("npvEur").asDouble(), within(1.0e-6));
        assertThat(sellEur.path("fairForward").asDouble())
                .isCloseTo(buyEur.path("fairForward").asDouble(), within(1.0e-12));
        assertThat(sellEur.path("forwardPoints").asDouble())
                .isCloseTo(buyEur.path("forwardPoints").asDouble(), within(1.0e-12));
        assertThat(sellEur.path("deliveries").get(0).path("direction").asText()).isEqualTo("PAY");
        assertThat(sellEur.path("deliveries").get(1).path("direction").asText()).isEqualTo("RECEIVE");
    }

    @Test
    void eurNotionalDefaultsToUsdOverContractedAndExplicitValueIsKept() throws Exception {
        JsonNode response = analyze(demoRequest());
        assertThat(response.path("eurNotional").asDouble())
                .isCloseTo(DEMO_USD_NOTIONAL / DEMO_CONTRACTED_FORWARD, within(1.0e-6));

        ObjectNode explicit = demoRequest();
        explicit.put("eurNotional", 5_000_000.0);
        JsonNode explicitResponse = analyze(explicit);
        assertThat(explicitResponse.path("eurNotional").asDouble()).isEqualTo(5_000_000.0);
        // Unmatched notionals keep the resulting contracted outright, not the demo 1.10.
        assertThat(explicitResponse.path("contractedForward").asDouble())
                .isCloseTo(DEMO_USD_NOTIONAL / 5_000_000.0, within(1.0e-12));
    }

    @Test
    void repricingAtFairForwardZeroesNpv() throws Exception {
        JsonNode first = analyze(demoRequest());
        double fairForward = first.path("fairForward").asDouble();
        assertThat(fairForward).isFinite().isGreaterThan(0.0);

        ObjectNode reprice = demoRequest();
        reprice.put("contractedForward", fairForward);
        JsonNode second = analyze(reprice);

        assertThat(second.path("npvUsd").asDouble()).isCloseTo(0.0, within(1.0));
        assertThat(second.path("npvEur").asDouble()).isCloseTo(0.0, within(1.0));
        assertThat(second.path("fairForward").asDouble())
                .isCloseTo(fairForward, within(1.0e-12));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = fxForwardPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("usdCurve", usdSofrCurveRequest());
        return request;
    }

    private JsonNode fxForwardPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/fx-forward/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing FX forward preset " + DEMO_PRESET_ID);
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
        MvcResult result = mockMvc.perform(post("/api/v1/fx-forward/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-forward/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }
}
