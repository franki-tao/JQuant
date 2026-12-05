package jquant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jquant.Settings;
import jquant.cashflows.IborCoupon;
import jquant.indexes.IndexManager;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.time.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Service-level tests for the Batch 2 bond-on-OIS path: the immutable OIS
 * curve cache, the pooled execution guard and the flat fallback.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BondCurveApiIntegrationTest {

    private static final LocalDate CURVE_EVALUATION_DATE = LocalDate.of(2026, 12, 1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private QuantExecutionGuard executionGuard;

    @Autowired
    private OisCurveCache oisCurveCache;

    @BeforeEach
    void clearCurveCache() {
        oisCurveCache.clear();
    }

    @Test
    void usdSofrOisDiscountsTheUst5yPreset() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("evaluationDate", CURVE_EVALUATION_DATE.toString());
        body.put("discountMode", "OIS_CURVE");
        body.set("discountCurve", usdSofrCurveRequest());

        JsonNode response = analyzeOk(body);

        assertThat(response.path("discountMode").asText()).isEqualTo("OIS_CURVE");
        assertThat(response.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        assertThat(response.path("settlementDate").asText()).isEqualTo("2026-12-02");
        assertThat(response.path("dv01Method").asText()).contains("OIS quote bump");

        JsonNode provenance = response.path("discountCurve");
        assertThat(provenance.path("currency").asText()).isEqualTo("USD");
        assertThat(provenance.path("overnightIndex").asText()).isEqualTo("SOFR");
        assertThat(provenance.path("interpolation").asText()).isEqualTo("LOG_LINEAR_DISCOUNT");
        assertThat(provenance.path("interpolatorTrait").asText()).contains("PiecewiseYieldCurve<Discount");
        assertThat(provenance.path("evaluationDate").asText()).isEqualTo("2026-12-01");
        // The piecewise curve is anchored on the evaluation date; OIS
        // settlement days move the helper start dates, not the reference date.
        assertThat(provenance.path("referenceDate").asText()).isEqualTo("2026-12-01");
        assertThat(provenance.path("curveEnd").asText()).startsWith("2056-12");
        assertThat(provenance.path("curveDayCounter").asText()).isEqualTo("ACT_365F");
        assertThat(provenance.path("settlementDays").asInt()).isEqualTo(2);
        assertThat(provenance.path("curveReused").asBoolean()).isFalse();

        // 4.25% coupon against the ~3.5% SOFR curve: the bond trades above par.
        assertThat(response.path("cleanPrice").asDouble()).isGreaterThan(100.0);
        assertThat(response.path("dirtyPrice").asDouble()).isGreaterThan(100.0);
        assertThat(response.path("npv").asDouble()).isGreaterThan(0.0);

        // The model Z-spread reprices the model clean price on the same curve.
        assertThat(Math.abs(response.path("zSpreadBps").asDouble())).isLessThan(0.1);
        // Par Z-spread against clean 100 is visible (tens of bp).
        assertThat(response.path("parZSpreadBps").asDouble()).isBetween(10.0, 200.0);
        assertThat(response.has("marketZSpreadBps")).isTrue();
        assertThat(response.get("marketCleanPrice").isNull()).isTrue();
        assertThat(response.get("marketZSpreadBps").isNull()).isTrue();

        JsonNode bump = response.path("quoteBump");
        assertThat(bump.path("bumpBps").asDouble()).isCloseTo(1.0, within(1.0e-12));
        assertThat(bump.path("centralPvChange").asDouble()).isLessThan(-50.0);
        assertThat(bump.path("upSettlementValue").asDouble())
                .isLessThan(bump.path("baseSettlementValue").asDouble());
        assertThat(bump.path("downSettlementValue").asDouble())
                .isGreaterThan(bump.path("baseSettlementValue").asDouble());

        // DON-82: ZeroSpreaded IR01 on settlementValue (distinct from quoteBump).
        double ir01 = response.path("ir01").asDouble();
        assertThat(ir01).isFinite();
        assertThat(ir01).isLessThan(0.0); // long fixed
        assertThat(Math.abs(ir01)).isBetween(10.0, 50_000.0); // 1mm face, not absurd

        // DON-83: 12 key-rate buckets; long fixed → material buckets ≤ 0; soft sum band.
        JsonNode buckets = response.path("bucketedIr01");
        assertThat(buckets.isArray()).isTrue();
        assertThat(buckets.size()).isEqualTo(12);
        double bucketSum = 0.0;
        boolean sawMaterialNegative = false;
        for (JsonNode row : buckets) {
            double b = row.path("ir01").asDouble();
            assertThat(b).isFinite();
            bucketSum += b;
            // Long fixed: material key-rate risk is non-positive. Tiny near-zero
            // positives (e.g. short-end accrual noise) are allowed.
            if (Math.abs(b) > 1.0) {
                assertThat(b).as("material bucket %s", row.path("tenor").asText())
                        .isLessThanOrEqualTo(0.0);
                sawMaterialNegative = true;
            }
        }
        assertThat(sawMaterialNegative).isTrue();
        double rel = Math.abs(bucketSum - ir01) / Math.max(Math.abs(ir01), 1.0);
        System.out.println("DON-83 Bond OIS bucket sum vs ir01: sum=" + bucketSum
                + " ir01=" + ir01 + " rel=" + rel);
        assertThat(rel).as("sum(bucketedIr01) vs parallel ir01 relative gap=%s sum=%s ir01=%s",
                rel, bucketSum, ir01).isLessThan(0.25);

        JsonNode cashFlows = response.path("cashFlows");
        assertThat(cashFlows.size()).isEqualTo(8); // 7 remaining coupons + redemption
        double pvSum = 0.0;
        for (JsonNode row : cashFlows) {
            double df = row.path("discountFactor").asDouble();
            assertThat(df).isFinite().isGreaterThan(0.0).isLessThanOrEqualTo(1.0);
            double amount = row.path("amount").asDouble();
            assertThat(row.path("presentValue").asDouble())
                    .isCloseTo(amount * df, within(1.0e-6));
            pvSum += row.path("presentValue").asDouble();
        }
        assertThat(pvSum).isCloseTo(response.path("npv").asDouble(), within(1.0));
        assertThat(response.path("priceYieldCurve").size()).isEqualTo(17);
    }

    @Test
    void flatModeRemainsTheDefaultAndReportsIt() throws Exception {
        JsonNode response = analyzeOk(ust5yRequest());

        assertThat(response.path("discountMode").asText()).isEqualTo("FLAT");
        assertThat(response.get("discountCurve").isNull()).isTrue();
        assertThat(response.path("dv01Method").asText()).contains("flat discount-rate bump");
        assertThat(response.path("cleanPrice").asDouble()).isFinite();
        assertThat(response.path("cashFlows").size()).isEqualTo(11);
        assertThat(response.path("priceYieldCurve").size()).isEqualTo(17);
        assertThat(response.path("quoteBump").path("centralPvChange").asDouble()).isLessThan(0.0);

        double ir01 = response.path("ir01").asDouble();
        assertThat(ir01).isFinite();
        assertThat(ir01).isLessThan(0.0);
        assertThat(Math.abs(ir01)).isBetween(10.0, 50_000.0);
        // DON-83: FLAT has no pillar structure — buckets omitted.
        assertThat(response.get("bucketedIr01").isNull()).isTrue();
    }

    @Test
    void marketCleanPriceProducesItsOwnZSpread() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("evaluationDate", CURVE_EVALUATION_DATE.toString());
        body.put("discountMode", "OIS_CURVE");
        body.set("discountCurve", usdSofrCurveRequest());
        body.put("marketCleanPrice", 100.0);

        JsonNode par = analyzeOk(body);
        assertThat(par.path("marketCleanPrice").asDouble()).isEqualTo(100.0);
        assertThat(par.path("marketZSpreadBps").asDouble())
                .isCloseTo(par.path("parZSpreadBps").asDouble(), within(1.0e-6));

        body.put("marketCleanPrice", 101.0);
        JsonNode rich = analyzeOk(body);
        assertThat(rich.path("marketZSpreadBps").asDouble())
                .isLessThan(rich.path("parZSpreadBps").asDouble());
    }

    @Test
    void identicalCurvesAreReusedButAQuoteChangeMisses() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("evaluationDate", CURVE_EVALUATION_DATE.toString());
        body.put("discountMode", "OIS_CURVE");
        ObjectNode curve = usdSofrCurveRequest();
        body.set("discountCurve", curve);

        assertThat(analyzeOk(body).path("discountCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(analyzeOk(body).path("discountCurve").path("curveReused").asBoolean()).isTrue();

        // The curve key ignores the bond; changing the coupon still reuses it.
        body.put("couponRate", 0.0430);
        assertThat(analyzeOk(body).path("discountCurve").path("curveReused").asBoolean()).isTrue();

        // A one-tenth-of-a-basis-point quote change is a different market.
        ObjectNode changedCurve = curve.deepCopy();
        ObjectNode firstQuote = (ObjectNode) changedCurve.path("quotes").get(0);
        firstQuote.put("rate", firstQuote.path("rate").asDouble() + 0.00002);
        body.set("discountCurve", changedCurve);
        assertThat(analyzeOk(body).path("discountCurve").path("curveReused").asBoolean()).isFalse();
        assertThat(analyzeOk(body).path("discountCurve").path("curveReused").asBoolean()).isTrue();
    }

    @Test
    void dv01QuoteBumpsStayOutOfTheMarketCurveCache() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("evaluationDate", CURVE_EVALUATION_DATE.toString());
        body.put("discountMode", "OIS_CURVE");
        body.set("discountCurve", usdSofrCurveRequest());

        JsonNode first = analyzeOk(body);
        assertThat(first.path("discountCurve").path("curveReused").asBoolean()).isFalse();
        // Exactly the base market curve. The +1bp and -1bp DV01 curves are
        // request-local and must not be inserted into the 32-entry LRU.
        assertThat(oisCurveCache.size()).isEqualTo(1);

        JsonNode second = analyzeOk(body);
        assertThat(second.path("discountCurve").path("curveReused").asBoolean()).isTrue();
        assertThat(oisCurveCache.size()).isEqualTo(1);
    }

    @Test
    void oisModeRequiresACurve() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("discountMode", "OIS_CURVE");

        mockMvc.perform(post("/api/v1/bonds/fixed-rate/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid Quant Parameter"))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("discountCurve")));
    }

    @Test
    void unknownDiscountModeReturns400() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("discountMode", "DISCOUNT_CURVE");

        mockMvc.perform(post("/api/v1/bonds/fixed-rate/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("discountMode")));
    }

    @Test
    void maturityPastCurveEndReturns400() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("evaluationDate", CURVE_EVALUATION_DATE.toString());
        body.put("maturityDate", "2060-01-15");
        body.put("discountMode", "OIS_CURVE");
        body.set("discountCurve", usdSofrCurveRequest());

        mockMvc.perform(post("/api/v1/bonds/fixed-rate/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("curve end")));
    }

    @Test
    void curveEvaluationDateMustMatchTheBond() throws Exception {
        ObjectNode body = ust5yRequest();
        body.put("evaluationDate", CURVE_EVALUATION_DATE.toString());
        ObjectNode curve = usdSofrCurveRequest();
        curve.put("evaluationDate", "2026-06-01");
        body.put("discountMode", "OIS_CURVE");
        body.set("discountCurve", curve);

        mockMvc.perform(post("/api/v1/bonds/fixed-rate/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("must match")));
    }

    @Test
    void snapshotRebuildMatchesTheLiveBootstrapForEveryInterpolation() throws Exception {
        for (String interpolation : new String[]{
                "LOG_LINEAR_DISCOUNT", "CUBIC_SPLINE", "CONVEX_MONOTONE"}) {
            ObjectNode curveNode = usdSofrCurveRequest();
            curveNode.put("interpolation", interpolation);
            jquant.service.api.curve.dto.OisBootstrapRequest request =
                    objectMapper.treeToValue(curveNode,
                            jquant.service.api.curve.dto.OisBootstrapRequest.class);

            executionGuard.execute(() -> {
                Date evaluationDate = QuantTypeMapper.toQuantDate(request.evaluationDate());
                Settings.instance.evaluationDate().equal(evaluationDate);
                jquant.service.api.curve.OisCurveFactory.BootstrappedOisCurve live =
                        jquant.service.api.curve.OisCurveFactory.bootstrap(
                                evaluationDate,
                                request.currency(),
                                request.overnightIndex(),
                                request.interpolation(),
                                request.settlementDays(),
                                request.quotes());
                jquant.termstructures.YieldTermStructure rebuilt =
                        oisCurveCache.resolve(request).curve();

                for (Date date : live.curve().dates()) {
                    assertThat(rebuilt.discount(date, false))
                            .isCloseTo(live.curve().discount(date, false), within(1.0e-12));
                }
                for (int months = 1; months <= 360; months += 7) {
                    Date date = live.referenceDate().add(
                            new jquant.time.Period(months, jquant.time.TimeUnit.MONTHS));
                    if (date.serialNumber() > live.curve().maxDate().serialNumber()) {
                        break;
                    }
                    assertThat(rebuilt.discount(date, false))
                            .isCloseTo(live.curve().discount(date, false), within(1.0e-12));
                }
                return null;
            });
        }
    }

    @Test
    void pooledWorkersIsolateSettingsFixingsAndCouponFlag() throws Exception {
        assumeTrue(executionGuard.poolSize() >= 2,
                "needs at least two pricing workers to prove concurrency");

        Date dateA = QuantTypeMapper.toQuantDate(LocalDate.of(2026, 12, 1));
        Date dateB = QuantTypeMapper.toQuantDate(LocalDate.of(2025, 6, 16));
        Date fixingA = new Date(1, jquant.time.Month.DECEMBER, 2026);
        Date fixingB = new Date(2, jquant.time.Month.JUNE, 2025);

        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            Future<Observation> a = callers.submit(() -> executionGuard.execute(() ->
                    observe(dateA, "POOL_A", fixingA, false, started, release)));
            Future<Observation> b = callers.submit(() -> executionGuard.execute(() ->
                    observe(dateB, "POOL_B", fixingB, true, started, release)));

            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            release.countDown();

            Observation observationA = a.get(15, TimeUnit.SECONDS);
            Observation observationB = b.get(15, TimeUnit.SECONDS);

            assertThat(observationA.evaluationDate()).isEqualTo(LocalDate.of(2026, 12, 1));
            assertThat(observationA.ownFixing()).isTrue();
            assertThat(observationA.otherFixing()).isFalse();
            assertThat(observationA.atPar()).isFalse();

            assertThat(observationB.evaluationDate()).isEqualTo(LocalDate.of(2025, 6, 16));
            assertThat(observationB.ownFixing()).isTrue();
            assertThat(observationB.otherFixing()).isFalse();
            assertThat(observationB.atPar()).isTrue();
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }

    private Observation observe(
            Date evaluationDate,
            String fixingName,
            Date fixingDate,
            boolean atPar,
            CountDownLatch started,
            CountDownLatch release) {
        Settings.instance.evaluationDate().equal(evaluationDate);
        IndexManager.Instance.addFixing(fixingName, fixingDate, 0.012, false);
        if (atPar) {
            IborCoupon.Settings.instance().createAtParCoupons();
        } else {
            IborCoupon.Settings.instance().createIndexedCoupons();
        }
        started.countDown();
        try {
            release.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        String otherName = "POOL_A".equals(fixingName) ? "POOL_B" : "POOL_A";
        return new Observation(
                QuantTypeMapper.toLocalDate(Settings.instance.evaluationDate().Date()),
                IndexManager.Instance.hasHistory(fixingName),
                IndexManager.Instance.hasHistory(otherName),
                IborCoupon.Settings.instance().usingAtParCoupons());
    }

    private record Observation(
            LocalDate evaluationDate,
            boolean ownFixing,
            boolean otherFixing,
            boolean atPar) {
    }

    private ObjectNode ust5yRequest() throws Exception {
        JsonNode presets = objectMapper.readTree(
                mockMvc.perform(get("/api/v1/bonds/presets"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        for (JsonNode preset : presets) {
            if ("ust-5y".equals(preset.path("id").asText())) {
                return (ObjectNode) preset.path("request").deepCopy();
            }
        }
        throw new AssertionError("missing bond preset ust-5y");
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

    private JsonNode analyzeOk(JsonNode request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/bonds/fixed-rate/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
