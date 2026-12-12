package com.idtc.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.idtc.backend.auth.dto.AuthenticationResponse;
import com.idtc.backend.auth.repository.RefreshTokenRepository;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.auth.service.AuthService;
import com.idtc.backend.support.IdtcIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@IdtcIntegrationTest
class AuthSessionSecurityIntegrationTests {

    private static final String TEACHER_EMAIL = "docente@idtc.edu.uy";
    private static final String TEACHER_PASSWORD = "D0cent3!";

    @Autowired
    private AuthService authService;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @BeforeEach
    void prepareSessionTests(@Autowired UserRepository users, @Autowired PasswordEncoder encoder) {
        var teacher = users.findByEmail(TEACHER_EMAIL).orElseThrow();
        teacher.setPassword(encoder.encode(TEACHER_PASSWORD));
        users.save(teacher);
        refreshTokenRepository.deleteAll();
    }

    @Test
    void loginRefreshAndInvalidCredentialsFollowSessionRules() {
        AuthenticationResponse session = authService.authenticate(TEACHER_EMAIL, TEACHER_PASSWORD, null);
        assertThat(authService.validateToken(session.jwtToken())).isTrue();

        AuthenticationResponse refreshed = authService.refreshToken(session.refreshToken());
        assertThat(refreshed.sessionId()).isEqualTo(session.sessionId());
        assertThat(authService.validateToken(refreshed.jwtToken())).isTrue();

        assertThatThrownBy(() ->
            authService.authenticate(TEACHER_EMAIL, "clave-incorrecta", null)
        ).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void logoutImmediatelyInvalidatesAccessToken() {
        AuthenticationResponse session = authService.authenticate(TEACHER_EMAIL, TEACHER_PASSWORD, null);

        authService.logout(session.refreshToken());

        assertThat(authService.validateToken(session.jwtToken())).isFalse();
    }

    @Test
    void healthEndpointIsAccessibleWithoutAuthentication() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .apply(SecurityMockMvcConfigurers.springSecurity())
            .build();
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
