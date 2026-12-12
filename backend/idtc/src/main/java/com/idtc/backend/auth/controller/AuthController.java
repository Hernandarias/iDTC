package com.idtc.backend.auth.controller;

import com.idtc.backend.auth.dto.AuthenticationResponse;
import com.idtc.backend.auth.dto.LoginRequest;
import com.idtc.backend.auth.dto.ValidateTokenRequest;
import com.idtc.backend.auth.service.AuthService;
import com.idtc.backend.shared.api.ApiException;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("auth")
public class AuthController {

    private static final String REFRESH_COOKIE = "idtc_refresh_token";

    private final AuthService authService;
    private final long refreshExpiration;
    private final boolean secureCookie;

    public AuthController(
        AuthService authService,
        @Value("${jwt.refresh-expiration}") long refreshExpiration,
        @Value("${app.security.cookie-secure:false}") boolean secureCookie
    ) {
        this.authService = authService;
        this.refreshExpiration = refreshExpiration;
        this.secureCookie = secureCookie;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthenticationResponse> login(
        @Valid @RequestBody LoginRequest loginRequest,
        @CookieValue(name = REFRESH_COOKIE, required = false) String previousRefreshToken
    ) {
        AuthenticationResponse response = authService.authenticate(
            loginRequest.email(),
            loginRequest.password(),
            previousRefreshToken
        );
        return withRefreshCookie(response);
    }

    @PostMapping("/refresh-token")
    public ResponseEntity<AuthenticationResponse> refreshToken(
        @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken
    ) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Refresh token is missing");
        }
        return ResponseEntity.ok(authService.refreshToken(refreshToken));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
        @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken
    ) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString())
            .build();
    }

    @PostMapping("/validate-token")
    public ResponseEntity<Boolean> validateToken(@RequestBody ValidateTokenRequest request) {
        return ResponseEntity.ok(authService.validateToken(request.token()));
    }

    private ResponseEntity<AuthenticationResponse> withRefreshCookie(AuthenticationResponse response) {
        return ResponseEntity.ok()
            .header(
                HttpHeaders.SET_COOKIE,
                refreshCookie(response.refreshToken(), Duration.ofMillis(refreshExpiration)).toString()
            )
            .body(response);
    }

    private ResponseCookie refreshCookie(String token, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, token)
            .httpOnly(true)
            .secure(secureCookie)
            .sameSite("Lax")
            .path("/api/v1/auth")
            .maxAge(maxAge)
            .build();
    }
}
