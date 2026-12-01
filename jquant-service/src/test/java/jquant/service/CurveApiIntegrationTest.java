package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CurveApiIntegrationTest {

    private static final String[] INTERPOLATIONS = {
            "LOG_LINEAR_DISCOUNT", "CUBIC_SPLINE", "CONVEX_MONOTONE"
    };

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void presetsLoadUsdEurGbpTemplates() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/curves/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value("usd-sofr"))
                .andExpect(jsonPath("$[0].currency").value("USD"))
                .andExpect(jsonPath("$[0].overnightIndex").value("SOFR"))
                .andExpect(jsonPath("$[1].id").value("eur-estr"))
                .andExpect(jsonPath("$[1].overnightIndex").value("ESTR"))
                .andExpect(jsonPath("$[2].id").value("gbp-sonia"))
                .andExpect(jsonPath("$[2].overnightIndex").value("SONIA"))
                .andReturn();

        JsonNode presets = objectMapper.readTree(result.getResponse().getContentAsString());
        for (JsonNode preset : presets) {
            JsonNode quotes = preset.path("request").path("quotes");
            assertThat(quotes).hasSize(18);
            assertThat(quotes.get(0).path("tenor").asText()).isEqualTo("1M");
            assertThat(quotes.get(17).path("tenor").asText()).isEqualTo("30Y");
            assertThat(preset.path("description").asText()).contains("not live market data");
        }
    }

    @Test
    void eachTemplateAndInterpolationBootstrapsAndReprices() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/curves/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());

        assertThat(presets).hasSize(3);
        List<String> interpolatorForwards = new ArrayList<>();

        for (JsonNode preset : presets) {
            for (String interpolation : INTERPOLATIONS) {
                var request = (com.fasterxml.jackson.databind.node.ObjectNode) preset.path("request").deepCopy();
                request.put("interpolation", interpolation);

                MvcResult result = mockMvc.perform(post("/api/v1/curves/ois/bootstrap")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.interpolation").value(interpolation))
                        .andExpect(jsonPath("$.currency").value(preset.path("currency").asText()))
                        .andExpect(jsonPath("$.overnightIndex").value(preset.path("overnightIndex").asText()))
                        .andExpect(jsonPath("$.forwardTenor").value("3M"))
                        .andExpect(jsonPath("$.forwardCompounding").value("SIMPLE"))
                        .andExpect(jsonPath("$.zeroRateCompounding").value("CONTINUOUS"))
                        .andExpect(jsonPath("$.pillars.length()").value(18))
                        .andReturn();

                JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
                assertCurveInvariants(response);
                if ("usd-sofr".equals(preset.path("id").asText())) {
                    interpolatorForwards.add(interiorForwardKey(response));
                }
            }
        }

        assertThat(interpolatorForwards).hasSize(3);
        assertThat(interpolatorForwards.get(0)).isNotEqualTo(interpolatorForwards.get(1));
        assertThat(interpolatorForwards.get(0)).isNotEqualTo(interpolatorForwards.get(2));
        assertThat(interpolatorForwards.get(1)).isNotEqualTo(interpolatorForwards.get(2));
    }

    @Test
    void invalidInterpolationAndUnknownIndexReturn400() throws Exception {
        JsonNode preset = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/curves/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString()).get(0);
        var request = (com.fasterxml.jackson.databind.node.ObjectNode) preset.path("request").deepCopy();
        request.put("interpolation", "LOG_CUBIC");

        mockMvc.perform(post("/api/v1/curves/ois/bootstrap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid Quant Parameter"));

        request.put("interpolation", "LOG_LINEAR_DISCOUNT");
        request.put("overnightIndex", "TONAR");
        mockMvc.perform(post("/api/v1/curves/ois/bootstrap")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("TONAR")));
    }

    private static void assertCurveInvariants(JsonNode response) {
        assertThat(response.path("maxAbsQuoteError").asDouble()).isLessThan(1.0e-8);

        JsonNode pillars = response.path("pillars");
        double previousYearFraction = -1.0;
        for (JsonNode pillar : pillars) {
            assertThat(pillar.path("quoteError").asDouble()).isCloseTo(0.0, within(1.0e-8));
            assertThat(pillar.path("impliedRate").asDouble())
                    .isCloseTo(pillar.path("marketRate").asDouble(), within(1.0e-8));
            assertFinitePositiveDiscount(pillar.path("discountFactor").asDouble());
            assertFiniteRate(pillar.path("zeroRate").asDouble());
            assertFiniteRate(pillar.path("forwardRate").asDouble());
            assertThat(pillar.path("yearFraction").asDouble()).isGreaterThan(previousYearFraction);
            previousYearFraction = pillar.path("yearFraction").asDouble();
        }

        JsonNode samples = response.path("samples");
        assertThat(samples.size()).isGreaterThan(30);
        Double previousDf = null;
        Double previousYf = null;
        int decreasingDfCount = 0;
        for (JsonNode sample : samples) {
            double df = sample.path("discountFactor").asDouble();
            double yf = sample.path("yearFraction").asDouble();
            assertFinitePositiveDiscount(df);
            assertFiniteRate(sample.path("zeroRate").asDouble());
            assertFiniteRate(sample.path("forwardRate").asDouble());
            if (previousYf != null) {
                assertThat(yf).isGreaterThanOrEqualTo(previousYf);
            }
            if (previousDf != null && yf > previousYf + 1.0e-12) {
                assertThat(df).isLessThanOrEqualTo(previousDf + 1.0e-12);
                if (df < previousDf - 1.0e-12) {
                    decreasingDfCount++;
                }
            }
            previousDf = df;
            previousYf = yf;
        }
        assertThat(decreasingDfCount).isGreaterThan(10);
        assertThat(samples.get(0).path("discountFactor").asDouble()).isCloseTo(1.0, within(1.0e-10));
    }

    /**
     * A compact fingerprint of interior (non-pillar) 3M forwards so interpolator
     * changes are visible away from the quoted nodes.
     */
    private static String interiorForwardKey(JsonNode response) {
        List<Double> pillarYfs = new ArrayList<>();
        for (JsonNode pillar : response.path("pillars")) {
            pillarYfs.add(pillar.path("yearFraction").asDouble());
        }
        List<Double> interiorForwards = new ArrayList<>();
        for (JsonNode sample : response.path("samples")) {
            double yf = sample.path("yearFraction").asDouble();
            boolean nearPillar = false;
            for (double pillarYf : pillarYfs) {
                if (Math.abs(yf - pillarYf) < 0.05) {
                    nearPillar = true;
                    break;
                }
            }
            if (!nearPillar && yf > 1.0 && yf < 20.0) {
                interiorForwards.add(sample.path("forwardRate").asDouble());
            }
        }
        assertThat(interiorForwards).isNotEmpty();
        // Round enough to ignore tiny numerical noise but still catch interpolator changes.
        StringBuilder key = new StringBuilder();
        for (double fwd : interiorForwards) {
            key.append(String.format(java.util.Locale.US, "%.8f,", fwd));
        }
        return key.toString();
    }

    private static void assertFinitePositiveDiscount(double df) {
        assertThat(df).isFinite();
        assertThat(df).isGreaterThan(0.0);
        assertThat(df).isLessThanOrEqualTo(1.0 + 1.0e-10);
    }

    private static void assertFiniteRate(double rate) {
        assertThat(rate).isFinite();
        assertThat(Math.abs(rate)).isLessThan(1.0);
    }

    @Test
    void corsAllowsConfiguredLocalhostAndLoopbackOrigins() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/curves/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        String body = objectMapper.writeValueAsString(presets.get(0).path("request"));

        for (String origin : new String[] {
                "http://localhost:5173",
                "http://127.0.0.1:5173",
                "http://localhost:3000"
        }) {
            mockMvc.perform(options("/api/v1/curves/ois/bootstrap")
                            .header("Origin", origin)
                            .header("Access-Control-Request-Method", "POST")
                            .header("Access-Control-Request-Headers", "content-type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", origin));

            mockMvc.perform(post("/api/v1/curves/ois/bootstrap")
                            .header("Origin", origin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", origin))
                    .andExpect(jsonPath("$.samples.length()").isNumber());
        }
    }
}
