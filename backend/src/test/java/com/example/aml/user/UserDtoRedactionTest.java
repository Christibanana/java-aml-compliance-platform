package com.example.aml.user;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UserDtoRedactionTest {
    @Test
    void passwordRequestsDoNotRevealSecretsInDebugStrings() {
        assertThat(new UserAdministrationController.CreateRequest("synthetic", "Synthetic User",
                "SyntheticPass123!", Set.of("AML_ANALYST")).toString()).doesNotContain("SyntheticPass123!");
        assertThat(new UserAdministrationController.PasswordRequest("SyntheticReset456!").toString())
                .doesNotContain("SyntheticReset456!");
        assertThat(new UserAdministrationController.ChangePasswordRequest("SyntheticOld123!",
                "SyntheticNew456!").toString()).doesNotContain("SyntheticOld123!", "SyntheticNew456!");
    }
}
