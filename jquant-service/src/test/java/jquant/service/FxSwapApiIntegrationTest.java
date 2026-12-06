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

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FxSwapApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-eur-fx-swap-demo";
    private static final double DEMO_FX_SPOT = 1.10;
    private static final double DEMO_NEAR_OUTRIGHT = 1.10;
    private static final double DEMO_EUR_NOTIONAL = 10_000_000.0;
    private static final String DEMO_SPOT_DATE = "2026-12-03";
    private static final String DEMO_FAR_DATE = "2027-03-03";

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
    void healthListsFxSwapLastAndPresetDescribesTwoOfficialForwards() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[9]").value("fx-forward"))
                .andExpect(jsonPath("$.modules[10]").value("sofr-capfloor"))
                .andExpect(jsonPath("$.modules[11]").value("fx-swap"))
                .andExpect(jsonPath("$.modules[12]").value("fx-ndf"));

        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/fx-swap/presets"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(1))
                        .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                        .andExpect(jsonPath("$[0].usdCurrency").value("USD"))
                        .andExpect(jsonPath("$[0].usdOvernightIndex").value("SOFR"))
                        .andExpect(jsonPath("$[0].eurCurrency").value("EUR"))
                        .andExpect(jsonPath("$[0].eurOvernightIndex").value("ESTR"))
                        .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                        .andExpect(jsonPath("$[0].request.fxSpot").value(DEMO_FX_SPOT))
                        .andExpect(jsonPath("$[0].request.fxQuoteConvention")
                                .value("DOMESTIC_PER_FOREIGN"))
                        .andExpect(jsonPath("$[0].request.side")
                                .value("BUY_EUR_NEAR_SELL_EUR_FAR"))
                        .andExpect(jsonPath("$[0].request.eurNotional").value(DEMO_EUR_NOTIONAL))
                        .andExpect(jsonPath("$[0].request.nearOutright").value(DEMO_NEAR_OUTRIGHT))
                        .andExpect(jsonPath("$[0].request.farPoints").value(0.0))
                        .andExpect(jsonPath("$[0].request.farOutright").doesNotExist())
                        .andExpect(jsonPath("$[0].request.farTenor").value("3M"))
                        .andExpect(jsonPath("$[0].request.usdCurve").doesNotExist())
                        .andExpect(jsonPath("$[0].request.eurCurve.currency").value("EUR"))
                        .andExpect(jsonPath("$[0].request.eurCurve.overnightIndex").value("ESTR"))
                        .andExpect(jsonPath("$[0].request.eurCurve.evaluationDate")
                                .value("2026-12-01"))
                        .andExpect(jsonPath("$[0].request.eurCurve.quotes.length()").value(18))
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8));

        String description = presets.get(0).path("description").asText();
        assertThat(description)
                .contains("spot-starting")
                .contains("swap points")
                .contains("two official FxForward instruments")
                .contains("not FxSwapRateHelper")
                .contains("embeds a demo EUR ESTR")
                .contains("not a cross-currency implied discount curve")
                .contains("not live market data")
                .contains("Attach the USD SOFR and EUR ESTR session curves")
                .doesNotContainIgnoringCase("experimental");
    }

    @Test
    void demoSwapPricesBothLegsAndReportsSumIdentity() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("side").asText()).isEqualTo("BUY_EUR_NEAR_SELL_EUR_FAR");
        assertThat(response.path("sideLabel").asText()).isEqualTo("Buy EUR near / Sell EUR far");
        assertThat(response.path("eurNotional").asDouble()).isEqualTo(DEMO_EUR_NOTIONAL);
        assertThat(response.path("nearUsdNotional").asDouble())
                .isCloseTo(DEMO_EUR_NOTIONAL * DEMO_NEAR_OUTRIGHT, within(1.0e-6));
        assertThat(response.path("farUsdNotional").asDouble())
                .isCloseTo(DEMO_EUR_NOTIONAL * DEMO_NEAR_OUTRIGHT, within(1.0e-6));
        assertThat(response.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(response.path("nearDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(response.path("farDate").asText()).isEqualTo(DEMO_FAR_DATE);
        assertThat(response.path("farTenor").asText()).isEqualTo("3M");
        assertThat(response.path("fxSpot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(response.path("fxQuoteConvention").asText()).isEqualTo("DOMESTIC_PER_FOREIGN");
        assertThat(response.path("usdCurrency").asText()).isEqualTo("USD");
        assertThat(response.path("eurCurrency").asText()).isEqualTo("EUR");
        assertThat(response.path("engine").asText())
                .isEqualTo("Discounting " + (char) 0x00D7 + " 2");
        assertThat(response.path("elapsedMs").asDouble()).isNotNegative();
        assertThat(response.path("disclaimer").asText())
                .contains("not live market data")
                .contains("embeds a demo EUR ESTR")
                .contains("two official FxForward instruments")
                .contains("not FxSwapRateHelper");

        assertThat(response.path("contractedNearOutright").asDouble())
                .isCloseTo(DEMO_NEAR_OUTRIGHT, within(1.0e-12));
        assertThat(response.path("contractedFarOutright").asDouble())
                .isCloseTo(DEMO_NEAR_OUTRIGHT, within(1.0e-12));
        assertThat(response.path("contractedSwapPoints").asDouble())
                .isCloseTo(0.0, within(1.0e-9));

        double fairNear = response.path("fairNearOutright").asDouble();
        double fairFar = response.path("fairFarOutright").asDouble();
        assertThat(fairNear).isFinite().isCloseTo(DEMO_FX_SPOT, within(1.0e-10));
        assertThat(fairFar).isFinite().isGreaterThan(0.0);
        assertThat(response.path("fairSwapPoints").asDouble())
                .isCloseTo((fairFar - fairNear) * 10_000.0, within(1.0e-9));

        double npvUsd = response.path("npvUsd").asDouble();
        double npvEur = response.path("npvEur").asDouble();
        double nearPvUsd = response.path("nearPvUsd").asDouble();
        double farPvUsd = response.path("farPvUsd").asDouble();
        double nearPvEur = response.path("nearPvEur").asDouble();
        double farPvEur = response.path("farPvEur").asDouble();
        assertThat(npvUsd).isFinite();
        assertThat(npvEur).isFinite();
        assertThat(response.path("fxDeltaUsd").asDouble()).isFinite().isNotEqualTo(0.0);
        assertThat(nearPvUsd).isFinite();
        assertThat(farPvUsd).isFinite();
        assertThat(nearPvEur).isFinite();
        assertThat(farPvEur).isFinite();
        // The near leg matures on the settlement date, so its official NPV is
        // zero up to floating-point noise.
        assertThat(nearPvUsd).isCloseTo(0.0, within(1.0));
        // Book NPV is the sum of the two official leg NPVs.
        assertThat(npvUsd)
                .isCloseTo(nearPvUsd + farPvUsd, within(1.0));
        assertThat(npvEur)
                .isCloseTo(nearPvEur + farPvEur, within(1.0));
        assertThat(npvEur).isCloseTo(npvUsd / DEMO_FX_SPOT, within(Math.abs(npvUsd) * 0.001 + 1.0));

        JsonNode deliveries = response.path("deliveries");
        assertThat(deliveries.size()).isEqualTo(4);
        assertDeliveryRow(deliveries.get(0), 1, "NEAR", "EUR", "RECEIVE",
                DEMO_EUR_NOTIONAL, DEMO_SPOT_DATE);
        assertDeliveryRow(deliveries.get(1), 2, "NEAR", "USD", "PAY",
                DEMO_EUR_NOTIONAL * DEMO_NEAR_OUTRIGHT, DEMO_SPOT_DATE);
        assertDeliveryRow(deliveries.get(2), 3, "FAR", "EUR", "PAY",
                DEMO_EUR_NOTIONAL, DEMO_FAR_DATE);
        assertDeliveryRow(deliveries.get(3), 4, "FAR", "USD", "RECEIVE",
                DEMO_EUR_NOTIONAL * DEMO_NEAR_OUTRIGHT, DEMO_FAR_DATE);

        JsonNode usdCurve = response.path("usdCurve");
        assertThat(usdCurve.path("currency").asText()).isEqualTo("USD");
        assertThat(usdCurve.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(usdCurve.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(usdCurve.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(usdCurve.path("curveDayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(usdCurve.path("curveReused").asBoolean()).isFalse();

        JsonNode eurCurve = response.path("eurCurve");
        assertThat(eurCurve.path("currency").asText()).isEqualTo("EUR");
        assertThat(eurCurve.path("overnightIndex").asText()).isEqualTo("ESTR");
        assertThat(eurCurve.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(eurCurve.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(eurCurve.path("curveReused").asBoolean()).isFalse();

        JsonNode fx = response.path("fx");
        assertThat(fx.path("sourceCurrency").asText()).isEqualTo("EUR");
        assertThat(fx.path("targetCurrency").asText()).isEqualTo("USD");
        assertThat(fx.path("quote").asText()).isEqualTo("USD per EUR");
        assertThat(fx.path("spot").asDouble()).isEqualTo(DEMO_FX_SPOT);
        assertThat(fx.path("quoteConvention").asText()).isEqualTo("DOMESTIC_PER_FOREIGN");
        assertThat(fx.path("spotDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(fx.path("nearDate").asText()).isEqualTo(DEMO_SPOT_DATE);
        assertThat(fx.path("farDate").asText()).isEqualTo(DEMO_FAR_DATE);
    }

    @Test
    void flippingSideNegatesNpvAndFlipsEveryDelivery() throws Exception {
        JsonNode buyNear = analyze(demoRequest());

        ObjectNode sellNearRequest = demoRequest();
        sellNearRequest.put("side", "SELL_EUR_NEAR_BUY_EUR_FAR");
        JsonNode sellNear = analyze(sellNearRequest);

        assertThat(sellNear.path("side").asText())
                .isEqualTo("SELL_EUR_NEAR_BUY_EUR_FAR");
        assertThat(sellNear.path("sideLabel").asText())
                .isEqualTo("Sell EUR near / Buy EUR far");
        assertThat(sellNear.path("npvUsd").asDouble())
                .isCloseTo(-buyNear.path("npvUsd").asDouble(), within(1.0e-6));
        assertThat(sellNear.path("npvEur").asDouble())
                .isCloseTo(-buyNear.path("npvEur").asDouble(), within(1.0e-6));
        assertThat(sellNear.path("nearPvUsd").asDouble())
                .isCloseTo(-buyNear.path("nearPvUsd").asDouble(), within(1.0e-6));
        assertThat(sellNear.path("farPvUsd").asDouble())
                .isCloseTo(-buyNear.path("farPvUsd").asDouble(), within(1.0e-6));
        assertThat(sellNear.path("fairNearOutright").asDouble())
                .isCloseTo(buyNear.path("fairNearOutright").asDouble(), within(1.0e-12));
        assertThat(sellNear.path("fairFarOutright").asDouble())
                .isCloseTo(buyNear.path("fairFarOutright").asDouble(), within(1.0e-12));
        assertThat(sellNear.path("fairSwapPoints").asDouble())
                .isCloseTo(buyNear.path("fairSwapPoints").asDouble(), within(1.0e-12));

        JsonNode deliveries = sellNear.path("deliveries");
        assertThat(deliveries.get(0).path("direction").asText()).isEqualTo("PAY");
        assertThat(deliveries.get(1).path("direction").asText()).isEqualTo("RECEIVE");
        assertThat(deliveries.get(2).path("direction").asText()).isEqualTo("RECEIVE");
        assertThat(deliveries.get(3).path("direction").asText()).isEqualTo("PAY");
    }

    @Test
    void farPointsArePrimaryAndExplicitFarOutrightWins() throws Exception {
        ObjectNode pointsOnly = demoRequest();
        pointsOnly.put("farPoints", 25.0);
        JsonNode pointsResponse = analyze(pointsOnly);
        assertThat(pointsResponse.path("contractedNearOutright").asDouble())
                .isCloseTo(DEMO_NEAR_OUTRIGHT, within(1.0e-12));
        assertThat(pointsResponse.path("contractedFarOutright").asDouble())
                .isCloseTo(DEMO_NEAR_OUTRIGHT + 25.0 / 10_000.0, within(1.0e-12));
        assertThat(pointsResponse.path("contractedSwapPoints").asDouble())
                .isCloseTo(25.0, within(1.0e-9));
        assertThat(pointsResponse.path("farUsdNotional").asDouble())
                .isCloseTo(DEMO_EUR_NOTIONAL * (DEMO_NEAR_OUTRIGHT + 25.0 / 10_000.0),
                        within(1.0e-6));

        ObjectNode explicit = demoRequest();
        explicit.put("farOutright", 1.105);
        JsonNode explicitResponse = analyze(explicit);
        assertThat(explicitResponse.path("contractedFarOutright").asDouble())
                .isCloseTo(1.105, within(1.0e-12));
        assertThat(explicitResponse.path("contractedSwapPoints").asDouble())
                .isCloseTo(50.0, within(1.0e-9));
        assertThat(explicitResponse.path("farUsdNotional").asDouble())
                .isCloseTo(DEMO_EUR_NOTIONAL * 1.105, within(1.0e-6));
    }

    @Test
    void evaluationDateMustMatchBothCurveAsOf() throws Exception {
        ObjectNode usdMismatch = demoRequest();
        ((ObjectNode) usdMismatch.path("usdCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(usdMismatch,
                "usdCurve.evaluationDate 2026-11-30 must match the FX swap evaluationDate 2026-12-01");

        ObjectNode eurMismatch = demoRequest();
        ((ObjectNode) eurMismatch.path("eurCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(eurMismatch,
                "eurCurve.evaluationDate 2026-11-30 must match the FX swap evaluationDate 2026-12-01");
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

        ObjectNode missingNear = demoRequest();
        missingNear.remove("nearOutright");
        expectBadRequest(missingNear, "nearOutright is required");
    }

    @Test
    void nonPositiveRatesAndNotionalsAreRejected() throws Exception {
        ObjectNode zeroFx = demoRequest();
        zeroFx.put("fxSpot", 0.0);
        expectBadRequest(zeroFx, "fxSpot must be a positive finite number");

        ObjectNode negativeFx = demoRequest();
        negativeFx.put("fxSpot", -1.10);
        expectBadRequest(negativeFx, "fxSpot must be a positive finite number");

        ObjectNode zeroNear = demoRequest();
        zeroNear.put("nearOutright", 0.0);
        expectBadRequest(zeroNear, "nearOutright must be a positive finite number");

        ObjectNode zeroEurNotional = demoRequest();
        zeroEurNotional.put("eurNotional", 0.0);
        expectBadRequest(zeroEurNotional, "eurNotional must be a positive finite number");

        ObjectNode zeroFar = demoRequest();
        zeroFar.put("farOutright", 0.0);
        expectBadRequest(zeroFar, "farOutright must be a positive finite number");

        ObjectNode pointsImplyNegativeFar = demoRequest();
        pointsImplyNegativeFar.put("farPoints", -20_000.0);
        expectBadRequest(pointsImplyNegativeFar, "imply a non-positive far outright");
    }

    @Test
    void currencyIndexAndSideMismatchesAreRejected() throws Exception {
        ObjectNode wrongUsdCurrency = demoRequest();
        ((ObjectNode) wrongUsdCurrency.path("usdCurve")).put("currency", "EUR");
        expectBadRequest(wrongUsdCurrency, "usdCurve must be USD + SOFR");

        ObjectNode wrongUsdIndex = demoRequest();
        ((ObjectNode) wrongUsdIndex.path("usdCurve")).put("overnightIndex", "ESTR");
        expectBadRequest(wrongUsdIndex, "usdCurve must be USD + SOFR");

        ObjectNode wrongEurIndex = demoRequest();
        ((ObjectNode) wrongEurIndex.path("eurCurve")).put("overnightIndex", "SOFR");
        expectBadRequest(wrongEurIndex, "eurCurve must be EUR + ESTR");

        ObjectNode wrongEurCurrency = demoRequest();
        ((ObjectNode) wrongEurCurrency.path("eurCurve")).put("currency", "USD");
        expectBadRequest(wrongEurCurrency, "eurCurve must be EUR + ESTR");

        ObjectNode rawBuy = demoRequest();
        rawBuy.put("side", "BUY");
        expectBadRequest(rawBuy, "Unsupported side");

        ObjectNode rawSell = demoRequest();
        rawSell.put("side", "SELL");
        expectBadRequest(rawSell, "Unsupported side");

        ObjectNode payerReceiver = demoRequest();
        payerReceiver.put("side", "PAYER");
        expectBadRequest(payerReceiver, "Unsupported side");

        ObjectNode paySourceAlias = demoRequest();
        paySourceAlias.put("side", "paySourceCurrency");
        expectBadRequest(paySourceAlias, "Unsupported side");
    }

    @Test
    void unsupportedFarTenorIsRejected() throws Exception {
        ObjectNode fourYears = demoRequest();
        fourYears.put("farTenor", "4Y");
        expectBadRequest(fourYears, "Unsupported farTenor");

        ObjectNode overnight = demoRequest();
        overnight.put("farTenor", "ON");
        expectBadRequest(overnight, "Unsupported farTenor");

        ObjectNode blank = demoRequest();
        blank.put("farTenor", "   ");
        JsonNode response = analyze(blank);
        assertThat(response.path("farTenor").asText()).isEqualTo("3M");
    }

    @Test
    void farDatePastEitherCurveEndIsRejected() throws Exception {
        ObjectNode shortUsdCurve = demoRequest();
        JsonNode usdQuotes = shortUsdCurve.path("usdCurve").path("quotes");
        ArrayNode shortenedUsd = objectMapper.createArrayNode();
        for (int i = 0; i < 7; i++) {
            shortenedUsd.add(usdQuotes.get(i));
        }
        ((ObjectNode) shortUsdCurve.path("usdCurve")).set("quotes", shortenedUsd);
        shortUsdCurve.put("farTenor", "2Y");
        expectBadRequest(shortUsdCurve, "past the USD OIS curve end");

        ObjectNode shortEurCurve = demoRequest();
        JsonNode eurQuotes = shortEurCurve.path("eurCurve").path("quotes");
        ArrayNode shortenedEur = objectMapper.createArrayNode();
        for (int i = 0; i < 6; i++) {
            shortenedEur.add(eurQuotes.get(i));
        }
        ((ObjectNode) shortEurCurve.path("eurCurve")).set("quotes", shortenedEur);
        shortEurCurve.put("farTenor", "2Y");
        expectBadRequest(shortEurCurve, "past the EUR OIS curve end");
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

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void assertDeliveryRow(
            JsonNode row, int index, String leg, String currency, String direction,
            double notional, String valueDate) {
        assertThat(row.path("index").asInt()).isEqualTo(index);
        assertThat(row.path("leg").asText()).isEqualTo(leg);
        assertThat(row.path("currency").asText()).isEqualTo(currency);
        assertThat(row.path("direction").asText()).isEqualTo(direction);
        assertThat(row.path("notional").asDouble()).isCloseTo(notional, within(1.0e-6));
        assertThat(row.path("valueDate").asText()).isEqualTo(valueDate);
        double discountFactor = row.path("discountFactor").asDouble();
        assertThat(discountFactor).isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
        assertThat(row.path("presentValue").asDouble())
                .isCloseTo(notional * discountFactor, within(1.0e-6));
        double presentValueUsd = row.path("presentValueUsd").asDouble();
        if ("EUR".equals(currency)) {
            assertThat(presentValueUsd)
                    .isCloseTo(row.path("presentValue").asDouble() * DEMO_FX_SPOT,
                            within(1.0e-6));
        } else {
            assertThat(presentValueUsd)
                    .isCloseTo(row.path("presentValue").asDouble(), within(1.0e-12));
        }
    }

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = fxSwapPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("usdCurve", usdSofrCurveRequest());
        return request;
    }

    private JsonNode fxSwapPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/fx-swap/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8));
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing FX swap preset " + DEMO_PRESET_ID);
    }

    private ObjectNode usdSofrCurveRequest() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/curves/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8));
        for (JsonNode preset : presets) {
            if ("usd-sofr".equals(preset.path("id").asText())) {
                return (ObjectNode) preset.path("request").deepCopy();
            }
        }
        throw new AssertionError("missing curve preset usd-sofr");
    }

    private JsonNode analyze(JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-swap/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/fx-swap/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains(messageFragment);
    }
}
