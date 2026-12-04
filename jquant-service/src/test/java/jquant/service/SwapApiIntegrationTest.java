package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jquant.Settings;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.time.Date;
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
class SwapApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private QuantExecutionGuard executionGuard;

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
    void swapPresetsAlignWithCurveTemplates() throws Exception {
        mockMvc.perform(get("/api/v1/swaps/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[0].id").value("usd-sofr-ois-5y"))
                .andExpect(jsonPath("$[0].productType").value("OIS"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[4].id").value("usd-sofr-irs-5y"))
                .andExpect(jsonPath("$[4].productType").value("VANILLA_IRS"))
                .andExpect(jsonPath("$[4].description").value(org.hamcrest.Matchers.containsString("single-curve")));
    }

    @Test
    void usdSofrOisPresetReturnsParRateDv01AndCashflows() throws Exception {
        JsonNode preset = presetById("usd-sofr-ois-5y");
        MvcResult result = mockMvc.perform(post("/api/v1/swaps/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(preset.path("request"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productType").value("OIS"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$.side").value("PAY_FIXED"))
                .andExpect(jsonPath("$.dv01BumpBps").value(1.0))
                .andExpect(jsonPath("$.dv01Method").value(org.hamcrest.Matchers.containsString("parallel OIS quote bump")))
                .andReturn();

        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
        assertOisParSwap(response, 0.0355, 1_000.0, 15_000.0);
        assertThat(response.path("curveAssumption").asText()).contains("same bootstrapped USD SOFR curve");
        assertThat(response.path("startDate").asText()).isEqualTo("2026-12-03");
        assertThat(response.path("maturityDate").asText()).startsWith("2031-12-");
    }

    @Test
    void offMarketAndVanillaIrsPresetsPriceAndCashflowsSumToNpv() throws Exception {
        JsonNode offMarket = analyze(presetById("usd-sofr-ois-5y-offmarket").path("request"));
        assertThat(offMarket.path("fixedRate").asDouble()).isCloseTo(0.03, within(1.0e-12));
        assertThat(offMarket.path("fairRate").asDouble()).isCloseTo(0.0355, within(0.0015));
        // Payer at a below-market fixed rate has a positive NPV.
        assertThat(offMarket.path("npv").asDouble()).isGreaterThan(100_000.0);
        assertThat(offMarket.path("dv01").asDouble()).isGreaterThan(1_000.0);
        assertCashflowsConsistent(offMarket);

        JsonNode irs = analyze(presetById("usd-sofr-irs-5y").path("request"));
        assertThat(irs.path("productType").asText()).isEqualTo("VANILLA_IRS");
        assertThat(irs.path("curveAssumption").asText()).contains("not a dual-curve");
        assertThat(irs.path("floatingIndex").asText()).contains("single-curve");
        assertThat(Math.abs(irs.path("npv").asDouble())).isLessThan(1.0);
        assertThat(irs.path("fairRate").asDouble()).isBetween(0.02, 0.05);
        assertThat(irs.path("dv01").asDouble()).isGreaterThan(1_000.0);
        assertThat(irs.path("cashFlows").size()).isGreaterThan(10);
        assertCashflowsConsistent(irs);
    }

    @Test
    void successiveRequestsDoNotLeakEvaluationDateThroughHttp() throws Exception {
        JsonNode later = analyze(presetById("usd-sofr-ois-5y").path("request"));
        assertThat(later.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(later.path("startDate").asText()).isEqualTo("2026-12-03");

        var earlierRequest = (com.fasterxml.jackson.databind.node.ObjectNode)
                presetById("eur-estr-ois-10y").path("request").deepCopy();
        earlierRequest.put("evaluationDate", "2025-06-16");
        JsonNode earlier = analyze(earlierRequest);
        assertThat(earlier.path("evaluationDate").asText()).isEqualTo("2025-06-16");
        assertThat(earlier.path("startDate").asText()).startsWith("2025-06-");
        assertThat(earlier.path("startDate").asText()).isNotEqualTo(later.path("startDate").asText());
        assertThat(earlier.path("productType").asText()).isEqualTo("OIS");
        assertThat(Math.abs(earlier.path("npv").asDouble())).isLessThan(1.0);
    }

    @Test
    void existingCurveBootstrapStillWorksAfterGuardChange() throws Exception {
        JsonNode preset = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/curves/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString()).get(0);

        mockMvc.perform(post("/api/v1/curves/ois/bootstrap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(preset.path("request"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$.pillars.length()").value(18))
                .andExpect(jsonPath("$.maxAbsQuoteError").isNumber());
    }

    @Test
    void invalidProductTypeReturns400() throws Exception {
        var request = (com.fasterxml.jackson.databind.node.ObjectNode)
                presetById("usd-sofr-ois-5y").path("request").deepCopy();
        request.put("productType", "SWAPTION");

        mockMvc.perform(post("/api/v1/swaps/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid Quant Parameter"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("SWAPTION")));
    }

    private JsonNode presetById(String id) throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/swaps/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if (id.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("missing swap preset " + id);
    }

    private JsonNode analyze(JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/swaps/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static void assertOisParSwap(JsonNode response, double expectedFair, double dv01Min, double dv01Max) {
        assertThat(response.path("fixedRate").asDouble())
                .isCloseTo(response.path("fairRate").asDouble(), within(1.0e-10));
        assertThat(response.path("fairRate").asDouble()).isCloseTo(expectedFair, within(0.0015));
        assertThat(Math.abs(response.path("npv").asDouble())).isLessThan(1.0);
        assertThat(response.path("dv01").asDouble()).isBetween(dv01Min, dv01Max);
        assertThat(response.path("pv01").asDouble()).isGreaterThan(1_000.0);
        assertThat(response.path("cashFlows").size()).isGreaterThan(4);
        assertCashflowsConsistent(response);
    }

    private static void assertCashflowsConsistent(JsonNode response) {
        JsonNode cashFlows = response.path("cashFlows");
        assertThat(cashFlows.size()).isGreaterThan(2);
        double pvSum = 0.0;
        boolean sawFixed = false;
        boolean sawFloating = false;
        for (JsonNode row : cashFlows) {
            assertThat(row.path("paymentDate").asText()).isNotBlank();
            assertThat(row.path("type").asText()).isIn("FIXED", "OVERNIGHT", "FLOATING");
            assertThat(row.path("discountFactor").asDouble()).isFinite().isGreaterThan(0.0);
            assertThat(row.path("amount").asDouble()).isFinite();
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(row.path("amount").asDouble() * row.path("discountFactor").asDouble(), within(1.0e-6));
            pvSum += row.path("presentValue").asDouble();
            if ("FIXED".equals(row.path("type").asText())) {
                sawFixed = true;
            } else {
                sawFloating = true;
            }
        }
        assertThat(sawFixed).isTrue();
        assertThat(sawFloating).isTrue();
        assertThat(pvSum).isCloseTo(response.path("npv").asDouble(), within(1.0));
    }
}
