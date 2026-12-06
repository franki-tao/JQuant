package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jquant.Settings;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.time.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FxOptionApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-eur-fx-option-3m-atm-call-demo";
    private static final double DEMO_FX_SPOT = 1.10;
    private static final double DEMO_STRIKE = 1.10;
    private static final double DEMO_VOL = 0.10;
    private static final double DEMO_EUR_NOTIONAL = 1_000_000.0;
    private static final String DEMO_SPOT_DATE = "2026-12-03";
    private static final String DEMO_DELIVERY_DATE = "2027-03-03";
    // Two joint-calendar business days before delivery 2027-03-03 (Wed):
    // Mon 2027-03-01.
    private static final String DEMO_EXPIRY_DATE = "2027-03-01";

    // Locked after local compute on the demo curves — not official QuantLib fixtures.
    private static final double LOCKED_NPV_USD = 24_776.62059271528;
    private static final double LOCKED_UNIT_PREMIUM = 0.02477662059271528;
    private static final double LOCKED_DELTA = 551_453.0249189797;
    private static final double LOCKED_VEGA = 214_807.2845143653;
    private static final double LOCKED_FX_DELTA_USD = 6_494.763562499455;
    private static final double LOCKED_IR01_USD = 14.34876001819066;
    private static final double LOCKED_IR01_EUR = -14.954386304256332;
    private static final double LOCKED_FAIR_FORWARD = 1.1062414054124652;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OisCurveCache oisCurveCache;

    @Autowired
    private QuantExecutionGuard executionGuard;

    @BeforeEach
    void clearCaches() {
        oisCurveCache.clear();
    }

    @Test
    void healthKeepsOptionsModuleWithoutAppendingFxOption() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[1]").value("options"))
                .andExpect(jsonPath("$.modules[12]").value("fx-ndf"));
    }

    @Test
    void optionLabPresetsStillReachable() throws Exception {
        mockMvc.perform(get("/api/v1/options/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThan(0)));
    }

    @Test
    void isolatedScopeDoesNotLeakEvaluationDateAcrossReusedWorker() {
        Date dateA = QuantTypeMapper.toQuantDate(LocalDate.of(2026, 12, 1));
        LocalDate setOnA = executionGuard.execute(() -> {
            Settings.instance.evaluationDate().equal(dateA);
            return QuantTypeMapper.toLocalDate(Settings.instance.evaluationDate().Date());
        });
        assertThat(setOnA).isEqualTo(LocalDate.of(2026, 12, 1));

        LocalDate observedOnB = executionGuard.execute(() ->
                QuantTypeMapper.toLocalDate(Settings.instance.evaluationDate().Date()));

        assertThat(observedOnB).isEqualTo(LocalDate.now());
        assertThat(observedOnB).isNotEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    void presetsIncludeAtmSpotCallDemo() throws Exception {
        mockMvc.perform(get("/api/v1/fx-option/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].name").value(
                        org.hamcrest.Matchers.containsString("ATM-spot")))
                .andExpect(jsonPath("$[0].usdCurrency").value("USD"))
                .andExpect(jsonPath("$[0].usdOvernightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].eurCurrency").value("EUR"))
                .andExpect(jsonPath("$[0].eurOvernightIndex").value("ESTR"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("ATM-spot")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString(
                                "Attach the USD SOFR and EUR ESTR session curves")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.optionType").value("CALL"))
                .andExpect(jsonPath("$[0].request.side").value("BUY"))
                .andExpect(jsonPath("$[0].request.tenor").value("3M"))
                .andExpect(jsonPath("$[0].request.eurNotional").value(DEMO_EUR_NOTIONAL))
                .andExpect(jsonPath("$[0].request.fxSpot").value(DEMO_FX_SPOT))
                .andExpect(jsonPath("$[0].request.strike").value(DEMO_STRIKE))
                .andExpect(jsonPath("$[0].request.volatility").value(DEMO_VOL))
                .andExpect(jsonPath("$[0].request.fxQuoteConvention").value("USD per EUR"))
                .andExpect(jsonPath("$[0].request.expiryDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.deliveryDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.usdCurve.currency").value("USD"))
                .andExpect(jsonPath("$[0].request.usdCurve.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].request.usdCurve.quotes.length()").value(18))
                .andExpect(jsonPath("$[0].request.eurCurve.currency").value("EUR"))
                .andExpect(jsonPath("$[0].request.eurCurve.overnightIndex").value("ESTR"))
                .andExpect(jsonPath("$[0].request.eurCurve.quotes.length()").value(18));
    }

    @Test
    void threeMonthAtmSpotCallLocksDemoNumbers() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("optionType").asText()).isEqualTo("CALL");
        assertThat(response.path("side").asText()).isEqualTo("BUY");
        assertThat(response.path("sideLabel").asText()).isEqualTo("Buy call");
        assertThat(response.path("eurNotional").asDouble()).isEqualTo(DEMO_EUR_NOTIONAL);
        assertThat(response.path("impliedUsdNotional").asDouble())
                .isCloseTo(DEMO_EUR_NOTIONAL * DEMO_FX_SPOT, within(1.0e-9));
        assertThat(response.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(response.path("expiryDate").asText()).isEqualTo(DEMO_EXPIRY_DATE);
        assertThat(response.path("deliveryDate").asText()).isEqualTo(DEMO_DELIVERY_DATE);
        assertThat(response.path("tenor").asText()).isEqualTo("3M");
        assertThat(response.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(response.path("strike").asDouble()).isEqualTo(DEMO_STRIKE);
        assertThat(response.path("volatility").asDouble()).isEqualTo(DEMO_VOL);
        assertThat(response.path("fxQuoteConvention").asText()).isEqualTo("USD per EUR");
        assertThat(response.path("engine").asText()).isEqualTo("GarmanKohlhagen");
        assertThat(response.path("disclaimer").asText())
                .contains("not live market data");
        assertThat(response.path("elapsedMs").asDouble()).isNotNegative();

        assertThat(response.path("fairForward").asDouble())
                .isCloseTo(LOCKED_FAIR_FORWARD, within(1.0e-10));
        assertThat(response.path("moneyness").asDouble())
                .isCloseTo(LOCKED_FAIR_FORWARD / DEMO_STRIKE, within(1.0e-12));
        assertThat(response.path("npvUsd").asDouble())
                .isCloseTo(LOCKED_NPV_USD, within(1.0e-4));
        assertThat(response.path("unitPremiumUsd").asDouble())
                .isCloseTo(LOCKED_UNIT_PREMIUM, within(1.0e-10));
        assertThat(response.path("delta").asDouble())
                .isCloseTo(LOCKED_DELTA, within(1.0e-4));
        assertThat(response.path("unitDelta").asDouble())
                .isCloseTo(LOCKED_DELTA / DEMO_EUR_NOTIONAL, within(1.0e-10));
        assertThat(response.path("vega").asDouble())
                .isCloseTo(LOCKED_VEGA, within(1.0e-4));
        assertThat(response.path("fxDeltaUsd").asDouble())
                .isCloseTo(LOCKED_FX_DELTA_USD, within(1.0e-4));
        assertThat(response.path("ir01Usd").asDouble())
                .isCloseTo(LOCKED_IR01_USD, within(1.0e-4));
        assertThat(response.path("ir01Eur").asDouble())
                .isCloseTo(LOCKED_IR01_EUR, within(1.0e-4));

        assertThat(response.path("gamma").asDouble()).isFinite();
        assertThat(response.path("theta").asDouble()).isFinite();
        assertThat(response.path("rhoUsd").asDouble()).isFinite();
        assertThat(response.path("rhoEur").asDouble()).isFinite();

        JsonNode usdCurve = response.path("usdCurve");
        assertThat(usdCurve.path("currency").asText()).isEqualTo("USD");
        assertThat(usdCurve.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(usdCurve.path("evaluationDate").asText()).isEqualTo("2026-12-01");

        JsonNode eurCurve = response.path("eurCurve");
        assertThat(eurCurve.path("currency").asText()).isEqualTo("EUR");
        assertThat(eurCurve.path("overnightIndex").asText()).isEqualTo("ESTR");

        JsonNode fx = response.path("fx");
        assertThat(fx.path("pair").asText()).isEqualTo("USD/EUR");
        assertThat(fx.path("quote").asText()).isEqualTo("USD per EUR");
        assertThat(fx.path("spot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(fx.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(fx.path("expiryDate").asText()).isEqualTo(DEMO_EXPIRY_DATE);
        assertThat(fx.path("deliveryDate").asText()).isEqualTo(DEMO_DELIVERY_DATE);
    }

    @Test
    void missingOrMismatchedSessionsAreRejected() throws Exception {
        ObjectNode missingUsd = demoRequest();
        missingUsd.remove("usdCurve");
        expectBadRequest(missingUsd, "usdCurve is required");

        ObjectNode missingEur = demoRequest();
        missingEur.remove("eurCurve");
        expectBadRequest(missingEur, "eurCurve is required");

        ObjectNode usdMismatch = demoRequest();
        ((ObjectNode) usdMismatch.path("usdCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(usdMismatch,
                "usdCurve.evaluationDate 2026-11-30 must match the FX option evaluationDate 2026-12-01");

        ObjectNode eurMismatch = demoRequest();
        ((ObjectNode) eurMismatch.path("eurCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(eurMismatch,
                "eurCurve.evaluationDate 2026-11-30 must match the FX option evaluationDate 2026-12-01");

        ObjectNode wrongUsd = demoRequest();
        ((ObjectNode) wrongUsd.path("usdCurve")).put("currency", "EUR");
        expectBadRequest(wrongUsd, "usdCurve must be USD + SOFR");

        ObjectNode wrongEur = demoRequest();
        ((ObjectNode) wrongEur.path("eurCurve")).put("overnightIndex", "SOFR");
        expectBadRequest(wrongEur, "eurCurve must be EUR + ESTR");
    }

    @Test
    void buyEurSellEurVocabularyIsRejected() throws Exception {
        ObjectNode buyEur = demoRequest();
        buyEur.put("side", "BUY_EUR");
        expectBadRequest(buyEur, "Unsupported side");
    }

    @Test
    void suppliedDatesMustMatchDerived() throws Exception {
        ObjectNode badExpiry = demoRequest();
        badExpiry.put("expiryDate", "2027-03-02");
        expectBadRequest(badExpiry, "must match the derived expiry date " + DEMO_EXPIRY_DATE);

        ObjectNode badDelivery = demoRequest();
        badDelivery.put("deliveryDate", "2027-03-04");
        expectBadRequest(badDelivery,
                "must match the spot + tenor delivery date " + DEMO_DELIVERY_DATE);

        ObjectNode matching = demoRequest();
        matching.put("expiryDate", DEMO_EXPIRY_DATE);
        matching.put("deliveryDate", DEMO_DELIVERY_DATE);
        JsonNode response = analyze(matching);
        assertThat(response.path("expiryDate").asText()).isEqualTo(DEMO_EXPIRY_DATE);
        assertThat(response.path("deliveryDate").asText()).isEqualTo(DEMO_DELIVERY_DATE);
    }

    @Test
    void flippingSideNegatesNpvAndRisk() throws Exception {
        JsonNode buy = analyze(demoRequest());
        ObjectNode sellRequest = demoRequest();
        sellRequest.put("side", "SELL");
        JsonNode sell = analyze(sellRequest);

        assertThat(sell.path("side").asText()).isEqualTo("SELL");
        assertThat(sell.path("sideLabel").asText()).isEqualTo("Sell call");
        assertThat(sell.path("npvUsd").asDouble())
                .isCloseTo(-buy.path("npvUsd").asDouble(), within(1.0e-6));
        assertThat(sell.path("delta").asDouble())
                .isCloseTo(-buy.path("delta").asDouble(), within(1.0e-6));
        assertThat(sell.path("vega").asDouble())
                .isCloseTo(-buy.path("vega").asDouble(), within(1.0e-6));
        assertThat(sell.path("fxDeltaUsd").asDouble())
                .isCloseTo(-buy.path("fxDeltaUsd").asDouble(), within(1.0e-6));
        assertThat(sell.path("ir01Usd").asDouble())
                .isCloseTo(-buy.path("ir01Usd").asDouble(), within(1.0e-6));
        assertThat(sell.path("ir01Eur").asDouble())
                .isCloseTo(-buy.path("ir01Eur").asDouble(), within(1.0e-6));
        assertThat(sell.path("fairForward").asDouble())
                .isCloseTo(buy.path("fairForward").asDouble(), within(1.0e-12));
        assertThat(sell.path("unitPremiumUsd").asDouble())
                .isCloseTo(buy.path("unitPremiumUsd").asDouble(), within(1.0e-12));
        assertThat(sell.path("unitDelta").asDouble())
                .isCloseTo(buy.path("unitDelta").asDouble(), within(1.0e-12));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        return (ObjectNode) presetById(DEMO_PRESET_ID).path("request").deepCopy();
    }

    private JsonNode presetById(String id) throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/fx-option/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (id.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing FX option preset " + id);
    }

    private JsonNode analyze(JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-option/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-option/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }
}
