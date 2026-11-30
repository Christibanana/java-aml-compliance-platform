package com.example.aml.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReportCenterPostgresIntegrationTest {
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

    @Autowired JdbcTemplate jdbc;
    @Autowired ReportCenterService center;
    @Autowired ReportExportService legacy;
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;

    private static final LocalDate FROM = LocalDate.of(2025, 2, 2);
    private static final LocalDate TO = LocalDate.of(2025, 2, 3);

    private ReportCenterService.Filter filter(ReportCenterService.Type type) {
        return center.filter(type, FROM, TO, null, null, null);
    }

    private UUID customer(String name, String risk) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_customer(id,customer_no,customer_type,full_name,risk_level) values(?,?,?,?,?)",
                id, "SYN-" + id, "INDIVIDUAL", name, risk);
        return id;
    }

    private UUID account(UUID customer) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_account(id,account_no,currency,opened_at) values(?,?,?,?)",
                id, "SYN-" + id, "CNY", at("2025-01-01T00:00:00Z"));
        jdbc.update("insert into aml_account_customer(account_id,customer_id,relation_type) values(?,?,?)",
                id, customer, "OWNER");
        return id;
    }

    private UUID transaction(UUID account, String currency, String amount, String time) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_transaction(id,external_id,account_id,direction,amount,currency,transaction_time,transaction_type,status,source) "
                        + "values(?,?,?,'IN',?,?,?,'TRANSFER','COMPLETED','SYNTHETIC')",
                id, "SYN-" + id, account, new BigDecimal(amount), currency, at(time));
        return id;
    }

    private UUID hit(UUID execution, UUID rule, UUID customer, String time) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_rule_hit(id,execution_id,rule_id,rule_version,customer_id,hit_key,explanation,created_at) "
                        + "values(?,?,?,1,?,?,?,?)", id, execution, rule, customer, "SYN-" + id,
                "Synthetic test hit", at(time));
        return id;
    }

    private UUID alert(UUID hit, UUID customer, String created, String closed) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_alert(id,alert_no,rule_hit_id,customer_id,risk_level,status,summary,created_at) "
                        + "values(?,?,?,?, 'HIGH','CLOSED','Synthetic test alert',?)",
                id, "SYN-" + id, hit, customer, at(created));
        jdbc.update("insert into aml_alert_history(alert_id,from_status,to_status,comment,occurred_at) "
                        + "values(?,'IN_REVIEW','CLOSED','Synthetic closure',?)", id, at(closed));
        return id;
    }

    private void caseRecord(String created, String started, String closed) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aml_case(id,case_no,title,status,priority,closed_at,created_at) "
                        + "values(?,?,'Synthetic case','CLOSED','HIGH',?,?)",
                id, "SYN-" + id, at(closed), at(created));
        jdbc.update("insert into aml_case_history(case_id,from_status,to_status,comment,occurred_at) "
                        + "values(?,'OPEN','INVESTIGATING','Synthetic start',?)", id, at(started));
    }

    private static Timestamp at(String time) { return Timestamp.from(Instant.parse(time)); }

    private String token(String role) throws Exception {
        UUID id = UUID.randomUUID();
        String username = "syn_" + id.toString().replace("-", "");
        String password = "SyntheticPass123!";
        jdbc.update("insert into sys_user(id,username,password_hash,display_name) values(?,?,?,?)",
                id, username, passwords.encode(password), "Synthetic User");
        jdbc.update("insert into sys_user_role(user_id,role_id) select ?,id from sys_role where code=?", id, role);
        String response = mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(new com.example.aml.auth.AuthController.LoginRequest(username, password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).path("token").asText();
    }

    @Test
    void aggregatesBoundariesAndFilteredCsvAgreeOnFlywayPostgres() throws Exception {
        customer("Synthetic Low", "LOW");
        UUID high = customer("=2+2", "HIGH");
        UUID account = account(high);
        transaction(account, "CNY", "9.00", "2025-02-01T15:59:59Z");
        UUID cny = transaction(account, "CNY", "100.00", "2025-02-01T16:00:00Z");
        UUID usd = transaction(account, "USD", "5.00", "2025-02-03T15:59:59Z");
        transaction(account, "CNY", "99.00", "2025-02-03T16:00:00Z");
        UUID rule = jdbc.queryForObject("select id from aml_rule where code='AML-R001'", UUID.class);
        UUID execution = UUID.randomUUID();
        jdbc.update("insert into aml_rule_execution(id,execution_key,scope,started_at,status) values(?,?,?,?,?)",
                execution, "SYN-" + execution, "SYNTHETIC", at("2025-02-02T00:00:00Z"), "COMPLETED");
        UUID inPeriod = hit(execution, rule, high, "2025-02-02T00:00:00Z");
        hit(execution, rule, high, "2025-02-02T01:00:00Z");
        UUID earlier = hit(execution, rule, high, "2025-02-01T00:00:00Z");
        jdbc.update("insert into aml_rule_hit_transaction(rule_hit_id,transaction_id) values(?,?)", inPeriod, cny);
        jdbc.update("insert into aml_rule_hit_transaction(rule_hit_id,transaction_id) values(?,?)", inPeriod, usd);
        alert(inPeriod, high, "2025-02-02T02:00:00Z", "2025-02-02T03:00:00Z");
        alert(earlier, high, "2025-02-01T02:00:00Z", "2025-02-02T04:00:00Z");
        caseRecord("2025-02-02T00:00:00Z", "2025-02-02T01:00:00Z", "2025-02-02T02:00:00Z");
        caseRecord("2025-02-01T00:00:00Z", "2025-02-02T03:00:00Z", "2025-02-02T05:00:00Z");

        var customers = center.report(ReportCenterService.Type.CUSTOMER_RISK,
                center.filter(ReportCenterService.Type.CUSTOMER_RISK, null, null, null, null, null), 0, 20);
        assertThat(customers.total()).isEqualTo(2);
        assertThat(customers.riskDistribution()).extracting(ReportCenterService.Metric::name)
                .containsExactly("HIGH", "LOW");
        var highOnly = center.report(ReportCenterService.Type.CUSTOMER_RISK,
                center.filter(ReportCenterService.Type.CUSTOMER_RISK, null, null, "HIGH", null, null), 0, 20);
        assertThat(highOnly.total()).isEqualTo(1);
        var transactions = center.report(ReportCenterService.Type.TRANSACTIONS,
                filter(ReportCenterService.Type.TRANSACTIONS), 0, 20);
        assertThat(transactions.total()).isEqualTo(2);
        assertThat(transactions.currencyTotals()).extracting(ReportCenterService.CurrencyTotal::currency)
                .containsExactly("CNY", "USD");
        assertThat(transactions.currencyTotals().get(0).amount()).isEqualByComparingTo("100.00");
        assertThat(transactions.currencyTotals().get(1).amount()).isEqualByComparingTo("5.00");
        var alerts = center.report(ReportCenterService.Type.ALERTS, filter(ReportCenterService.Type.ALERTS), 0, 20);
        assertThat(alerts.total()).isEqualTo(1);
        assertThat(alerts.metrics().get("closedInPeriod")).isEqualTo(2L);
        var cases = center.report(ReportCenterService.Type.CASES, filter(ReportCenterService.Type.CASES), 0, 20);
        assertThat(cases.total()).isEqualTo(1);
        assertThat(cases.metrics().get("closedInPeriod")).isEqualTo(2L);
        assertThat((BigDecimal) cases.metrics().get("averageInvestigationHours")).isEqualByComparingTo("1.50");
        var hits = center.report(ReportCenterService.Type.RULE_HITS, filter(ReportCenterService.Type.RULE_HITS), 0, 20);
        assertThat(hits.total()).isEqualTo(2);
        assertThat(hits.metrics().get("generatedAlerts")).isEqualTo(1L);
        assertThat(hits.ruleHits()).extracting(ReportCenterService.RuleMetric::hits).containsExactly(2L);
        var page = center.report(ReportCenterService.Type.RULE_HITS, filter(ReportCenterService.Type.RULE_HITS), 0, 1);
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.content()).hasSize(1);
        String legacyCsv = new String(legacy.export(ReportExportService.ReportType.RULE_HITS,
                ReportRange.of(FROM, TO)).content(), StandardCharsets.UTF_8);
        var oldRows = CSVFormat.DEFAULT.parse(new StringReader(legacyCsv.substring(1))).getRecords();
        var r001 = oldRows.stream().filter(row -> row.get(0).equals("AML-R001")).findFirst().orElseThrow();
        assertThat(r001.get(3)).isEqualTo("2");
        assertThat(r001.get(5)).isEqualTo("2");

        String admin = token("SYSTEM_ADMIN");
        byte[] exported = mvc.perform(get("/api/reports/center/CUSTOMER_RISK/csv")
                        .param("riskLevel", "HIGH").header("Authorization", admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String csv = new String(exported, StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFF").contains("'=2+2");
        var records = CSVFormat.DEFAULT.parse(new StringReader(csv.substring(1))).getRecords();
        assertThat(records).hasSize(2);
        assertThat(records.get(1).get(1)).isEqualTo("'=2+2");
        assertThatThrownBy(() -> center.filter(ReportCenterService.Type.CUSTOMER_RISK, FROM, TO, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> center.filter(ReportCenterService.Type.TRANSACTIONS, FROM, TO, null, "LARGE_SINGLE_TRANSACTION", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(center.report(ReportCenterService.Type.TRANSACTIONS,
                center.filter(ReportCenterService.Type.TRANSACTIONS, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 1), null, null, null), 0, 20).total())
                .isZero();
    }

    @Test
    void exportRequiresReportPermission() throws Exception {
        String investigator = token("AML_INVESTIGATOR");
        mvc.perform(get("/api/reports/center/TRANSACTIONS/csv").header("Authorization", investigator))
                .andExpect(status().isForbidden());
    }
}
