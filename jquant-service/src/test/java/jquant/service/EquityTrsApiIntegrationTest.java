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
class EquityTrsApiIntegrationTest {

    private static final String DEMO_PRESET_ID = "usd-equity-trs-sofr-demo";
    private static final double DEMO_SPOT = 5800.0;
    private static final double DEMO_DIVIDEND_YIELD = 0.0140;
    private static final double DEMO_NOTIONAL = 10_000_000.0;
    private static final double DEMO_MARGIN = 0.0035;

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
    void healthListsEquityTrsLastAndPresetIsClearlyDemo() throws Exception {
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

        mockMvc.perform(get("/api/v1/equity-trs/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(DEMO_PRESET_ID))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].description").value(
                        org.hamcrest.Matchers.containsString("not live market data")))
                .andExpect(jsonPath("$[0].request.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$[0].request.equity.name").value("USD-DEMO-LARGECAP"))
                .andExpect(jsonPath("$[0].request.equity.calendar").value("US_NYSE"))
                .andExpect(jsonPath("$[0].request.equity.currency").value("USD"))
                .andExpect(jsonPath("$[0].request.equity.spot").value(DEMO_SPOT))
                .andExpect(jsonPath("$[0].request.equity.dividendYield").value(DEMO_DIVIDEND_YIELD))
                .andExpect(jsonPath("$[0].request.equity.dividendDayCounter").value("ACT_365F"))
                .andExpect(jsonPath("$[0].request.side").value("RECEIVE_EQUITY"))
                .andExpect(jsonPath("$[0].request.notional").value(DEMO_NOTIONAL))
                .andExpect(jsonPath("$[0].request.tenor").value("1Y"))
                .andExpect(jsonPath("$[0].request.margin").value(DEMO_MARGIN))
                .andExpect(jsonPath("$[0].request.gearing").value(1.0))
                .andExpect(jsonPath("$[0].request.equityPaymentFrequency").value("ONCE"))
                .andExpect(jsonPath("$[0].request.fundingDayCounter").value("ACT_360"))
                .andExpect(jsonPath("$[0].request.paymentConvention").value("FOLLOWING"))
                .andExpect(jsonPath("$[0].request.paymentDelay").value(0))
                .andExpect(jsonPath("$[0].request.startDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.endDate").doesNotExist())
                .andExpect(jsonPath("$[0].request.discountCurve").doesNotExist());
    }

