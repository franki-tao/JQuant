package jquant.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "jquant.execution.pool-size=1")
@AutoConfigureMockMvc
class ChinaIntegrationTest {
    private static final String BASE = "/api/v1/china/";
    @Autowired MockMvc mvc;

    @Test void examplesCalibrateBothCurves() throws Exception {
        for (String index : List.of("FR007", "SHIBOR_3M")) {
            String json = mvc.perform(get(BASE + "curves/example").param("index", index))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            mvc.perform(post(BASE + "curves/bootstrap").contentType(APPLICATION_JSON).content(json))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.index").value(index))
                    .andExpect(jsonPath("$.spot").value("2026-05-19"))
                    .andExpect(jsonPath("$.nodes[0].discount").isNumber());
        }
    }

    @Test void allContractsHaveEligibleBaskets() throws Exception {
        for (String contract : List.of("TS", "TF", "T", "TL")) {
            String json = mvc.perform(get(BASE + "futures/example").param("contract", contract))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            mvc.perform(post(BASE + "futures/analyze").contentType(APPLICATION_JSON).content(json))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.contract").value(contract))
                    .andExpect(jsonPath("$.ctd").isString())
                    .andExpect(jsonPath("$.deliveries[1].impliedRepo").isNumber())
                    .andExpect(jsonPath("$.excluded").isEmpty());
        }
    }

    @Test void malformedRequestsAreClientErrors() throws Exception {
        mvc.perform(get(BASE + "futures/example").param("contract", "UNKNOWN"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(BASE + "curves/bootstrap").contentType(APPLICATION_JSON)
                .content("{\"index\":\"SOFR\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(BASE + "futures/analyze").contentType(APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }
}
