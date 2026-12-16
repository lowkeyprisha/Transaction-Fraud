package com.txrisk.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** End-to-end REST tests through MockMvc against the H2-backed application context. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;

    private Map<String, Object> tx(String account, double amount, String merchant, double lat, double lon,
                                   String country, Instant at) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("accountId", account);
        body.put("merchantId", merchant);
        body.put("merchantCategory", "GROCERY");
        body.put("amount", amount);
        body.put("currency", "USD");
        body.put("latitude", lat);
        body.put("longitude", lon);
        body.put("countryCode", country);
        body.put("ipAddress", "203.0.113.9");
        body.put("deviceId", "dev-api");
        body.put("createdAt", at.toString());
        return body;
    }

    private JsonNode score(Map<String, Object> body) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/transactions/score").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("POST /transactions/score returns decision, breakdown and audit hash; detail verifies the entry")
    void scoreAndInspect() throws Exception {
        String account = "API-" + UUID.randomUUID().toString().substring(0, 8);
        Instant t0 = Instant.parse("2026-05-01T15:00:00Z");

        JsonNode first = score(tx(account, 64.10, "M-00001", 40.7128, -74.0060, "US", t0));
        assertThat(first.get("decision").asText()).isEqualTo("APPROVE");
        assertThat(first.get("rules")).hasSize(5);
        assertThat(first.at("/audit/currentHash").asText()).hasSize(64);

        JsonNode travel = score(tx(account, 220.00, "M-00002", 51.5074, -0.1278, "GB", t0.plusSeconds(900)));
        assertThat(travel.get("decision").asText()).isEqualTo("BLOCK");
        assertThat(travel.get("triggeredRules").toString()).contains("GEO_MISMATCH");
        assertThat(travel.at("/audit/prevHash").asText()).isNotEqualTo(travel.at("/audit/currentHash").asText());

        String id = travel.get("transactionId").asText();
        mvc.perform(get("/api/v1/transactions/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auditVerified").value(true))
                .andExpect(jsonPath("$.rules", hasSize(5)))
                .andExpect(jsonPath("$.audit.transactionId").value(id))
                .andExpect(jsonPath("$.queryTimeMs").isNumber());
    }

    @Test
    @DisplayName("duplicate swipe through the API is flagged for review")
    void duplicateViaApi() throws Exception {
        String account = "API-" + UUID.randomUUID().toString().substring(0, 8);
        Instant t0 = Instant.parse("2026-05-02T15:00:00Z");
        score(tx(account, 19.99, "M-00077", 40.7128, -74.0060, "US", t0));
        JsonNode second = score(tx(account, 19.99, "M-00077", 40.7128, -74.0060, "US", t0.plusSeconds(20)));
        assertThat(second.get("decision").asText()).isEqualTo("REVIEW");
        assertThat(second.get("triggeredRules").toString()).contains("DUPLICATE");

        mvc.perform(get("/api/v1/transactions/flagged").param("accountId", account))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.accessPath").value("idx_account_created"))
                .andExpect(jsonPath("$.queryTimeMs").isNumber());
    }

    @Test
    @DisplayName("invalid input is rejected with 400 and a readable message")
    void validation() throws Exception {
        mvc.perform(post("/api/v1/transactions/score").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"A\",\"amount\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("amount")));
        mvc.perform(get("/api/v1/transactions/flagged").param("decision", "APPROVE"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions/not-a-tsid")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions/0000000000000")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("rules can be listed and tuned live; unknown rules and thresholds are rejected")
    void rulesApi() throws Exception {
        mvc.perform(get("/api/v1/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].ruleName").value("VELOCITY"));

        mvc.perform(put("/api/v1/rules/HIGH_RISK_CONTEXT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weight\":55,\"thresholds\":{\"nightAmountThreshold\":750}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weight").value(55))
                .andExpect(jsonPath("$.thresholds.nightAmountThreshold").value(750));

        mvc.perform(put("/api/v1/rules/HIGH_RISK_CONTEXT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"thresholds\":{\"unknownKey\":1}}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/rules/NOT_A_RULE").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());

        mvc.perform(put("/api/v1/rules/HIGH_RISK_CONTEXT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weight\":40,\"thresholds\":{\"nightAmountThreshold\":1000}}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("audit ledger is readable and verifiable, but exposes no write endpoints")
    void auditApi() throws Exception {
        for (int i = 0; i < 6; i++) {
            score(tx("API-AUDIT", 10 + i, "M-" + i, 40.7, -74.0, "US", Instant.parse("2026-05-03T15:00:00Z").plusSeconds(i * 600L)));
        }
        MvcResult first = mvc.perform(get("/api/v1/audit/logs").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.content[0].currentHash").isString())
                .andReturn();
        String firstBody = first.getResponse().getContentAsString();
        long head = ((Number) com.jayway.jsonpath.JsonPath.read(firstBody, "$.content[0].sequenceNum")).longValue();
        String headPrev = com.jayway.jsonpath.JsonPath.read(firstBody, "$.content[0].prevHash");
        assertThat((String) com.jayway.jsonpath.JsonPath.read(firstBody, "$.content[1].currentHash")).isEqualTo(headPrev);
        assertThat(head).isEqualTo(((Number) com.jayway.jsonpath.JsonPath.read(firstBody, "$.totalElements")).longValue());
        // keyset paging: page 1 starts exactly 5 entries below the head, and links back to page 0
        mvc.perform(get("/api/v1/audit/logs").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sequenceNum").value(head - 5));
        mvc.perform(get("/api/v1/audit/logs").param("page", "0").param("size", "2"))
                .andExpect(jsonPath("$.content[1].currentHash").value(headPrev));
        mvc.perform(get("/api/v1/audit/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
        mvc.perform(put("/api/v1/audit/logs").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/audit/logs"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("benchmark runs asynchronously with pollable progress")
    void benchmarkApi() throws Exception {
        MvcResult started = mvc.perform(post("/api/v1/benchmark/run").param("count", "1000"))
                .andExpect(status().isAccepted())
                .andReturn();
        String jobId = json.readTree(started.getResponse().getContentAsString()).get("jobId").asText();

        JsonNode status = null;
        for (int i = 0; i < 300; i++) {
            MvcResult poll = mvc.perform(get("/api/v1/benchmark/status/" + jobId)).andExpect(status().isOk())
                    .andReturn();
            status = json.readTree(poll.getResponse().getContentAsString());
            String state = status.get("status").asText();
            if (state.equals("COMPLETED") || state.equals("FAILED")) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(status).isNotNull();
        assertThat(status.get("status").asText()).as(String.valueOf(status.get("error"))).isEqualTo("COMPLETED");
        assertThat(status.at("/report/totalTransactions").asInt()).isEqualTo(1000);
        assertThat(status.at("/report/sla/p95Passed").isBoolean()).isTrue();

        mvc.perform(get("/api/v1/benchmark/latest")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/benchmark/run").param("count", "5")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/benchmark/status/unknown")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("analytics summary aggregates the rollups")
    void analyticsApi() throws Exception {
        mvc.perform(get("/api/v1/analytics/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskTiers", hasSize(3)))
                .andExpect(jsonPath("$.ruleHits", hasSize(5)))
                .andExpect(jsonPath("$.timeSeries", hasSize(168)))
                .andExpect(jsonPath("$.engine.rulesTotal").value(5));
    }
}
