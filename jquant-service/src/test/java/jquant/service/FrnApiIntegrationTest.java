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
class FrnApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private QuantExecutionGuard executionGuard;

    @Test
    void healthKeepsBondsModuleWithoutAppendingFrn() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules.length()").value(13))
                .andExpect(jsonPath("$.modules[0]").value("bonds"))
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
    void presetsIncludeSpreadDemoAndSolveFairSpread() throws Exception {
        mockMvc.perform(get("/api/v1/frn/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("usd-sofr-frn-5y-demo"))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].request.spread").value(0.0025))
                .andExpect(jsonPath("$[0].request.solveFairSpread").value(false))
                .andExpect(jsonPath("$[0].request.curve.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[0].request.faceAmount").value(1_000_000.0))
                .andExpect(jsonPath("$[1].id").value("usd-sofr-frn-5y-par"))
                .andExpect(jsonPath("$[1].request.solveFairSpread").value(true));
    }

    @Test
    void usdSofrFiveYearSpreadLocksDemoNumbers() throws Exception {
        JsonNode preset = presetById("usd-sofr-frn-5y-demo");
        MvcResult result = mockMvc.perform(post("/api/v1/frn/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(preset.path("request"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$.tenor").value("5Y"))
                .andExpect(jsonPath("$.spread").value(0.0025))
                .andExpect(jsonPath("$.engine").value("Discounting"))
                .andExpect(jsonPath("$.evaluationDate").value("2026-12-01"))
                .andExpect(jsonPath("$.paymentLag").value(2))
                .andExpect(jsonPath("$.lookbackDays").value(2))
                .andExpect(jsonPath("$.lockoutDays").value(0))
                .andExpect(jsonPath("$.observationShift").value(true))
                .andExpect(jsonPath("$.telescopicValueDates").value(true))
                .andExpect(jsonPath("$.averagingMethod").value("Compound"))
                .andExpect(jsonPath("$.bucketedIr01.length()").value(12))
                .andExpect(jsonPath("$.bucketedIr01[6].tenor").value("5Y"))
                .andExpect(jsonPath("$.cashFlows.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        // Locked demo numbers — service-demo locks, not official QuantLib fixtures.
        assertThat(body.path("npv").asDouble()).isCloseTo(1_011_366.8332515808, within(1.0e-4));
        assertThat(body.path("cleanPrice").asDouble()).isCloseTo(101.13668332515809, within(1.0e-8));
        assertThat(body.path("dirtyPrice").asDouble()).isCloseTo(101.13668332515809, within(1.0e-8));
        assertThat(body.path("fairSpread").asDouble()).isCloseTo(4.3635221792069416e-5, within(1.0e-10));
        assertThat(body.path("spread").asDouble()).isCloseTo(0.0025, within(1.0e-12));
        assertThat(body.path("ir01").asDouble()).isCloseTo(-3.5314726737560704, within(1.0e-4));
        assertThat(body.path("bucketedIr01").get(6).path("ir01").asDouble())
                .isCloseTo(-1.5906094536185265, within(1.0e-4));
        assertThat(body.path("issueDate").asText()).isEqualTo("2026-12-03");
        assertThat(body.path("maturityDate").asText()).isEqualTo("2031-12-03");
        assertThat(body.path("curve").path("currency").asText()).isEqualTo("USD");
        assertThat(body.path("curve").path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(body.path("accruedAmount").asDouble()).isCloseTo(0.0, within(1.0e-8));
    }

    @Test
    void solveFairSpreadIsNearPar() throws Exception {
        JsonNode preset = presetById("usd-sofr-frn-5y-par");
        MvcResult result = mockMvc.perform(post("/api/v1/frn/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(preset.path("request"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$.tenor").value("5Y"))
                .andExpect(jsonPath("$.engine").value("Discounting"))
                .andExpect(jsonPath("$.bucketedIr01.length()").value(12))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        // Target: dirty settlement ≈ face. On a single SOFR curve fairSpread ≈ 0.
        assertThat(body.path("npv").asDouble())
                .isCloseTo(body.path("faceAmount").asDouble(), within(1.0));
        assertThat(body.path("spread").asDouble())
                .isCloseTo(body.path("fairSpread").asDouble(), within(1.0e-12));
        assertThat(body.path("fairSpread").asDouble()).isCloseTo(0.0, within(5.0e-4));
        assertThat(body.path("dirtyPrice").asDouble()).isCloseTo(100.0, within(0.05));
        // Par FRN IR01 vs the shared forecast/discount curve is small but finite.
        assertThat(body.path("ir01").asDouble()).isFinite();
        assertThat(Math.abs(body.path("ir01").asDouble())).isGreaterThan(0.01);
    }

    @Test
    void currencyCurveMismatchIsRejected() throws Exception {
        JsonNode preset = presetById("usd-sofr-frn-5y-demo");
        ObjectNode request = preset.path("request").deepCopy();
        ObjectNode curve = ((ObjectNode) request.path("curve")).deepCopy();
        curve.put("currency", "EUR");
        curve.put("overnightIndex", "ESTR");
        request.set("curve", curve);
        mockMvc.perform(post("/api/v1/frn/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void existingBondPresetsApiStillWorks() throws Exception {
        mockMvc.perform(get("/api/v1/bonds/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThan(0)));
    }

    private JsonNode presetById(String id) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/frn/presets"))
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
