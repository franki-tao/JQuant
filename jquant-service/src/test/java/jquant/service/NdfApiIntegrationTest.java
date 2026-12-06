package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
class NdfApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-cny-ndf-demo";
    private static final double DEMO_FX_SPOT = 7.2500;
    private static final double DEMO_CONTRACTED_NDF = 7.2500;
    private static final double DEMO_MARKET_NDF = 7.2600;
    private static final double DEMO_USD_NOTIONAL = 10_000_000.0;

    // Service-demo locks from the first correct analyze run — not official QuantLib fixtures.
    private static final String DEMO_SPOT_DATE = "2026-12-03";
    private static final String DEMO_FIXING_DATE = "2027-03-01";
    private static final String DEMO_VALUE_DATE = "2027-03-03";
    private static final double DEMO_USD_DISCOUNT_FACTOR = 0.9892491626627256;
    private static final double DEMO_NPV_USD = 13626.021524279678;
    private static final double DEMO_UNDISCOUNTED = 13774.1046831953;
    private static final double DEMO_FX_DELTA_USD = 97810.5505455746;
    private static final double DEMO_IR01 = -0.343446077162298;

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
    void healthListsFxNdfLastAndPresetIsClearlyDemo() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[9]").value("fx-forward"))
                .andExpect(jsonPath("$.modules[10]").value("sofr-capfloor"))
                .andExpect(jsonPath("$.modules[11]").value("fx-swap"))
                .andExpect(jsonPath("$.modules[12]").value("fx-ndf"));

        mockMvc.perform(get("/api/v1/fx-ndf/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].usdCurrency").value("USD"))
                .andExpect(jsonPath("$[0].usdOvernightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("CNY per USD")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("embeds a demo USD SOFR")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("does not copy pillars")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("EUR is not required")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("end in 2025")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.fxSpot").value(DEMO_FX_SPOT))
                .andExpect(jsonPath("$[0].request.contractedNdf").value(DEMO_CONTRACTED_NDF))
                .andExpect(jsonPath("$[0].request.marketNdf").value(DEMO_MARKET_NDF))
                .andExpect(jsonPath("$[0].request.side").value("BUY_USD"))
                .andExpect(jsonPath("$[0].request.usdNotional").value(DEMO_USD_NOTIONAL))
                .andExpect(jsonPath("$[0].request.tenor").value("3M"))
                .andExpect(jsonPath("$[0].request.fixingLagDays").value(2))
                .andExpect(jsonPath("$[0].request.pair").value("USD/CNY"))
                .andExpect(jsonPath("$[0].request.settlementCurrency").value("USD"))
                .andExpect(jsonPath("$[0].request.quoteConvention").value("CNY_PER_USD"))
                .andExpect(jsonPath("$[0].request.valueDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.usdCurve.currency").value("USD"))
                .andExpect(jsonPath("$[0].request.usdCurve.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].request.usdCurve.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.usdCurve.quotes.length()").value(18));
    }

    @Test
    void threeMonthBuyUsdNdfPricesWithAlgebraicIdentities() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("pair").asText()).isEqualTo("USD/CNY");
        assertThat(response.path("settlementCurrency").asText()).isEqualTo("USD");
        assertThat(response.path("quoteConvention").asText()).isEqualTo("CNY_PER_USD");
        assertThat(response.path("side").asText()).isEqualTo("BUY_USD");
        assertThat(response.path("sideLabel").asText()).isEqualTo("Buy USD / sell CNY");
        assertThat(response.path("usdNotional").asDouble()).isEqualTo(DEMO_USD_NOTIONAL);
        assertThat(response.path("tenor").asText()).isEqualTo("3M");
        assertThat(response.path("fixingLagDays").asInt()).isEqualTo(2);
        assertThat(response.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(response.path("contractedNdf").asDouble()).isEqualTo(DEMO_CONTRACTED_NDF);
        assertThat(response.path("marketNdf").asDouble()).isEqualTo(DEMO_MARKET_NDF);
        assertThat(response.path("engine").asText()).isEqualTo("Cash Settlement");
        assertThat(response.path("elapsedMs").asDouble()).isNotNegative();

        assertThat(response.path("contractedPoints").asDouble())
                .isCloseTo((DEMO_CONTRACTED_NDF - DEMO_FX_SPOT) * 10_000.0, within(1.0e-9));
        assertThat(response.path("marketPoints").asDouble())
                .isCloseTo((DEMO_MARKET_NDF - DEMO_FX_SPOT) * 10_000.0, within(1.0e-9));
        assertThat(response.path("marketPoints").asDouble()).isCloseTo(100.0, within(1.0e-9));

        double expectedUndiscounted =
                DEMO_USD_NOTIONAL * (DEMO_MARKET_NDF - DEMO_CONTRACTED_NDF) / DEMO_MARKET_NDF;
        double undiscounted = response.path("undiscountedSettlementUsd").asDouble();
        double df = response.path("usdDiscountFactor").asDouble();
        double npv = response.path("npvUsd").asDouble();
        assertThat(undiscounted).isCloseTo(expectedUndiscounted, within(1.0e-6));
        assertThat(df).isGreaterThan(0.0).isLessThan(1.0);
        assertThat(npv).isCloseTo(df * undiscounted, within(1.0e-6));
        assertThat(npv).isGreaterThan(0.0);

        assertThat(response.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(response.path("valueDate").asText()).isEqualTo(DEMO_VALUE_DATE);
        assertThat(response.path("fixingDate").asText()).isEqualTo(DEMO_FIXING_DATE);

        JsonNode settlements = response.path("settlements");
        assertThat(settlements.size()).isEqualTo(1);
        JsonNode row = settlements.get(0);
        assertThat(row.path("index").asInt()).isEqualTo(1);
        assertThat(row.path("fixingDate").asText()).isEqualTo(DEMO_FIXING_DATE);
        assertThat(row.path("valueDate").asText()).isEqualTo(DEMO_VALUE_DATE);
        assertThat(row.path("contractedNdf").asDouble()).isEqualTo(DEMO_CONTRACTED_NDF);
        assertThat(row.path("marketNdf").asDouble()).isEqualTo(DEMO_MARKET_NDF);
        assertThat(row.path("settlementAmountUsd").asDouble())
                .isCloseTo(undiscounted, within(1.0e-6));

        JsonNode usdCurve = response.path("usdCurve");
        assertThat(usdCurve.path("currency").asText()).isEqualTo("USD");
        assertThat(usdCurve.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(usdCurve.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(usdCurve.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(usdCurve.path("curveDayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(usdCurve.path("curveReused").asBoolean()).isFalse();

        double fxDelta = response.path("fxDeltaUsd").asDouble();
        double ir01 = response.path("ir01").asDouble();
        assertThat(fxDelta).isFinite().isNotEqualTo(0.0);
        assertThat(ir01).isFinite().isNotEqualTo(0.0);
        // (F-K)/F = 1 - K/F rises with F when K > 0, so BUY_USD FX delta is positive here.
        assertThat(fxDelta).isPositive();
        // Higher USD rates → lower DF → lower positive NPV → IR01 < 0.
        assertThat(ir01).isNegative();

        assertThat(df).isCloseTo(DEMO_USD_DISCOUNT_FACTOR, within(1.0e-12));
        assertThat(undiscounted).isCloseTo(DEMO_UNDISCOUNTED, within(1.0e-9));
        assertThat(npv).isCloseTo(DEMO_NPV_USD, within(1.0e-9));
        assertThat(fxDelta).isCloseTo(DEMO_FX_DELTA_USD, within(1.0e-6));
        assertThat(ir01).isCloseTo(DEMO_IR01, within(1.0e-9));
    }

    @Test
    void sellUsdNegatesBuyUsdNpv() throws Exception {
        JsonNode buy = analyze(demoRequest());
        ObjectNode sellReq = demoRequest();
        sellReq.put("side", "SELL_USD");
        JsonNode sell = analyze(sellReq);

        assertThat(sell.path("side").asText()).isEqualTo("SELL_USD");
        assertThat(sell.path("sideLabel").asText()).isEqualTo("Sell USD / buy CNY");
        assertThat(sell.path("npvUsd").asDouble())
                .isCloseTo(-buy.path("npvUsd").asDouble(), within(1.0e-6));
        assertThat(sell.path("undiscountedSettlementUsd").asDouble())
                .isCloseTo(-buy.path("undiscountedSettlementUsd").asDouble(), within(1.0e-6));
        assertThat(sell.path("engine").asText()).isEqualTo("Cash Settlement");
    }

    @Test
    void evaluationDateMustMatchUsdCurveAsOf() throws Exception {
        ObjectNode mismatch = demoRequest();
        ((ObjectNode) mismatch.path("usdCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(mismatch,
                "usdCurve.evaluationDate 2026-11-30 must match the NDF evaluationDate 2026-12-01");
    }

    @Test
    void missingRequiredInputsAreRejected() throws Exception {
        ObjectNode missingUsdCurve = demoRequest();
        missingUsdCurve.remove("usdCurve");
        expectBadRequest(missingUsdCurve, "usdCurve is required");

        ObjectNode missingFx = demoRequest();
        missingFx.remove("fxSpot");
        expectBadRequest(missingFx, "fxSpot is required");

        ObjectNode missingContracted = demoRequest();
        missingContracted.remove("contractedNdf");
        expectBadRequest(missingContracted, "contractedNdf is required");

        ObjectNode missingMarket = demoRequest();
        missingMarket.remove("marketNdf");
        expectBadRequest(missingMarket, "marketNdf is required");
    }

    @Test
    void nonPositiveMarksAndNotionalAreRejected() throws Exception {
        ObjectNode zeroFx = demoRequest();
        zeroFx.put("fxSpot", 0.0);
        expectBadRequest(zeroFx, "fxSpot must be a positive finite number");

        ObjectNode negMarket = demoRequest();
        negMarket.put("marketNdf", -7.26);
        expectBadRequest(negMarket, "marketNdf must be a positive finite number");

        ObjectNode zeroContracted = demoRequest();
        zeroContracted.put("contractedNdf", 0.0);
        expectBadRequest(zeroContracted, "contractedNdf must be a positive finite number");

        ObjectNode zeroNotional = demoRequest();
        zeroNotional.put("usdNotional", 0.0);
        expectBadRequest(zeroNotional, "usdNotional must be a positive finite number");
    }

    @Test
    void currencyIndexSidePairAndLagMismatchesAreRejected() throws Exception {
        ObjectNode wrongUsdCurrency = demoRequest();
        ((ObjectNode) wrongUsdCurrency.path("usdCurve")).put("currency", "EUR");
        expectBadRequest(wrongUsdCurrency, "usdCurve must be USD + SOFR");

        ObjectNode wrongIndex = demoRequest();
        ((ObjectNode) wrongIndex.path("usdCurve")).put("overnightIndex", "ESTR");
        expectBadRequest(wrongIndex, "usdCurve must be USD + SOFR");

        ObjectNode rawBuyAlias = demoRequest();
        rawBuyAlias.put("side", "BUY");
        expectBadRequest(rawBuyAlias, "Unsupported side");

        ObjectNode badPair = demoRequest();
        badPair.put("pair", "USD/EUR");
        expectBadRequest(badPair, "Unsupported pair");

        ObjectNode badSettlement = demoRequest();
        badSettlement.put("settlementCurrency", "CNY");
        expectBadRequest(badSettlement, "Unsupported settlementCurrency");

        ObjectNode badQuote = demoRequest();
        badQuote.put("quoteConvention", "USD_PER_CNY");
        expectBadRequest(badQuote, "Unsupported quoteConvention");

        ObjectNode negLag = demoRequest();
        negLag.put("fixingLagDays", -1);
        expectBadRequest(negLag, "fixingLagDays must be a non-negative integer");
    }

    @Test
    void valueDateMismatchAndCurveEndAreRejected() throws Exception {
        ObjectNode badValue = demoRequest();
        badValue.put("valueDate", "2027-03-04");
        expectBadRequest(badValue, "must match the spot + tenor value date");

        ObjectNode tooLong = demoRequest();
        tooLong.put("tenor", "31Y");
        expectBadRequest(tooLong, "past the USD OIS curve end");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = ndfPreset();
        return (ObjectNode) preset.path("request").deepCopy();
    }

    private JsonNode ndfPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/fx-ndf/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing NDF preset " + DEMO_PRESET_ID);
    }

    private JsonNode analyze(JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-ndf/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-ndf/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }
}
