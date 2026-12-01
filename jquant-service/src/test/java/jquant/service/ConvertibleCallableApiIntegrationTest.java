package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
class ConvertibleCallableApiIntegrationTest {

    /** Official ConvertibleBondTest.testBond coupon tolerance, scaled per 100 face. */
    private static final double FLOOR_TOLERANCE = 2.0e-2;

    /** Official CallableBondTest.testCached price, 240-step Hull-White tree. */
    private static final double CACHED_CALLABLE_CLEAN = 110.60975477;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void healthListsConvertiblesModule() throws Exception {
        mockMvc.perform(get("/api/v1/system/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[3]").value("convertibles"));
    }

    @Test
    void presetsLoadOfficialConvertibleAndCallableTemplates() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/cbonds/presets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.convertibles.length()").value(2))
                .andExpect(jsonPath("$.convertibles[0].id").value("official-10y-american"))
                .andExpect(jsonPath("$.convertibles[0].request.spot").value(50.0))
                .andExpect(jsonPath("$.convertibles[0].request.conversionRatio").value(2.0))
                .andExpect(jsonPath("$.convertibles[0].request.volatility").value(0.15))
                .andExpect(jsonPath("$.convertibles[0].request.creditSpread").value(0.005))
                .andExpect(jsonPath("$.convertibles[1].id").value("official-10y-european"))
                .andExpect(jsonPath("$.callables.length()").value(2))
                .andExpect(jsonPath("$.callables[0].id").value("official-cached-call-110"))
                .andExpect(jsonPath("$.callables[0].request.couponRate").value(0.05))
                .andExpect(jsonPath("$.callables[0].request.discountRate").value(0.032))
                .andExpect(jsonPath("$.callables[1].id").value("official-par-call-oas"))
                .andExpect(jsonPath("$.callables[1].request.marketCleanPrice").value(96.0))
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode american = root.path("convertibles").get(0).path("request");
        assertThat(american.path("couponRate").asDouble()).isEqualTo(0.05);
        assertThat(american.path("riskFreeRate").asDouble()).isEqualTo(0.05);
        assertThat(american.path("exerciseStyle").asText()).isEqualTo("AMERICAN");
        assertThat(root.path("callables").get(0).path("request").path("callSchedule")).isNotEmpty();
        assertThat(root.path("callables").get(1).path("request").path("callSchedule")).isNotEmpty();
    }

    @Test
    void convertibleAnalyzeReturnsThreeLineProfileAndInvariants() throws Exception {
        JsonNode request = presets().path("convertibles").get(0).path("request");

        MvcResult result = mockMvc.perform(post("/api/v1/cbonds/convertible/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.engine").value("BinomialConvertibleEngine (Tsiveriotis-Fernandes)"))
                .andExpect(jsonPath("$.treeType").value("COX_ROSS_RUBINSTEIN"))
                .andExpect(jsonPath("$.exerciseStyle").value("AMERICAN"))
                .andExpect(jsonPath("$.spot").value(50.0))
                .andExpect(jsonPath("$.conversionRatio").value(2.0))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode profile = body.path("profile");
        assertThat(profile.size()).isGreaterThanOrEqualTo(5);

        double spot = body.path("spot").asDouble();
        double ratio = body.path("conversionRatio").asDouble();
        double parity = body.path("conversionParity").asDouble();
        assertThat(parity).isCloseTo(spot * ratio, within(1.0e-12));
        assertThat(body.path("conversionParityConvention").asText()).contains("conversionRatio");

        double npv = body.path("convertibleNpv").asDouble();
        double floor = body.path("bondFloor").asDouble();
        assertThat(npv).isGreaterThanOrEqualTo(floor - FLOOR_TOLERANCE);
        assertThat(body.path("premiumOverParity").asDouble()).isCloseTo(npv - parity, within(1.0e-10));
        assertThat(body.path("premiumOverFloor").asDouble()).isCloseTo(npv - floor, within(1.0e-10));

        boolean sawRequestedSpot = false;
        Double previousParity = null;
        for (JsonNode point : profile) {
            double gridSpot = point.path("spot").asDouble();
            double gridParity = point.path("conversionParity").asDouble();
            double gridFloor = point.path("bondFloor").asDouble();
            double gridPrice = point.path("convertiblePrice").asDouble();
            assertThat(gridParity).isCloseTo(ratio * gridSpot, within(1.0e-10));
            assertThat(gridFloor).isCloseTo(floor, within(1.0e-10));
            assertThat(gridPrice).isGreaterThanOrEqualTo(gridFloor - FLOOR_TOLERANCE);
            if (previousParity != null) {
                assertThat(gridParity).isGreaterThan(previousParity);
            }
            previousParity = gridParity;
            if (Math.abs(gridSpot - spot) < 1.0e-12) {
                sawRequestedSpot = true;
                assertThat(gridPrice).isCloseTo(npv, within(1.0e-8));
            }
        }
        assertThat(sawRequestedSpot).isTrue();
    }

    @Test
    void higherVolatilityLiftsConvertiblePriceAndLeavesBondFloorUnchanged() throws Exception {
        ObjectNode base = (ObjectNode) presets().path("convertibles").get(0).path("request").deepCopy();
        base.put("volatility", 0.10);
        base.put("spotPoints", 11);
        JsonNode lowVol = analyze("/api/v1/cbonds/convertible/analyze", base);

        base.put("volatility", 0.30);
        JsonNode highVol = analyze("/api/v1/cbonds/convertible/analyze", base);

        assertThat(highVol.path("convertibleNpv").asDouble())
                .isGreaterThan(lowVol.path("convertibleNpv").asDouble() + 0.25);
        assertThat(highVol.path("bondFloor").asDouble())
                .isCloseTo(lowVol.path("bondFloor").asDouble(), within(1.0e-8));

        JsonNode highProfile = highVol.path("profile");
        JsonNode lowProfile = lowVol.path("profile");
        assertThat(highProfile.size()).isEqualTo(lowProfile.size());
        int lifted = 0;
        for (int i = 0; i < highProfile.size(); i++) {
            if (highProfile.get(i).path("convertiblePrice").asDouble()
                    > lowProfile.get(i).path("convertiblePrice").asDouble() + 1.0e-6) {
                lifted++;
            }
        }
        assertThat(lifted).isGreaterThan(highProfile.size() / 2);
    }

    @Test
    void higherCreditSpreadLowersBondFloor() throws Exception {
        ObjectNode base = (ObjectNode) presets().path("convertibles").get(0).path("request").deepCopy();
        base.put("spotPoints", 9);
        base.put("creditSpread", 0.001);
        JsonNode tight = analyze("/api/v1/cbonds/convertible/analyze", base);
        base.put("creditSpread", 0.020);
        JsonNode wide = analyze("/api/v1/cbonds/convertible/analyze", base);

        assertThat(wide.path("bondFloor").asDouble())
                .isLessThan(tight.path("bondFloor").asDouble() - 0.5);
        assertThat(wide.path("convertibleNpv").asDouble())
                .isLessThan(tight.path("convertibleNpv").asDouble());
    }

    @Test
    void callableAnalyzeReturnsOasDurationAndYieldCapProfile() throws Exception {
        ObjectNode request = (ObjectNode) presets().path("callables").get(1).path("request").deepCopy();
        request.put("yieldPoints", 11);

        JsonNode body = analyze("/api/v1/cbonds/callable/analyze", request);
        assertThat(body.path("engine").asText()).isEqualTo("TreeCallableFixedRateBondEngine");
        assertThat(body.path("shortRateModel").asText()).isEqualTo("HullWhite");
        assertThat(body.path("marketCleanPrice").asDouble()).isCloseTo(96.0, within(1.0e-12));
        assertThat(body.path("oas").asDouble()).isFinite();
        assertThat(body.path("oasBps").asDouble()).isCloseTo(body.path("oas").asDouble() * 10_000.0, within(1.0e-6));
        assertThat(body.path("effectiveDuration").asDouble()).isPositive();
        assertThat(body.path("effectiveConvexity").asDouble()).isFinite();
        assertThat(body.path("callPriceLevel").asDouble()).isCloseTo(100.0, within(1.0e-12));
        assertThat(body.path("optionFreeCleanPrice").asDouble())
                .isGreaterThanOrEqualTo(body.path("modelCleanPrice").asDouble() - 0.05);

        JsonNode profile = body.path("yieldProfile");
        assertThat(profile.size()).isGreaterThanOrEqualTo(5);
        boolean sawDiscountRate = false;
        int capped = 0;
        for (JsonNode point : profile) {
            double yield = point.path("yield").asDouble();
            double callablePx = point.path("callableCleanPrice").asDouble();
            double bulletPx = point.path("optionFreeCleanPrice").asDouble();
            assertThat(callablePx).isLessThanOrEqualTo(bulletPx + 0.25);
            if (Math.abs(yield - request.path("discountRate").asDouble()) < 1.0e-12) {
                sawDiscountRate = true;
                assertThat(callablePx).isCloseTo(body.path("modelCleanPrice").asDouble(), within(1.0e-6));
            }
            // Deeply in-the-money calls: low yields, bullet well through the par call.
            if (yield <= 0.02 && bulletPx > 102.0) {
                assertThat(callablePx).isLessThan(bulletPx - 0.5);
                capped++;
            }
        }
        assertThat(sawDiscountRate).isTrue();
        assertThat(capped).isPositive();
    }

    @Test
    void officialCachedCallableCleanPriceIsReproduced() throws Exception {
        ObjectNode request = (ObjectNode) presets().path("callables").get(0).path("request").deepCopy();
        request.put("timeSteps", 240);
        request.put("yieldPoints", 3);
        request.put("marketCleanPrice", CACHED_CALLABLE_CLEAN);

        JsonNode body = analyze("/api/v1/cbonds/callable/analyze", request);
        assertThat(body.path("modelCleanPrice").asDouble())
                .isCloseTo(CACHED_CALLABLE_CLEAN, within(1.0e-6));
        assertThat(body.path("oasBps").asDouble()).isCloseTo(0.0, within(0.5));
    }

    @Test
    void invalidTreeAndInvertedDatesReturn400() throws Exception {
        ObjectNode convertible = (ObjectNode) presets().path("convertibles").get(0).path("request").deepCopy();
        convertible.put("treeType", "BLACK_SCHOLES");
        mockMvc.perform(post("/api/v1/cbonds/convertible/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(convertible)))
                .andExpect(status().isBadRequest());

        convertible = (ObjectNode) presets().path("convertibles").get(0).path("request").deepCopy();
        convertible.put("maturityDate", convertible.path("issueDate").asText());
        mockMvc.perform(post("/api/v1/cbonds/convertible/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(convertible)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("maturityDate")));

        ObjectNode callable = (ObjectNode) presets().path("callables").get(0).path("request").deepCopy();
        callable.put("hullWhiteVolatility", 0.0);
        mockMvc.perform(post("/api/v1/cbonds/callable/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(callable)))
                .andExpect(status().isBadRequest());
    }

    private JsonNode presets() throws Exception {
        return objectMapper.readTree(
                mockMvc.perform(get("/api/v1/cbonds/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    private JsonNode analyze(String path, JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
