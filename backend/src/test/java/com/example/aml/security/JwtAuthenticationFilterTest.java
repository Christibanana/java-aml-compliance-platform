package com.example.aml.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void activeUserIsAuthenticated() throws Exception {
        UserDetails details = User.withUsername("synthetic_user").password("unused")
                .authorities("CUSTOMER_READ").build();
        assertAuthentication(details, true);
    }

    @Test
    void lockedUserWithExistingTokenRemainsAnonymous() throws Exception {
        UserDetails details = User.withUsername("synthetic_user").password("unused")
                .authorities("CUSTOMER_READ").accountLocked(true).build();
        assertAuthentication(details, false);
    }

    @Test
    void disabledUserWithExistingTokenRemainsAnonymous() throws Exception {
        UserDetails details = User.withUsername("synthetic_user").password("unused")
                .authorities("CUSTOMER_READ").disabled(true).build();
        assertAuthentication(details, false);
    }

    @Test
    void expiredUserWithExistingTokenRemainsAnonymous() throws Exception {
        UserDetails details = User.withUsername("synthetic_user").password("unused")
                .authorities("CUSTOMER_READ").accountExpired(true).build();
        assertAuthentication(details, false);
    }

    @Test
    void expiredCredentialsWithExistingTokenRemainAnonymous() throws Exception {
        UserDetails details = User.withUsername("synthetic_user").password("unused")
                .authorities("CUSTOMER_READ").credentialsExpired(true).build();
        assertAuthentication(details, false);
    }

    private void assertAuthentication(UserDetails details, boolean expected) throws Exception {
        JwtService jwt = mock(JwtService.class);
        PlatformUserDetailsService users = mock(PlatformUserDetailsService.class);
        when(jwt.subject("synthetic-token")).thenReturn("synthetic_user");
        when(jwt.validFor("synthetic-token", "unused")).thenReturn(true);
        when(users.loadUserByUsername("synthetic_user")).thenReturn(details);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/customers");
        request.addHeader("Authorization", "Bearer synthetic-token");
        new JwtAuthenticationFilter(jwt, users).doFilter(request, new MockHttpServletResponse(),
                (servletRequest, servletResponse) -> {
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    if (expected) {
                        assertThat(authentication).isNotNull();
                        assertThat(authentication.getPrincipal()).isEqualTo(details);
                    } else {
                        assertThat(authentication).isNull();
                    }
                });
    }
}
