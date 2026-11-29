package com.example.aml.customer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KycAndRulePostgresIntegrationTest {
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.10-alpine");
    static { postgres.start(); }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;

    private String token(String role) throws Exception {
        String username = "synthetic_" + UUID.randomUUID().toString().replace("-", "");
        String password = "SyntheticPass123!";
        UUID userId = UUID.randomUUID();
        jdbc.update("insert into sys_user(id,username,password_hash,display_name) values(?,?,?,?)",
                userId, username, passwords.encode(password), "Synthetic Test User");
        jdbc.update("insert into sys_user_role(user_id,role_id) select ?,id from sys_role where code=?", userId, role);
        String response = mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(new com.example.aml.auth.AuthController.LoginRequest(username, password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).path("token").asText();
    }

    private UUID customer(String bearer) throws Exception {
        String no = "SYN-" + UUID.randomUUID().toString().substring(0, 12);
        String body = "{\"customerNo\":\"" + no + "\",\"customerType\":\"INDIVIDUAL\","
                + "\"fullName\":\"Synthetic Customer\",\"countryCode\":\"CN\",\"riskLevel\":\"LOW\"}";
        String result = mvc.perform(post("/api/customers").header("Authorization", bearer)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(result).path("id").asText());
    }

    @Test
    void defaultThreeRuleExecutionPersistsOnFlywayPostgres() throws Exception {
        String bearer = token("SYSTEM_ADMIN");
        UUID customerId = customer(bearer);
        String accountNo = "SYN-A-" + UUID.randomUUID().toString().substring(0, 12);
        mvc.perform(post("/api/accounts").header("Authorization", bearer).contentType("application/json")
                .content("{\"accountNo\":\"" + accountNo + "\",\"currency\":\"CNY\",\"customerId\":\""
                        + customerId + "\",\"relationType\":\"OWNER\",\"ownershipPercent\":100}"))
                .andExpect(status().isOk());
        String csv = "externalId,accountNo,counterpartyAccount,direction,amount,currency,transactionTime,transactionType,description\n"
                + "SYN-T-" + UUID.randomUUID() + "," + accountNo + ",SYN-OTHER,IN,120000.00,CNY,"
                + Instant.now() + ",TRANSFER,synthetic only\n";
        MockMultipartFile file = new MockMultipartFile("file", "synthetic.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/transactions/import").file(file).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(1));
        String first = mvc.perform(post("/api/rules/execute").header("Authorization", bearer)
                        .contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rules.length()").value(3))
                .andExpect(jsonPath("$.hits").value(1)).andReturn().getResponse().getContentAsString();
        UUID executionId = UUID.fromString(json.readTree(first).path("executionId").asText());
        assertThat(jdbc.queryForObject("select length(scope) from aml_rule_execution where id=?", Integer.class, executionId))
                .isGreaterThan(30);
        assertThat(jdbc.queryForObject("select status from aml_rule_execution where id=?", String.class, executionId))
                .isEqualTo("COMPLETED");
        mvc.perform(post("/api/rules/execute").header("Authorization", bearer)
                .contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hits").value(0));
    }

    @Test
    void ruleEvidenceRemainsHistoricalAcrossVersionAndRepeatExecution() throws Exception {
        String admin = token("SYSTEM_ADMIN");
        String auditor = token("AML_AUDITOR");
        UUID customerId = customer(admin);
        String accountNo = "SYN-A-" + UUID.randomUUID().toString().substring(0, 12);
        mvc.perform(post("/api/accounts").header("Authorization", admin).contentType("application/json")
                .content("{\"accountNo\":\"" + accountNo + "\",\"currency\":\"CNY\",\"customerId\":\""
                        + customerId + "\",\"relationType\":\"OWNER\",\"ownershipPercent\":100}"))
                .andExpect(status().isOk());
        Instant asOf = Instant.now().plusSeconds(5);
        StringBuilder csv = new StringBuilder("externalId,accountNo,counterpartyAccount,direction,amount,currency,transactionTime,transactionType,description\n");
        for (int i = 0; i < 10; i++) {
            csv.append("SYN-E-").append(UUID.randomUUID()).append(',').append(accountNo)
                    .append(",SYN-OTHER,IN,120000.00,CNY,").append(asOf.minusSeconds(60 + i))
                    .append(",TRANSFER,synthetic only\n");
        }
        mvc.perform(multipart("/api/transactions/import").file(new MockMultipartFile("file", "evidence.csv",
                        "text/csv", csv.toString().getBytes(StandardCharsets.UTF_8))).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(10));
        String execution = json.writeValueAsString(java.util.Map.of("asOf", asOf.toString()));
        mvc.perform(post("/api/rules/execute").header("Authorization", admin)
                .contentType("application/json").content(execution)).andExpect(status().isOk());
        mvc.perform(post("/api/rules/execute").header("Authorization", admin)
                .contentType("application/json").content(execution)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hits").value(0));
        for (String code : java.util.List.of("AML-R001", "AML-R002", "AML-R003")) {
            UUID alertId = jdbc.queryForObject("select a.id from aml_alert a join aml_rule_hit h on h.id=a.rule_hit_id "
                    + "join aml_rule r on r.id=h.rule_id where a.customer_id=? and r.code=? limit 1",
                    UUID.class, customerId, code);
            String path = "/api/alerts/" + alertId;
            mvc.perform(get(path).header("Authorization", auditor)).andExpect(status().isForbidden());
            JsonNode before = json.readTree(mvc.perform(get(path).header("Authorization", admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.evidence.complete").value(true))
                    .andReturn().getResponse().getContentAsString());
            String metric = code.equals("AML-R002") ? "10.0000" : code.equals("AML-R003") ? "1200000.0000" : "120000.0000";
            assertThat(before.path("evidence").path("metric").decimalValue())
                    .isEqualByComparingTo(metric);
            assertThat(before.path("evidence").path("threshold").decimalValue()).isEqualByComparingTo(
                    code.equals("AML-R002") ? "10" : code.equals("AML-R003") ? "300000" : "100000");
            assertThat(before.path("transactions").size()).isEqualTo(code.equals("AML-R001") ? 1 : 10);
            assertThat(before.path("evidence").path("parameters").isObject()).isTrue();
            assertThat(before.path("evidence").path("windowStart").isNull()).isFalse();
            if (code.equals("AML-R001")) {
                int originalVersion = jdbc.queryForObject("select active_version from aml_rule where code='AML-R001'", Integer.class);
                try {
                    mvc.perform(post("/api/rules/AML-R001/versions").header("Authorization", admin)
                            .contentType("application/json").content("{\"parameters\":{\"amountThreshold\":200000},\"description\":\"Synthetic version\"}"))
                            .andExpect(status().isOk());
                    JsonNode after = json.readTree(mvc.perform(get(path).header("Authorization", admin))
                            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                    assertThat(after.path("evidence")).isEqualTo(before.path("evidence"));
                    assertThat(after.path("alert").path("ruleVersion").asInt()).isEqualTo(before.path("alert").path("ruleVersion").asInt());
                } finally {
                    jdbc.update("update aml_rule set active_version=? where code='AML-R001'", originalVersion);
                }
            }
        }
        UUID oldAlert = jdbc.queryForObject("select id from aml_alert where customer_id=? limit 1", UUID.class, customerId);
        jdbc.update("update aml_rule_hit set metric=null,parameters_json=null where id=(select rule_hit_id from aml_alert where id=?)", oldAlert);
        mvc.perform(get("/api/alerts/" + oldAlert).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.evidence.complete").value(false));
    }

    @Test
    void kycSubmissionReviewExpiryAndAuditPersist() throws Exception {
        String admin = token("SYSTEM_ADMIN");
        String analyst = token("AML_ANALYST");
        String manager = token("AML_MANAGER");
        UUID customerId = customer(admin);
        String path = "/api/customers/" + customerId + "/kyc";
        mvc.perform(post(path + "/submit").header("Authorization", admin).contentType("application/json")
                .content("{\"documentSummary\":\"Synthetic masked identity summary\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("PENDING"));
        mvc.perform(post(path + "/submit").header("Authorization", admin).contentType("application/json")
                .content("{\"documentSummary\":\"duplicate\"}"))
                .andExpect(status().isBadRequest());
        String approval = "{\"decision\":\"VERIFIED\",\"reason\":\"Synthetic data checked\",\"expiresAt\":\""
                + Instant.now().plusSeconds(3600) + "\"}";
        mvc.perform(post(path + "/review").header("Authorization", analyst).contentType("application/json")
                .content(approval)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/review").header("Authorization", manager).contentType("application/json")
                .content(approval)).andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("VERIFIED"))
                .andExpect(jsonPath("$.history.length()").value(2));
        mvc.perform(post(path + "/review").header("Authorization", admin).contentType("application/json")
                .content(approval)).andExpect(status().isBadRequest());
        jdbc.update("update aml_customer_kyc set expires_at=now()-interval '1 second' where customer_id=?", customerId);
        mvc.perform(get(path).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("EXPIRED"));
        mvc.perform(post(path + "/submit").header("Authorization", admin).contentType("application/json")
                .content("{\"documentSummary\":\"Synthetic renewal summary\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("PENDING"))
                .andExpect(jsonPath("$.history.length()").value(4));
        mvc.perform(post(path + "/review").header("Authorization", admin).contentType("application/json")
                .content("{\"decision\":\"REJECTED\",\"reason\":\"Need updated synthetic summary\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("REJECTED"));
        assertThat(jdbc.queryForObject("select count(*) from aml_customer_kyc_history where customer_id=?",
                Integer.class, customerId)).isEqualTo(5);
        assertThat(jdbc.queryForObject("select count(*) from sys_audit_log where resource_type='CUSTOMER_KYC'",
                Integer.class)).isGreaterThanOrEqualTo(4);
        assertThat(jdbc.queryForObject("select risk_level from aml_customer where id=?", String.class, customerId))
                .isEqualTo("LOW");
    }

    @Test
    void draftRejectionResubmissionAndProfileChangePersist() throws Exception {
        String admin = token("SYSTEM_ADMIN");
        String analyst = token("AML_ANALYST");
        UUID customerId = customer(admin);
        String path = "/api/customers/" + customerId + "/kyc";
        mvc.perform(put(path).header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("DRAFT"));
        mvc.perform(post(path + "/submit").header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"\"}"))
                .andExpect(status().isBadRequest());
        String draft = mvc.perform(put(path).header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"Synthetic masked summary\",\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.version").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(draft).path("history").size()).isEqualTo(2);
        mvc.perform(put(path).header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"stale\",\"version\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path + "/submit").header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"Synthetic masked summary\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("PENDING"));
        mvc.perform(put(path).header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"too late\",\"version\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/kyc/pending").header("Authorization", analyst)).andExpect(status().isForbidden());
        mvc.perform(get("/api/kyc/pending").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].customerId",
                        org.hamcrest.Matchers.hasItem(customerId.toString())));
        mvc.perform(post(path + "/review").header("Authorization", admin).contentType("application/json")
                .content("{\"decision\":\"REJECTED\",\"reason\":\"Need masked details\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("REJECTED"));
        mvc.perform(put(path).header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"Updated synthetic summary\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("DRAFT"));
        mvc.perform(post(path + "/submit").header("Authorization", analyst).contentType("application/json")
                .content("{\"documentSummary\":\"Updated synthetic summary\"}"))
                .andExpect(status().isOk());
        String approval = "{\"decision\":\"VERIFIED\",\"reason\":\"Synthetic review\",\"expiresAt\":\""
                + Instant.now().plusSeconds(3600) + "\"}";
        mvc.perform(post(path + "/review").header("Authorization", admin).contentType("application/json")
                .content(approval)).andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("VERIFIED"));
        mvc.perform(get(path + "/history").header("Authorization", analyst))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].toStatus").value("VERIFIED"));
        mvc.perform(get("/api/kyc/pending").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].customerId",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(customerId.toString()))));
        mvc.perform(put("/api/customers/" + customerId).header("Authorization", admin).contentType("application/json")
                .content("{\"fullName\":\"Synthetic Changed\",\"countryCode\":\"CN\","
                        + "\"riskLevel\":\"LOW\",\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.current.status").value("DRAFT"));
        assertThat(jdbc.queryForObject("select risk_level from aml_customer where id=?", String.class, customerId))
                .isEqualTo("LOW");
        assertThat(jdbc.queryForObject("select count(*) from aml_customer_kyc_history where customer_id=? and data_version is not null",
                Integer.class, customerId)).isGreaterThanOrEqualTo(6);
    }

    @Test
    void reassessmentAndConcurrentReviewKeepSingleDecision() throws Exception {
        String admin = token("SYSTEM_ADMIN");
        String manager = token("AML_MANAGER");
        UUID customerId = customer(admin);
        String path = "/api/customers/" + customerId + "/kyc";
        String approval = "{\"decision\":\"VERIFIED\",\"reason\":\"Synthetic review\",\"expiresAt\":\""
                + Instant.now().plusSeconds(3600) + "\"}";
        mvc.perform(post(path + "/submit").header("Authorization", admin).contentType("application/json")
                .content("{\"documentSummary\":\"Synthetic summary\"}")).andExpect(status().isOk());
        mvc.perform(post(path + "/review").header("Authorization", manager).contentType("application/json")
                .content(approval)).andExpect(status().isOk());
        mvc.perform(post(path + "/reassessment").header("Authorization", manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.current.status").value("DRAFT"));
        mvc.perform(post(path + "/reassessment").header("Authorization", manager))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path + "/submit").header("Authorization", admin).contentType("application/json")
                .content("{\"documentSummary\":\"Synthetic follow-up\"}")).andExpect(status().isOk());
        var pool = Executors.newFixedThreadPool(2);
        try {
            var calls = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() ->
                    mvc.perform(post(path + "/review").header("Authorization", manager)
                            .contentType("application/json").content(approval))
                            .andReturn().getResponse().getStatus())).toList();
            assertThat(calls.stream().map(f -> {
                try { return f.get(15, TimeUnit.SECONDS); }
                catch (Exception e) { throw new RuntimeException(e); }
            }).toList()).containsExactlyInAnyOrder(200, 400);
        } finally { pool.shutdownNow(); }
        assertThat(jdbc.queryForObject("select count(*) from aml_customer_kyc_history where customer_id=? and to_status='VERIFIED'",
                Integer.class, customerId)).isEqualTo(2);
    }
}
