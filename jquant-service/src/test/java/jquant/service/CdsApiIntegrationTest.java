package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jquant.service.api.cds.CreditCurveCache;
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
class CdsApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-snr-par-spreads-demo";
    private static final double DEMO_5Y_SPREAD = 0.0090;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OisCurveCache oisCurveCache;

    @Autowired
    private CreditCurveCache creditCurveCache;

    @BeforeEach
    void clearCaches() {
        oisCurveCache.clear();
        creditCurveCache.clear();
    }

    @Test
    void healthListsCdsAfterExistingModules() throws Exception {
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
    }

    @Test
    void demoPresetIsClearlyDemoAndCarriesThePillarSet() throws Exception {
        mockMvc.perform(get("/api/v1/cds/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].creditMode").value("PAR_SPREADS"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.side").value("BUY_PROTECTION"))
                .andExpect(jsonPath("$[0].request.tenor").value("5Y"))
                .andExpect(jsonPath("$[0].request.notional").value(10_000_000.0))
                .andExpect(jsonPath("$[0].request.runningCoupon").value(0.01))
                .andExpect(jsonPath("$[0].request.engine").value("ISDA"))
                .andExpect(jsonPath("$[0].request.dateGenerationRule").value("CDS"))
                .andExpect(jsonPath("$[0].request.discountCurve").doesNotExist())
                .andExpect(jsonPath("$[0].request.creditCurve.pillars.length()").value(7))
                .andExpect(jsonPath("$[0].request.creditCurve.pillars[0].tenor").value("6M"))
                .andExpect(jsonPath("$[0].request.creditCurve.pillars[6].tenor").value("10Y"))
                .andExpect(jsonPath("$[0].request.creditCurve.pillars[4].tenor").value("5Y"))
                .andExpect(jsonPath("$[0].request.creditCurve.pillars[4].parSpread")
                        .value(DEMO_5Y_SPREAD));
    }

    @Test
    void fiveYearBuyProtectionPricesWithInternalConsistency() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("side").asText()).isEqualTo("BUY_PROTECTION");
        assertThat(response.path("notional").asDouble()).isEqualTo(10_000_000.0);
        assertThat(response.path("tenor").asText()).isEqualTo("5Y");
        assertThat(response.path("maturityDate").asText()).isEqualTo("2031-12-20");
        assertThat(response.path("runningCoupon").asDouble()).isCloseTo(0.01, within(1.0e-15));
        assertThat(response.path("upfront").asDouble()).isZero();
        assertThat(response.path("quoteConvention").asText()).isEqualTo("STANDARD_UPFRONT");
        assertThat(response.path("recoveryRate").asDouble()).isCloseTo(0.40, within(1.0e-15));
        assertThat(response.path("engine").asText()).isEqualTo("ISDA");
        assertThat(response.path("dateGenerationRule").asText()).isEqualTo("CDS");

        double npv = response.path("npv").asDouble();
        assertThat(npv).isFinite();
        // A 100 bp coupon on a 90 bp 5Y par curve is worth less than par to a buyer.
        assertThat(npv).isLessThan(0.0);
        assertThat(response.path("fairSpread").asDouble())
                .isCloseTo(DEMO_5Y_SPREAD, within(1.0e-4));
        assertThat(response.path("fairUpfront").asDouble()).isFinite();
        assertThat(response.path("couponLegNpv").asDouble()).isFinite();
        assertThat(response.path("defaultLegNpv").asDouble()).isFinite();
        assertThat(response.path("upfrontNpv").asDouble()).isFinite();
        assertThat(response.path("accrualRebateNpv").asDouble()).isFinite();
        assertThat(response.path("riskyPv01").asDouble()).isFinite();
        assertThat(response.path("cs01").isNull()).isFalse();
        assertThat(response.path("cs01").asDouble()).isFinite();
        // DON-82 verify-only: magnitude band on the 10mm PAR_SPREADS demo.
        assertThat(response.path("cs01").asDouble()).isGreaterThan(0.0);
        assertThat(Math.abs(response.path("cs01").asDouble())).isBetween(10.0, 100_000.0);
        if (!response.path("conventionalSpread").isNull()) {
            assertThat(response.path("conventionalSpread").asDouble()).isFinite().isGreaterThan(0.0);
        }

        double legSum = response.path("couponLegNpv").asDouble()
                + response.path("defaultLegNpv").asDouble()
                + response.path("upfrontNpv").asDouble()
                + response.path("accrualRebateNpv").asDouble();
        assertThat(legSum).isCloseTo(npv, within(1.0e-6));

        JsonNode discount = response.path("discountCurve");
        assertThat(discount.path("currency").asText()).isEqualTo("USD");
        assertThat(discount.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(discount.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(discount.path("curveReused").asBoolean()).isFalse();

        JsonNode credit = response.path("creditCurve");
        assertThat(credit.path("creditMode").asText()).isEqualTo("PAR_SPREADS");
        assertThat(credit.path("currency").asText()).isEqualTo("USD");
        assertThat(credit.path("recoveryRate").asDouble()).isCloseTo(0.40, within(1.0e-15));
        assertThat(credit.path("interpolation").asText()).isEqualTo("BACKWARD_FLAT");
        assertThat(credit.path("dayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(credit.path("referenceDate").asText()).isEqualTo("2026-12-01");
        // The 10Y pillar matures on a Saturday and is Following-adjusted to Monday.
        assertThat(credit.path("curveEnd").asText()).isEqualTo("2036-12-22");
        assertThat(credit.path("pillarCount").asInt()).isEqualTo(7);
        assertThat(credit.path("creditCurveReused").asBoolean()).isFalse();

        assertThat(response.path("pillars").size()).isEqualTo(7);
        assertThat(response.path("pillars").get(4).path("tenor").asText()).isEqualTo("5Y");
        assertThat(response.path("pillars").get(4).path("parSpread").asDouble())
                .isCloseTo(DEMO_5Y_SPREAD, within(1.0e-15));
        assertThat(response.path("hazardNodes").size()).isGreaterThan(7);
        for (JsonNode node : response.path("hazardNodes")) {
            assertThat(node.path("date").asText()).isNotBlank();
            assertThat(node.path("hazardRate").asDouble()).isFinite().isGreaterThanOrEqualTo(0.0);
        }

        assertThat(response.path("elapsedMs").asDouble()).isGreaterThanOrEqualTo(0.0);
        assertPremiumCashFlowsAreConsistent(response);
    }

    @Test
    void evaluationDatesMustAgree() throws Exception {
        ObjectNode curveMismatch = demoRequest();
        ((ObjectNode) curveMismatch.path("discountCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(curveMismatch, "discountCurve.evaluationDate");

        ObjectNode ticketMismatch = demoRequest();
        ticketMismatch.put("evaluationDate", "2026-12-02");
        expectBadRequest(ticketMismatch, "evaluationDate");
    }

    @Test
    void missingDiscountCurveOrParSpreadPillarsIsRejected() throws Exception {
        ObjectNode missingCurve = demoRequest();
        missingCurve.putNull("discountCurve");
        expectBadRequest(missingCurve, "discountCurve is required");

        ObjectNode missingCredit = demoRequest();
        missingCredit.putNull("creditCurve");
        expectBadRequest(missingCredit, "creditCurve.pillars are required");

        ObjectNode emptyPillars = demoRequest();
        ((ObjectNode) emptyPillars.path("creditCurve")).putArray("pillars");
        expectBadRequest(emptyPillars, "creditCurve.pillars are required");
    }

    @Test
    void explicitFlatHazardPricesWithoutPillarsOrCs01() throws Exception {
        ObjectNode request = demoRequest();
        request.put("creditMode", "FLAT_HAZARD");
        request.put("flatHazardRate", 0.0125);
        ((ObjectNode) request.path("creditCurve")).putNull("pillars");

        JsonNode response = analyze(request);
        assertThat(response.path("npv").asDouble()).isFinite();
        assertThat(response.path("engine").asText()).isEqualTo("ISDA");
        assertThat(response.path("cs01").isNull()).isTrue();
        JsonNode credit = response.path("creditCurve");
        assertThat(credit.path("creditMode").asText()).isEqualTo("FLAT_HAZARD");
        assertThat(credit.path("pillarCount").asInt()).isZero();
        assertThat(credit.path("flatHazardRate").asDouble())
                .isCloseTo(0.0125, within(1.0e-15));
        assertThat(credit.path("curveEnd").isNull()).isTrue();

        ObjectNode withoutHazard = demoRequest();
        withoutHazard.put("creditMode", "FLAT_HAZARD");
        withoutHazard.putNull("flatHazardRate");
        expectBadRequest(withoutHazard, "flatHazardRate is required");
    }

    @Test
    void cachesAreReusedAndCs01NeverGrowsTheCreditLru() throws Exception {
        JsonNode first = analyze(demoRequest());
        assertThat(first.path("discountCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(first.path("creditCurve").path("creditCurveReused").asBoolean()).isFalse();
        assertThat(first.path("cs01").isNull()).isFalse();
        assertThat(oisCurveCache.size()).isEqualTo(1);
        assertThat(creditCurveCache.size()).isEqualTo(1);

        JsonNode second = analyze(demoRequest());
        assertThat(second.path("discountCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("creditCurve").path("creditCurveReused").asBoolean()).isTrue();
        assertThat(second.path("npv").asDouble())
                .isCloseTo(first.path("npv").asDouble(), within(1.0e-9));
        assertThat(oisCurveCache.size()).isEqualTo(1);
        assertThat(creditCurveCache.size()).isEqualTo(1);
    }

    @Test
    void buyAndSellProtectionFlipNpvAndRiskSigns() throws Exception {
        JsonNode buy = analyze(demoRequest());

        ObjectNode sellRequest = demoRequest();
        sellRequest.put("side", "SELL_PROTECTION");
        JsonNode sell = analyze(sellRequest);

        assertThat(sell.path("side").asText()).isEqualTo("SELL_PROTECTION");
        assertThat(sell.path("npv").asDouble())
                .isCloseTo(-buy.path("npv").asDouble(), within(1.0e-6));
        assertThat(sell.path("riskyPv01").asDouble())
                .isCloseTo(-buy.path("riskyPv01").asDouble(), within(1.0e-9));
        assertThat(buy.path("riskyPv01").asDouble()).isLessThan(0.0);
        assertThat(sell.path("riskyPv01").asDouble()).isGreaterThan(0.0);
        assertThat(buy.path("cs01").asDouble()).isGreaterThan(0.0);
        assertThat(sell.path("cs01").asDouble()).isLessThan(0.0);
        assertThat(sell.path("cs01").asDouble())
                .isCloseTo(-buy.path("cs01").asDouble(), within(1.0e-6));
        assertThat(sell.path("fairSpread").asDouble())
                .isCloseTo(buy.path("fairSpread").asDouble(), within(1.0e-12));
    }

    @Test
    void isdaIsTheDefaultAndMidpointIsAnExplicitSecondary() throws Exception {
        JsonNode isda = analyze(demoRequest());
        assertThat(isda.path("engine").asText()).isEqualTo("ISDA");
        assertThat(isda.path("npv").asDouble()).isFinite();

        ObjectNode midpointRequest = demoRequest();
        midpointRequest.put("engine", "MIDPOINT");
        JsonNode midpoint = analyze(midpointRequest);
        assertThat(midpoint.path("engine").asText()).isEqualTo("Mid-point");
        assertThat(midpoint.path("npv").asDouble()).isFinite();
        assertThat(midpoint.path("fairSpread").asDouble()).isFinite();
        // Both engines price the same ticket on the same curves.
        assertThat(midpoint.path("npv").asDouble())
                .isCloseTo(isda.path("npv").asDouble(), within(250_000.0));
    }

    @Test
    void maturityPastEitherCurveEndIsRejected() throws Exception {
        ObjectNode pastOis = demoRequest();
        pastOis.putNull("tenor");
        pastOis.put("maturityDate", "2060-12-20");
        expectBadRequest(pastOis, "past the OIS curve end");

        ObjectNode pastCredit = demoRequest();
        pastCredit.put("tenor", "15Y");
        pastCredit.putNull("maturityDate");
        expectBadRequest(pastCredit, "past the credit curve end");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = cdsPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("discountCurve", usdSofrCurveRequest());
        return request;
    }

    private JsonNode cdsPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/cds/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing CDS preset " + DEMO_PRESET_ID);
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
        MvcResult result = mockMvc.perform(post("/api/v1/cds/single-name/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/cds/single-name/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }

    private static void assertPremiumCashFlowsAreConsistent(JsonNode response) {
        JsonNode cashFlows = response.path("cashFlows");
        assertThat(cashFlows.size()).isGreaterThan(4);
        boolean sawPremium = false;
        for (JsonNode row : cashFlows) {
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("type").asText()).isIn("PREMIUM", "UPFRONT", "ACCRUAL_REBATE");
            assertThat(row.path("discountFactor").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            assertThat(row.path("survivalProbability").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(row.path("amount").asDouble()
                                    * row.path("discountFactor").asDouble()
                                    * row.path("survivalProbability").asDouble(),
                            within(1.0e-6));
            if ("PREMIUM".equals(row.path("type").asText())) {
                sawPremium = true;
            }
        }
        assertThat(sawPremium).isTrue();
    }
}
