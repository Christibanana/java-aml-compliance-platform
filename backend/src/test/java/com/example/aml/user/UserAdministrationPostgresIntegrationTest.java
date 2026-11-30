package com.example.aml.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;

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
class UserAdministrationPostgresIntegrationTest {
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

    private final String syntheticPassword = "SyntheticPass123!";

    private record Account(UUID id, String username, String bearer) {}

    private Account account(String role) throws Exception {
        UUID id = UUID.randomUUID();
        String username = "syn_" + id.toString().replace("-", "");
        jdbc.update("insert into sys_user(id,username,password_hash,display_name) values(?,?,?,?)",
                id, username, passwords.encode(syntheticPassword), "Synthetic User");
        jdbc.update("insert into sys_user_role(user_id,role_id) select ?,id from sys_role where code=?", id, role);
        return new Account(id, username, login(username, syntheticPassword));
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(new com.example.aml.auth.AuthController.LoginRequest(username, password))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsString()).path("token").asText();
    }

    private String body(String path, String bearer) throws Exception {
        return mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void managesUsersRolesPasswordsLocksAndAuditWithoutExposingHashes() throws Exception {
        Account admin = account("SYSTEM_ADMIN");
        String username = "managed_" + UUID.randomUUID().toString().replace("-", "");
        String created = mvc.perform(post("/api/users").header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"username\":\"" + username
                                + "\",\"displayName\":\"Synthetic Analyst\",\"password\":\""
                                + syntheticPassword + "\",\"roles\":[\"AML_ANALYST\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.roles[0]").value("AML_ANALYST"))
                .andReturn().getResponse().getContentAsString();
        assertThat(created).doesNotContain("passwordHash", syntheticPassword);
        UUID id = UUID.fromString(json.readTree(created).path("id").asText());
        String analyst = login(username, syntheticPassword);
        mvc.perform(get("/api/users").header("Authorization", analyst)).andExpect(status().isForbidden());
        mvc.perform(get("/api/roles").header("Authorization", analyst)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users/me").header("Authorization", analyst)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username));

        mvc.perform(get("/api/users").header("Authorization", admin.bearer())
                        .param("keyword", username).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        assertThat(body("/api/users/" + id, admin.bearer())).doesNotContain("passwordHash");
        mvc.perform(put("/api/users/{id}", id).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"displayName\":\"Synthetic Investigator\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("Synthetic Investigator"));
        mvc.perform(get("/api/cases/investigators").header("Authorization", analyst)).andExpect(status().isForbidden());
        mvc.perform(put("/api/users/{id}/roles", id).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"roles\":[\"AML_INVESTIGATOR\"]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/cases/investigators").header("Authorization", analyst)).andExpect(status().isOk());
        mvc.perform(post("/api/customers").header("Authorization", analyst).contentType("application/json")
                        .content("{\"customerNo\":\"SYN-DENIED\",\"customerType\":\"INDIVIDUAL\","
                                + "\"fullName\":\"Synthetic Denied\",\"countryCode\":\"CN\",\"riskLevel\":\"LOW\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/users/{id}/enabled", id).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"enabled\":false}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/users/me").header("Authorization", analyst)).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/users/{id}/enabled", id).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"enabled\":true}"))
                .andExpect(status().isOk());

        String newPassword = "SyntheticReset456!";
        mvc.perform(post("/api/users/{id}/password-reset", id).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"newPassword\":\"" + newPassword + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/users/me").header("Authorization", analyst)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + syntheticPassword + "\"}"))
                .andExpect(status().isUnauthorized());
        String resetBearer = login(username, newPassword);

        jdbc.update("update sys_user set failed_attempts=5,locked_until=? where id=?",
                java.sql.Timestamp.from(Instant.now().plusSeconds(900)), id);
        mvc.perform(get("/api/users/me").header("Authorization", resetBearer)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/{id}", id).header("Authorization", admin.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.locked").value(true));
        mvc.perform(post("/api/users/{id}/unlock", id).header("Authorization", admin.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.failedAttempts").value(0));
        String activeBearer = login(username, newPassword);
        mvc.perform(post("/api/users/me/password").header("Authorization", activeBearer)
                        .contentType("application/json").content("{\"currentPassword\":\"" + newPassword
                                + "\",\"newPassword\":\"SyntheticChanged789!\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/users/me").header("Authorization", activeBearer)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + newPassword + "\"}"))
                .andExpect(status().isUnauthorized());
        login(username, "SyntheticChanged789!");

        String audit = body("/api/users/" + id + "/audit", admin.bearer());
        assertThat(audit).contains("RESET_PASSWORD", "UNLOCK", "ASSIGN_ROLES", "DISABLE", "CHANGE_PASSWORD")
                .doesNotContain(newPassword, syntheticPassword, "passwordHash");
    }

    @Test
    void protectsLastActiveAdministratorAndRejectsPrivilegeEscalation() throws Exception {
        Account admin = account("SYSTEM_ADMIN");
        // Other tests can have admins in this container, so keep only this test's admin active during the assertion.
        jdbc.update("update sys_user set enabled=false where id<>? and id in "
                + "(select ur.user_id from sys_user_role ur join sys_role r on r.id=ur.role_id "
                + "where r.code='SYSTEM_ADMIN')", admin.id());
        mvc.perform(put("/api/users/{id}/enabled", admin.id()).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"enabled\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/users/{id}/roles", admin.id()).header("Authorization", admin.bearer())
                        .contentType("application/json").content("{\"roles\":[\"AML_ANALYST\"]}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select enabled from sys_user where id=?", Boolean.class, admin.id())).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from sys_user_role ur join sys_role r on r.id=ur.role_id "
                + "where ur.user_id=? and r.code='SYSTEM_ADMIN'", Integer.class, admin.id())).isEqualTo(1);
        Account analyst = account("AML_ANALYST");
        mvc.perform(put("/api/users/{id}/roles", analyst.id()).header("Authorization", analyst.bearer())
                        .contentType("application/json").content("{\"roles\":[\"SYSTEM_ADMIN\"]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void concurrentAdministratorsCannotBothDisableEachOther() throws Exception {
        Account first = account("SYSTEM_ADMIN");
        Account second = account("SYSTEM_ADMIN");
        jdbc.update("update sys_user set enabled=false where id not in (?,?) and id in "
                + "(select ur.user_id from sys_user_role ur join sys_role r on r.id=ur.role_id "
                + "where r.code='SYSTEM_ADMIN')", first.id(), second.id());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> disable(first.bearer(), second.id()));
            var two = executor.submit(() -> disable(second.bearer(), first.id()));
            int firstStatus = one.get(30, TimeUnit.SECONDS);
            int secondStatus = two.get(30, TimeUnit.SECONDS);
            assertThat(firstStatus == 200 && secondStatus == 200).isFalse();
            assertThat(jdbc.queryForObject("select count(distinct u.id) from sys_user u "
                    + "join sys_user_role ur on ur.user_id=u.id join sys_role r on r.id=ur.role_id "
                    + "where u.enabled=true and r.code='SYSTEM_ADMIN'", Integer.class)).isGreaterThanOrEqualTo(1);
        }
    }

    private int disable(String bearer, UUID id) throws Exception {
        return mvc.perform(put("/api/users/{id}/enabled", id).header("Authorization", bearer)
                        .contentType("application/json").content("{\"enabled\":false}"))
                .andReturn().getResponse().getStatus();
    }
}
