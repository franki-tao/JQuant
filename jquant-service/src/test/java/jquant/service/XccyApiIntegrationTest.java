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
class XccyApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-eur-overnight-basis-demo";
    private static final double DEMO_FX_SPOT = 1.10;
    private static final double DEMO_DOMESTIC_NOTIONAL = 10_000_000.0;
    private static final double DEMO_FOREIGN_SPREAD = -0.0025;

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
    void healthListsXccyLastAndPresetIsClearlyDemo() throws Exception {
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

        mockMvc.perform(get("/api/v1/xccy/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].domesticCurrency").value("USD"))
                .andExpect(jsonPath("$[0].domesticOvernightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].foreignCurrency").value("EUR"))
                .andExpect(jsonPath("$[0].foreignOvernightIndex").value("ESTR"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("embeds a demo EUR ESTR")))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("Attach the USD SOFR and EUR ESTR session curves")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.fxSpot").value(DEMO_FX_SPOT))
                .andExpect(jsonPath("$[0].request.fxQuoteConvention").value("DOMESTIC_PER_FOREIGN"))
                .andExpect(jsonPath("$[0].request.side").value("PAY_FOREIGN"))
                .andExpect(jsonPath("$[0].request.domesticNotional").value(DEMO_DOMESTIC_NOTIONAL))
                .andExpect(jsonPath("$[0].request.foreignNotional").doesNotExist())
                .andExpect(jsonPath("$[0].request.tenor").value("5Y"))
                .andExpect(jsonPath("$[0].request.foreignSpread").value(DEMO_FOREIGN_SPREAD))
                .andExpect(jsonPath("$[0].request.domesticSpread").value(0.0))
                .andExpect(jsonPath("$[0].request.gearing").value(1.0))
                .andExpect(jsonPath("$[0].request.mode").value("CONSTANT_NOTIONAL"))
                .andExpect(jsonPath("$[0].request.startDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.endDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.domesticCurve").doesNotExist())
                .andExpect(jsonPath("$[0].request.foreignCurve.currency").value("EUR"))
                .andExpect(jsonPath("$[0].request.foreignCurve.overnightIndex").value("ESTR"))
                .andExpect(jsonPath("$[0].request.foreignCurve.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.foreignCurve.quotes.length()").value(18));
    }

    @Test
    void fiveYearPayForeignBasisSwapPricesWithInternalConsistency() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("side").asText()).isEqualTo("PAY_FOREIGN");
        assertThat(response.path("domesticNotional").asDouble()).isEqualTo(DEMO_DOMESTIC_NOTIONAL);
        double foreignNotional = response.path("foreignNotional").asDouble();
        assertThat(foreignNotional)
                .isCloseTo(DEMO_DOMESTIC_NOTIONAL / DEMO_FX_SPOT, within(1.0e-6));
        assertThat(response.path("startDate").asText()).isEqualTo("2026-12-03");
        assertThat(response.path("endDate").asText()).isEqualTo("2031-12-03");
        assertThat(response.path("tenor").asText()).isEqualTo("5Y");
        assertThat(response.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(response.path("fxQuoteConvention").asText()).isEqualTo("DOMESTIC_PER_FOREIGN");
        assertThat(response.path("domesticCurrency").asText()).isEqualTo("USD");
        assertThat(response.path("foreignCurrency").asText()).isEqualTo("EUR");
        assertThat(response.path("domesticIndex").asText()).isEqualTo("SOFR");
        assertThat(response.path("foreignIndex").asText()).isEqualTo("ESTR");
        assertThat(response.path("foreignSpread").asDouble()).isEqualTo(DEMO_FOREIGN_SPREAD);
        assertThat(response.path("domesticSpread").asDouble()).isZero();
        assertThat(response.path("gearing").asDouble()).isEqualTo(1.0);
        assertThat(response.path("engine").asText()).isEqualTo("Discounting");
        assertThat(response.path("mode").asText()).isEqualTo("CONSTANT_NOTIONAL");
        assertThat(response.path("resettableLeg").isNull()).isTrue();
        assertThat(response.path("fxResetFixingDays").isNull()).isTrue();
        assertThat(response.path("fxResets").size()).isZero();

        double npv = response.path("npv").asDouble();
        double payLegNpvUsd = response.path("payLegNpvUsd").asDouble();
        double receiveLegNpvUsd = response.path("receiveLegNpvUsd").asDouble();
        double payLegNpvInCcy = response.path("payLegNpvInCcy").asDouble();
        double receiveLegNpvInCcy = response.path("receiveLegNpvInCcy").asDouble();
        assertThat(npv).isFinite();
        assertThat(payLegNpvUsd).isFinite();
        assertThat(receiveLegNpvUsd).isFinite();
        assertThat(payLegNpvUsd + receiveLegNpvUsd).isCloseTo(npv, within(1.0e-6));
        assertThat(payLegNpvUsd).isCloseTo(payLegNpvInCcy * DEMO_FX_SPOT, within(1.0e-6));
        assertThat(receiveLegNpvUsd).isCloseTo(receiveLegNpvInCcy, within(1.0e-6));

        double usdIr01 = response.path("usdIr01").asDouble();
        double eurIr01 = response.path("eurIr01").asDouble();
        double fxDeltaUsd = response.path("fxDeltaUsd").asDouble();
        assertThat(usdIr01).isFinite().isNotEqualTo(0.0);
        assertThat(eurIr01).isFinite().isNotEqualTo(0.0);
        assertThat(fxDeltaUsd).isFinite().isNotEqualTo(0.0);
        assertBucketedIr01(response, usdIr01, eurIr01);

        double fairForeignSpread = response.path("fairForeignSpread").asDouble();
        double fairDomesticSpread = response.path("fairDomesticSpread").asDouble();
        assertThat(fairForeignSpread).isFinite();
        assertThat(fairDomesticSpread).isFinite();

        JsonNode domestic = response.path("domesticCurve");
        assertThat(domestic.path("currency").asText()).isEqualTo("USD");
        assertThat(domestic.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(domestic.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(domestic.path("curveReused").asBoolean()).isFalse();
        assertThat(domestic.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(domestic.path("fxQuoteConvention").asText()).isEqualTo("DOMESTIC_PER_FOREIGN");

        JsonNode foreign = response.path("foreignCurve");
        assertThat(foreign.path("currency").asText()).isEqualTo("EUR");
        assertThat(foreign.path("overnightIndex").asText()).isEqualTo("ESTR");
        assertThat(foreign.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(foreign.path("curveReused").asBoolean()).isFalse();
        assertThat(foreign.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);

        JsonNode payCashFlows = response.path("payLegCashFlows");
        JsonNode receiveCashFlows = response.path("receiveLegCashFlows");
        assertThat(payCashFlows.size()).isEqualTo(22);
        assertThat(receiveCashFlows.size()).isEqualTo(22);
        assertLegCashFlows(payCashFlows, "EUR", DEMO_FX_SPOT);
        assertLegCashFlows(receiveCashFlows, "USD", 1.0);
        assertNotionalExchanges(payCashFlows, "EUR", -foreignNotional, foreignNotional);
        assertNotionalExchanges(receiveCashFlows, "USD",
                -DEMO_DOMESTIC_NOTIONAL, DEMO_DOMESTIC_NOTIONAL);
    }

    @Test
    void evaluationDateMustMatchBothCurveAsOf() throws Exception {
        ObjectNode domesticMismatch = demoRequest();
        ((ObjectNode) domesticMismatch.path("domesticCurve"))
                .put("evaluationDate", "2026-11-30");
        expectBadRequest(domesticMismatch,
                "domesticCurve.evaluationDate 2026-11-30 must match the XCCY evaluationDate 2026-12-01");

        ObjectNode foreignMismatch = demoRequest();
        ((ObjectNode) foreignMismatch.path("foreignCurve"))
                .put("evaluationDate", "2026-11-30");
        expectBadRequest(foreignMismatch,
                "foreignCurve.evaluationDate 2026-11-30 must match the XCCY evaluationDate 2026-12-01");
    }

    @Test
    void missingRequiredInputsAreRejected() throws Exception {
        ObjectNode missingDomestic = demoRequest();
        missingDomestic.remove("domesticCurve");
        expectBadRequest(missingDomestic, "domesticCurve is required");

        ObjectNode missingForeign = demoRequest();
        missingForeign.remove("foreignCurve");
        expectBadRequest(missingForeign, "foreignCurve is required");

        ObjectNode missingFx = demoRequest();
        missingFx.remove("fxSpot");
        expectBadRequest(missingFx, "fxSpot is required");
    }

    @Test
    void nonPositiveFxSpotIsRejected() throws Exception {
        ObjectNode zero = demoRequest();
        zero.put("fxSpot", 0.0);
        expectBadRequest(zero, "fxSpot must be a positive finite number");

        ObjectNode negative = demoRequest();
        negative.put("fxSpot", -1.10);
        expectBadRequest(negative, "fxSpot must be a positive finite number");
    }

    @Test
    void currencyAndIndexMismatchesAreRejected() throws Exception {
        ObjectNode wrongDomesticCurrency = demoRequest();
        ((ObjectNode) wrongDomesticCurrency.path("domesticCurve"))
                .put("currency", "EUR");
        expectBadRequest(wrongDomesticCurrency, "domesticCurve must be USD + SOFR");

        ObjectNode wrongForeignIndex = demoRequest();
        ((ObjectNode) wrongForeignIndex.path("foreignCurve"))
                .put("overnightIndex", "SOFR");
        expectBadRequest(wrongForeignIndex, "foreignCurve must be EUR + ESTR");

        ObjectNode rawPayerAlias = demoRequest();
        rawPayerAlias.put("side", "PAYER");
        expectBadRequest(rawPayerAlias, "PAYER and RECEIVER aliases are not accepted");
    }

    @Test
    void maturityPastEitherCurveEndIsRejected() throws Exception {
        ObjectNode tooLong = demoRequest();
        tooLong.put("tenor", "31Y");
        expectBadRequest(tooLong, "past the domestic OIS curve end");

        ObjectNode shortForeignCurve = demoRequest();
        JsonNode allQuotes = shortForeignCurve.path("foreignCurve").path("quotes");
        ArrayNode shortened = objectMapper.createArrayNode();
        for (int i = 0; i < 6; i++) {
            shortened.add(allQuotes.get(i));
        }
        ((ObjectNode) shortForeignCurve.path("foreignCurve")).set("quotes", shortened);
        expectBadRequest(shortForeignCurve, "past the foreign OIS curve end");
    }

    @Test
    void secondIdenticalRequestReusesBothCurves() throws Exception {
        ObjectNode request = demoRequest();
        JsonNode first = analyze(request);
        assertThat(oisCurveCache.size()).isEqualTo(2);
        assertThat(first.path("domesticCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(first.path("foreignCurve").path("curveReused").asBoolean()).isFalse();

        JsonNode second = analyze(request);
        assertThat(oisCurveCache.size()).isEqualTo(2);
        assertThat(second.path("domesticCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("foreignCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("npv").asDouble())
                .isCloseTo(first.path("npv").asDouble(), within(1.0e-9));
    }

    @Test
    void flippingSideNegatesNpvAndKeepsFairEurSpread() throws Exception {
        JsonNode payForeign = analyze(demoRequest());

        ObjectNode payDomesticRequest = demoRequest();
        payDomesticRequest.put("side", "PAY_DOMESTIC");
        JsonNode payDomestic = analyze(payDomesticRequest);

        assertThat(payDomestic.path("side").asText()).isEqualTo("PAY_DOMESTIC");
        assertThat(payDomestic.path("npv").asDouble())
                .isCloseTo(-payForeign.path("npv").asDouble(), within(1.0e-6));
        assertThat(payDomestic.path("fairForeignSpread").asDouble())
                .isCloseTo(payForeign.path("fairForeignSpread").asDouble(), within(1.0e-12));
        assertThat(payDomestic.path("fairDomesticSpread").asDouble())
                .isCloseTo(payForeign.path("fairDomesticSpread").asDouble(), within(1.0e-12));
        assertThat(payDomestic.path("foreignNotional").asDouble())
                .isEqualTo(payForeign.path("foreignNotional").asDouble());
        assertThat(payDomestic.path("payLegCashFlows").get(0).path("currency").asText())
                .isEqualTo("USD");
        assertThat(payDomestic.path("receiveLegCashFlows").get(0).path("currency").asText())
                .isEqualTo("EUR");
    }

    @Test
    void foreignNotionalDefaultsToDomesticOverFxSpot() throws Exception {
        JsonNode response = analyze(demoRequest());
        assertThat(response.path("foreignNotional").asDouble())
                .isCloseTo(DEMO_DOMESTIC_NOTIONAL / DEMO_FX_SPOT, within(1.0e-6));

        ObjectNode explicit = demoRequest();
        explicit.put("foreignNotional", 5_000_000.0);
        JsonNode explicitResponse = analyze(explicit);
        assertThat(explicitResponse.path("foreignNotional").asDouble()).isEqualTo(5_000_000.0);
    }

    @Test
    void repricingAtFairEurSpreadZeroesNpv() throws Exception {
        JsonNode first = analyze(demoRequest());
        double fairEurSpread = first.path("fairForeignSpread").asDouble();
        assertThat(fairEurSpread).isFinite();

        ObjectNode reprice = demoRequest();
        reprice.put("foreignSpread", fairEurSpread);
        JsonNode second = analyze(reprice);

        assertThat(second.path("npv").asDouble()).isCloseTo(0.0, within(1.0));
        assertThat(second.path("fairForeignSpread").asDouble())
                .isCloseTo(fairEurSpread, within(1.0e-12));
    }

    // ------------------------------------------------------------------
    // Mark-to-market mode (USD-resetting leg)
    // ------------------------------------------------------------------

    @Test
    void markToMarketDemoPricesWithUsdResetLeg() throws Exception {
        JsonNode response = analyze(mtmRequest());

        assertThat(response.path("mode").asText()).isEqualTo("MARK_TO_MARKET");
        assertThat(response.path("engine").asText()).isEqualTo("Discounting MtM");
        assertThat(response.path("resettableLeg").asText()).isEqualTo("DOMESTIC");
        assertThat(response.path("fxResetFixingDays").asInt()).isZero();
        assertThat(response.path("side").asText()).isEqualTo("PAY_FOREIGN");
        assertThat(response.path("npv").asDouble()).isFinite();
        assertThat(response.path("fairForeignSpread").asDouble()).isFinite();
        assertThat(response.path("fairDomesticSpread").asDouble()).isFinite();
        double usdIr01 = response.path("usdIr01").asDouble();
        double eurIr01 = response.path("eurIr01").asDouble();
        assertThat(usdIr01).isFinite().isNotEqualTo(0.0);
        assertThat(eurIr01).isFinite().isNotEqualTo(0.0);
        assertThat(response.path("fxDeltaUsd").asDouble()).isFinite().isNotEqualTo(0.0);
        assertBucketedIr01(response, usdIr01, eurIr01);

        JsonNode resets = response.path("fxResets");
        assertThat(resets.size()).isEqualTo(20);
        for (JsonNode row : resets) {
            assertThat(row.path("resetDate").asText()).isNotBlank();
            assertThat(row.path("valueDate").asText()).isNotBlank();
            assertThat(row.path("fxRate").asDouble()).isFinite()
                    .isGreaterThan(0.0);
            assertThat(row.path("notionalUsd").asDouble()).isFinite()
                    .isGreaterThan(0.0);
        }

        JsonNode payCashFlows = response.path("payLegCashFlows");
        JsonNode receiveCashFlows = response.path("receiveLegCashFlows");
        assertThat(payCashFlows.size()).isEqualTo(22);
        assertThat(receiveCashFlows.size()).isEqualTo(41);
        assertLegCashFlows(payCashFlows, "EUR", DEMO_FX_SPOT);
        assertLegCashFlows(receiveCashFlows, "USD", 1.0);
        assertThat(payCashFlows.get(0).path("type").asText())
                .isEqualTo("NOTIONAL_EXCHANGE");
        assertThat(receiveCashFlows.get(0).path("type").asText())
                .isEqualTo("NOTIONAL_EXCHANGE");
        assertThat(receiveCashFlows.get(receiveCashFlows.size() - 1)
                .path("type").asText()).isEqualTo("NOTIONAL_EXCHANGE");
    }

    @Test
    void markToMarketFlippingSideNegatesNpv() throws Exception {
        JsonNode payForeign = analyze(mtmRequest());

        ObjectNode payDomesticRequest = mtmRequest();
        payDomesticRequest.put("side", "PAY_DOMESTIC");
        JsonNode payDomestic = analyze(payDomesticRequest);

        assertThat(payDomestic.path("mode").asText()).isEqualTo("MARK_TO_MARKET");
        assertThat(payDomestic.path("npv").asDouble())
                .isCloseTo(-payForeign.path("npv").asDouble(), within(1.0e-6));
        assertThat(payDomestic.path("fairForeignSpread").asDouble())
                .isCloseTo(payForeign.path("fairForeignSpread").asDouble(), within(1.0e-12));
        assertThat(payDomestic.path("fairDomesticSpread").asDouble())
                .isCloseTo(payForeign.path("fairDomesticSpread").asDouble(), within(1.0e-12));
        assertThat(payDomestic.path("resettableLeg").asText()).isEqualTo("DOMESTIC");
        assertThat(payDomestic.path("fxResets").size()).isEqualTo(20);
        assertThat(payDomestic.path("payLegCashFlows").get(0).path("currency").asText())
                .isEqualTo("USD");
        assertThat(payDomestic.path("receiveLegCashFlows").get(0).path("currency").asText())
                .isEqualTo("EUR");
    }

    @Test
    void markToMarketRepricingAtFairEurSpreadZeroesNpv() throws Exception {
        JsonNode first = analyze(mtmRequest());
        double fairEurSpread = first.path("fairForeignSpread").asDouble();
        assertThat(fairEurSpread).isFinite();

        ObjectNode reprice = mtmRequest();
        reprice.put("foreignSpread", fairEurSpread);
        JsonNode second = analyze(reprice);

        assertThat(second.path("mode").asText()).isEqualTo("MARK_TO_MARKET");
        assertThat(second.path("npv").asDouble()).isCloseTo(0.0, within(1.0));
        assertThat(second.path("fairForeignSpread").asDouble())
                .isCloseTo(fairEurSpread, within(1.0e-12));
    }

    @Test
    void markToMarketStillRequiresCurvesAndSpot() throws Exception {
        ObjectNode missingDomestic = mtmRequest();
        missingDomestic.remove("domesticCurve");
        expectBadRequest(missingDomestic, "domesticCurve is required");

        ObjectNode missingForeign = mtmRequest();
        missingForeign.remove("foreignCurve");
        expectBadRequest(missingForeign, "foreignCurve is required");

        ObjectNode missingSpot = mtmRequest();
        missingSpot.remove("fxSpot");
        expectBadRequest(missingSpot, "fxSpot is required");

        ObjectNode wrongDomestic = mtmRequest();
        ((ObjectNode) wrongDomestic.path("domesticCurve")).put("currency", "EUR");
        expectBadRequest(wrongDomestic, "domesticCurve must be USD + SOFR");
    }

    @Test
    void unknownModeIsRejected() throws Exception {
        ObjectNode unknown = demoRequest();
        unknown.put("mode", "SEMI_ANNUAL");
        expectBadRequest(unknown, "Unsupported mode: SEMI_ANNUAL");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = xccyPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("domesticCurve", usdSofrCurveRequest());
        return request;
    }

    private ObjectNode mtmRequest() throws Exception {
        ObjectNode request = demoRequest();
        request.put("mode", "MARK_TO_MARKET");
        return request;
    }

    private JsonNode xccyPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/xccy/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing XCCY preset " + DEMO_PRESET_ID);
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
        MvcResult result = mockMvc.perform(post("/api/v1/xccy/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/xccy/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }

    private static void assertLegCashFlows(
            JsonNode cashFlows, String currency, double toUsd) {
        for (JsonNode row : cashFlows) {
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("type").asText())
                    .isIn("INTEREST", "NOTIONAL_EXCHANGE");
            assertThat(row.path("currency").asText()).isEqualTo(currency);
            assertThat(row.path("amount").asDouble()).isFinite();
            assertThat(row.path("discountFactor").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(row.path("amount").asDouble()
                                    * row.path("discountFactor").asDouble(),
                            within(1.0e-6));
            assertThat(row.path("presentValueUsd").asDouble())
                    .isCloseTo(row.path("presentValue").asDouble() * toUsd,
                            within(1.0e-6));
        }
    }

    private static void assertNotionalExchanges(
            JsonNode cashFlows, String currency, double initialAmount, double finalAmount) {
        JsonNode first = cashFlows.get(0);
        JsonNode last = cashFlows.get(cashFlows.size() - 1);
        assertThat(first.path("type").asText()).isEqualTo("NOTIONAL_EXCHANGE");
        assertThat(first.path("currency").asText()).isEqualTo(currency);
        assertThat(first.path("amount").asDouble()).isCloseTo(initialAmount, within(1.0e-6));
        assertThat(last.path("type").asText()).isEqualTo("NOTIONAL_EXCHANGE");
        assertThat(last.path("currency").asText()).isEqualTo(currency);
        assertThat(last.path("amount").asDouble()).isCloseTo(finalAmount, within(1.0e-6));
    }
    private static void assertBucketedIr01(JsonNode response, double usdIr01, double eurIr01) {
        JsonNode usdBuckets = response.path("usdBucketedIr01");
        JsonNode eurBuckets = response.path("eurBucketedIr01");
        assertThat(usdBuckets.isArray()).isTrue();
        assertThat(eurBuckets.isArray()).isTrue();
        assertThat(usdBuckets.size()).isEqualTo(12);
        assertThat(eurBuckets.size()).isEqualTo(12);
        double usdSum = 0.0;
        double eurSum = 0.0;
        for (int i = 0; i < 12; i++) {
            double u = usdBuckets.get(i).path("ir01").asDouble();
            double e = eurBuckets.get(i).path("ir01").asDouble();
            assertThat(u).isFinite();
            assertThat(e).isFinite();
            usdSum += u;
            eurSum += e;
        }
        double usdRel = Math.abs(usdSum - usdIr01) / Math.max(Math.abs(usdIr01), 1.0);
        double eurRel = Math.abs(eurSum - eurIr01) / Math.max(Math.abs(eurIr01), 1.0);
        System.out.println("DON-83 XCCY bucket sums: usdSum=" + usdSum + " usdIr01=" + usdIr01
                + " usdRel=" + usdRel + " eurSum=" + eurSum + " eurIr01=" + eurIr01
                + " eurRel=" + eurRel);
        assertThat(usdRel)
                .as("USD bucket sum vs usdIr01 relative gap=%s sum=%s ir01=%s", usdRel, usdSum, usdIr01)
                .isLessThan(0.25);
        assertThat(eurRel)
                .as("EUR bucket sum vs eurIr01 relative gap=%s sum=%s ir01=%s", eurRel, eurSum, eurIr01)
                .isLessThan(0.25);
    }

}