    @Test
    void oneYearReceiveEquityTrsPricesWithInternalConsistency() throws Exception {
        JsonNode response = analyze(demoRequest());

        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("side").asText()).isEqualTo("RECEIVE_EQUITY");
        assertThat(response.path("notional").asDouble()).isEqualTo(DEMO_NOTIONAL);
        assertThat(response.path("startDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("endDate").asText()).isEqualTo("2027-12-01");
        assertThat(response.path("tenor").asText()).isEqualTo("1Y");
        assertThat(response.path("margin").asDouble()).isCloseTo(DEMO_MARGIN, within(1.0e-15));
        assertThat(response.path("gearing").asDouble()).isCloseTo(1.0, within(1.0e-15));
        assertThat(response.path("equityPaymentFrequency").asText()).isEqualTo("ONCE");
        assertThat(response.path("fundingDayCounter").asText()).isEqualTo("ACT_360");
        assertThat(response.path("fundingIndex").asText()).isEqualTo("SOFR");
        assertThat(response.path("paymentConvention").asText()).isEqualTo("FOLLOWING");
        assertThat(response.path("paymentDelay").asInt()).isZero();
        assertThat(response.path("equityName").asText()).isEqualTo("USD-DEMO-LARGECAP");
        assertThat(response.path("equityCalendar").asText()).isEqualTo("US_NYSE");
        assertThat(response.path("equityCurrency").asText()).isEqualTo("USD");
        assertThat(response.path("spot").asDouble()).isEqualTo(DEMO_SPOT);
        assertThat(response.path("dividendYield").asDouble()).isEqualTo(DEMO_DIVIDEND_YIELD);
        assertThat(response.path("dividendDayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(response.path("engine").asText()).isEqualTo("Discounting");

        double npv = response.path("npv").asDouble();
        double equityLegNpv = response.path("equityLegNpv").asDouble();
        double interestRateLegNpv = response.path("interestRateLegNpv").asDouble();
        assertThat(npv).isFinite();
        assertThat(equityLegNpv).isFinite();
        assertThat(interestRateLegNpv).isFinite();
        assertThat(equityLegNpv + interestRateLegNpv).isCloseTo(npv, within(1.0e-6));

        double fairMargin = response.path("fairMargin").asDouble();
        assertThat(fairMargin).isFinite();

        double startLevel = response.path("equityStartLevel").asDouble();
        double endLevel = response.path("equityEndLevel").asDouble();
        assertThat(startLevel).isCloseTo(DEMO_SPOT, within(1.0e-9));
        assertThat(endLevel).isFinite().isGreaterThan(0.0);
        assertThat(response.path("startLevelSource").asText()).isEqualTo("SPOT_PROXY");
        assertThat(response.path("endLevelSource").asText()).isEqualTo("FORECAST");
        assertThat(response.path("impliedEquityReturn").asDouble())
                .isCloseTo(endLevel / startLevel - 1.0, within(1.0e-12));

        JsonNode discount = response.path("discountCurve");
        assertThat(discount.path("currency").asText()).isEqualTo("USD");
        assertThat(discount.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(discount.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(discount.path("curveReused").asBoolean()).isFalse();

        JsonNode equity = response.path("equity");
        assertThat(equity.path("indexName").asText()).isEqualTo("USD-DEMO-LARGECAP");
        assertThat(equity.path("calendar").asText()).isEqualTo("US_NYSE");
        assertThat(equity.path("currency").asText()).isEqualTo("USD");
        assertThat(equity.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(equity.path("spot").asDouble()).isEqualTo(DEMO_SPOT);
        assertThat(equity.path("dividendYield").asDouble()).isEqualTo(DEMO_DIVIDEND_YIELD);
        assertThat(equity.path("dividendDayCounter").asText()).isEqualTo("ACT_365F");

        assertEquityCashFlows(response, 1);
        assertFundingCashFlows(response, 4);
        assertThat(response.path("elapsedMs").asDouble()).isGreaterThanOrEqualTo(0.0);
    }

    @Test
    void evaluationDatesMustAgree() throws Exception {
        ObjectNode curveMismatch = demoRequest();
        ((ObjectNode) curveMismatch.path("discountCurve")).put("evaluationDate", "2026-11-30");
        expectBadRequest(curveMismatch, "discountCurve.evaluationDate");

        ObjectNode ticketMismatch = demoRequest();
        ticketMismatch.put("evaluationDate", "2026-12-02");
        expectBadRequest(ticketMismatch, "discountCurve.evaluationDate");
    }

    @Test
    void missingDiscountCurveIsRejected() throws Exception {
        ObjectNode missingCurve = demoRequest();
        missingCurve.putNull("discountCurve");
        expectBadRequest(missingCurve, "discountCurve is required");

        ObjectNode missingEquity = demoRequest();
        missingEquity.putNull("equity");
        expectBadRequest(missingEquity, "equity is required");
    }

    @Test
    void spotAndDividendYieldAreRequiredButZeroYieldIsValid() throws Exception {
        ObjectNode missingSpot = demoRequest();
        ((ObjectNode) missingSpot.path("equity")).putNull("spot");
        expectBadRequest(missingSpot, "equity.spot is required");

        ObjectNode nonPositiveSpot = demoRequest();
        ((ObjectNode) nonPositiveSpot.path("equity")).put("spot", 0.0);
        expectBadRequest(nonPositiveSpot, "equity.spot must be a positive finite number");

        ObjectNode omittedYield = demoRequest();
        ((ObjectNode) omittedYield.path("equity")).remove("dividendYield");
        expectBadRequest(omittedYield, "equity.dividendYield is required");

        ObjectNode nullYield = demoRequest();
        ((ObjectNode) nullYield.path("equity")).putNull("dividendYield");
        expectBadRequest(nullYield, "equity.dividendYield is required");

        ObjectNode zeroYield = demoRequest();
        ((ObjectNode) zeroYield.path("equity")).put("dividendYield", 0.0);
        JsonNode response = analyze(zeroYield);
        assertThat(response.path("dividendYield").asDouble()).isZero();
        assertThat(response.path("npv").asDouble()).isFinite();
        assertThat(response.path("equityStartLevel").asDouble())
                .isCloseTo(DEMO_SPOT, within(1.0e-9));
    }

    @Test
    void startBeforeEvaluationDateIsRejected() throws Exception {
        ObjectNode seasoned = demoRequest();
        seasoned.put("startDate", "2026-11-30");
        expectBadRequest(seasoned, "must not be before the evaluationDate");
    }

    @Test
    void trueForwardStartIsRejected() throws Exception {
        ObjectNode forwardStart = demoRequest();
        forwardStart.put("startDate", "2026-12-02");
        expectBadRequest(forwardStart, "after the rolled spot date");
    }

    @Test
    void maturityPastTheOisCurveEndIsRejected() throws Exception {
        ObjectNode pastCurve = demoRequest();
        pastCurve.put("tenor", "40Y");
        expectBadRequest(pastCurve, "past the OIS curve end");
    }

    @Test
    void currencyMustMatchTheCurve() throws Exception {
        ObjectNode mismatch = demoRequest();
        ((ObjectNode) mismatch.path("equity")).put("currency", "EUR");
        expectBadRequest(mismatch, "must match the discount curve currency");
    }

    @Test
    void identicalRequestsReuseTheOisCurveWithoutGrowingTheLru() throws Exception {
        JsonNode first = analyze(demoRequest());
        assertThat(first.path("discountCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(oisCurveCache.size()).isEqualTo(1);

        JsonNode second = analyze(demoRequest());
        assertThat(second.path("discountCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(second.path("npv").asDouble())
                .isCloseTo(first.path("npv").asDouble(), within(1.0e-9));
        assertThat(oisCurveCache.size()).isEqualTo(1);
    }

    @Test
    void receiveAndPayEquityFlipNpvAndLegSignsButShareTheFairMargin() throws Exception {
        JsonNode receive = analyze(demoRequest());

        ObjectNode payRequest = demoRequest();
        payRequest.put("side", "PAY_EQUITY");
        JsonNode pay = analyze(payRequest);

        assertThat(pay.path("side").asText()).isEqualTo("PAY_EQUITY");
        assertThat(pay.path("npv").asDouble())
                .isCloseTo(-receive.path("npv").asDouble(), within(1.0e-6));
        assertThat(pay.path("equityLegNpv").asDouble())
                .isCloseTo(-receive.path("equityLegNpv").asDouble(), within(1.0e-6));
        assertThat(pay.path("interestRateLegNpv").asDouble())
                .isCloseTo(-receive.path("interestRateLegNpv").asDouble(), within(1.0e-6));
        assertThat(receive.path("equityLegNpv").asDouble()).isGreaterThan(0.0);
        assertThat(pay.path("equityLegNpv").asDouble()).isLessThan(0.0);
        assertThat(pay.path("fairMargin").asDouble())
                .isCloseTo(receive.path("fairMargin").asDouble(), within(1.0e-8));
    }

    @Test
    void fairMarginRepricesTheSameTicketToPar() throws Exception {
        JsonNode priced = analyze(demoRequest());
        double fairMargin = priced.path("fairMargin").asDouble();
        assertThat(fairMargin).isFinite();
        assertThat(Math.abs(fairMargin)).isLessThan(0.5);

        ObjectNode parRequest = demoRequest();
        parRequest.put("margin", fairMargin);
        JsonNode par = analyze(parRequest);

        assertThat(par.path("margin").asDouble()).isCloseTo(fairMargin, within(1.0e-15));
        assertThat(par.path("npv").asDouble()).isCloseTo(0.0, within(1.0));
        assertThat(par.path("engine").asText()).isEqualTo("Discounting");
    }

    @Test
    void quarterlyEquityFrequencyProducesMoreThanOneEquityCashFlow() throws Exception {
        ObjectNode quarterly = demoRequest();
        quarterly.put("equityPaymentFrequency", "QUARTERLY");
        JsonNode response = analyze(quarterly);

        assertThat(response.path("equityPaymentFrequency").asText()).isEqualTo("QUARTERLY");
        assertThat(response.path("equityCashFlows").size()).isGreaterThan(1);
        assertThat(response.path("fundingCashFlows").size()).isEqualTo(4);
        assertEquityCashFlows(response, response.path("equityCashFlows").size());
        assertFundingCashFlows(response, 4);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ObjectNode demoRequest() throws Exception {
        JsonNode preset = equityTrsPreset();
        ObjectNode request = (ObjectNode) preset.path("request").deepCopy();
        request.set("discountCurve", usdSofrCurveRequest());
        return request;
    }

    private JsonNode equityTrsPreset() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/equity-trs/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (DEMO_PRESET_ID.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing equity TRS preset " + DEMO_PRESET_ID);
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
        MvcResult result = mockMvc.perform(post("/api/v1/equity-trs/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void expectBadRequest(JsonNode request, String messageFragment) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/equity-trs/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(messageFragment);
    }

    private static void assertEquityCashFlows(JsonNode response, int expectedSize) {
        JsonNode cashFlows = response.path("equityCashFlows");
        assertThat(cashFlows.size()).isEqualTo(expectedSize);
        for (JsonNode row : cashFlows) {
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("type").asText()).isEqualTo("EQUITY");
            assertThat(row.path("amount").asDouble()).isFinite();
            assertThat(row.path("discountFactor").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(row.path("amount").asDouble()
                                    * row.path("discountFactor").asDouble(),
                            within(1.0e-6));
            assertThat(row.path("periodStart").asText()).isNotBlank();
            assertThat(row.path("periodEnd").asText()).isNotBlank();
            assertThat(row.path("startLevel").asDouble()).isFinite().isGreaterThan(0.0);
            assertThat(row.path("endLevel").asDouble()).isFinite().isGreaterThan(0.0);
        }
    }

    private static void assertFundingCashFlows(JsonNode response, int expectedSize) {
        JsonNode cashFlows = response.path("fundingCashFlows");
        assertThat(cashFlows.size()).isEqualTo(expectedSize);
        for (JsonNode row : cashFlows) {
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("type").asText()).isEqualTo("FUNDING");
            assertThat(row.path("amount").asDouble()).isFinite();
            assertThat(row.path("discountFactor").asDouble())
                    .isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(row.path("amount").asDouble()
                                    * row.path("discountFactor").asDouble(),
                            within(1.0e-6));
            assertThat(row.path("periodStart").isNull()).isTrue();
            assertThat(row.path("periodEnd").isNull()).isTrue();
        }
    }
}
