package com.example.aml.auth;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthDtoRedactionTest {
    @Test
    void debugRepresentationsDoNotContainCredentials() {
        var request = new AuthController.LoginRequest("synthetic", "SyntheticOnly123!");
        var response = new AuthController.LoginResponse("synthetic.jwt.token", "Bearer", "Synthetic User",
                Set.of("AML_ANALYST"), Set.of("CUSTOMER_READ"));
        assertThat(request.toString()).doesNotContain("SyntheticOnly123!");
        assertThat(response.toString()).doesNotContain("synthetic.jwt.token");
    }
}
