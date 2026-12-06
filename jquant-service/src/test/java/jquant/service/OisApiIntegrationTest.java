package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
class OisApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private QuantExecutionGuard executionGuard;

    @Test
    void healthKeepsSwapsModuleWithoutAppendingOis() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[4]").value("swaps"))
                .andExpect(jsonPath("$.modules[12]").value("fx-ndf"));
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
    void presetsIncludeUsdOffMarketAndEurPar() throws Exception {
        mockMvc.perform(get("/api/v1/ois/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("usd-sofr-ois-5y-demo"))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].request.fixedRate").value(0.03))
                .andExpect(jsonPath("$[0].request.solvePar").value(false))
                .andExpect(jsonPath("$[0].request.curve.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[1].id").value("eur-estr-ois-10y-demo"))
                .andExpect(jsonPath("$[1].currency").value("EUR"))
                .andExpect(jsonPath("$[1].overnightIndex").value("ESTR"))
                .andExpect(jsonPath("$[1].request.solvePar").value(true));
    }

    @Test
    void usdSofrFiveYearOffMarketLocksDemoNumbers() throws Exception {
        JsonNode preset = presetById("usd-sofr-ois-5y-demo");
        MvcResult result = mockMvc.perform(post("/api/v1/ois/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(preset.path("request"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$.side").value("PAY_FIXED"))
                .andExpect(jsonPath("$.tenor").value("5Y"))
                .andExpect(jsonPath("$.fixedRate").value(0.03))
                .andExpect(jsonPath("$.engine").value("Discounting"))
                .andExpect(jsonPath("$.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$.bucketedIr01.length()").value(12))
                .andExpect(jsonPath("$.bucketedIr01[6].tenor").value("5Y"))
                .andExpect(jsonPath("$.cashFlows.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        // Locked demo numbers — service-demo locks, not official QuantLib fixtures.
        assertThat(body.path("npv").asDouble()).isCloseTo(251_206.36708185845, within(1.0e-4));
        assertThat(body.path("fairRate").asDouble()).isCloseTo(0.0355, within(1.0e-10));
        assertThat(body.path("fixedLegNpv").asDouble()).isCloseTo(-1_370_216.547719223, within(1.0e-4));
        assertThat(body.path("floatingLegNpv").asDouble()).isCloseTo(1_621_422.9148010814, within(1.0e-4));
        assertThat(body.path("ir01").asDouble()).isCloseTo(4_590.930082924198, within(1.0e-4));
        assertThat(body.path("startDate").asText()).isEqualTo("2026-12-03");
        assertThat(body.path("maturityDate").asText()).isEqualTo("2031-12-03");
        assertThat(body.path("curve").path("currency").asText()).isEqualTo("USD");
        assertThat(body.path("curve").path("overnightIndex").asText()).isEqualTo("SOFR");
    }

    @Test
    void eurEstrTenYearParIsNearZeroNpv() throws Exception {
        JsonNode preset = presetById("eur-estr-ois-10y-demo");
        MvcResult result = mockMvc.perform(post("/api/v1/ois/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(preset.path("request"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.overnightIndex").value("ESTR"))
                .andExpect(jsonPath("$.side").value("PAY_FIXED"))
                .andExpect(jsonPath("$.tenor").value("10Y"))
                .andExpect(jsonPath("$.engine").value("Discounting"))
                .andExpect(jsonPath("$.bucketedIr01.length()").value(12))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("npv").asDouble()).isCloseTo(0.0, within(1.0e-4));
        assertThat(body.path("fixedRate").asDouble())
                .isCloseTo(body.path("fairRate").asDouble(), within(1.0e-12));
        assertThat(body.path("fairRate").asDouble()).isGreaterThan(0.01).isLessThan(0.05);
        assertThat(body.path("ir01").asDouble()).isNotCloseTo(0.0, within(1.0));
    }

    @Test
    void currencyCurveMismatchIsRejected() throws Exception {
        JsonNode preset = presetById("usd-sofr-ois-5y-demo");
        ObjectNode request = preset.path("request").deepCopy();
        request.put("currency", "EUR");
        mockMvc.perform(post("/api/v1/ois/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void existingSwapQuoteBootstrapApiStillWorks() throws Exception {
        mockMvc.perform(get("/api/v1/swaps/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[0].id").value("usd-sofr-ois-5y"));
    }

    private JsonNode presetById(String id) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/ois/presets"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode presets = objectMapper.readTree(result.getResponse().getContentAsString());
        for (JsonNode preset : presets) {
            if (id.equals(preset.path("id").asText())) {
                return preset;
            }
        }
        throw new AssertionError("preset not found: " + id);
    }
}
