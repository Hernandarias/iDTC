package com.idtc.backend.auth.service;

import com.idtc.backend.auth.dto.AuthenticationResponse;
import com.idtc.backend.auth.dto.UserResponseDTO;
import com.idtc.backend.auth.entity.RefreshToken;
import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.auth.repository.RefreshTokenRepository;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.util.SecurityContextUtil;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserDetailsServiceImpl userDetailsService;
    private final PasswordEncoder passwordEncoder;
    private final ActiveSessionService activeSessionService;
    private final ApplicationEventPublisher events;

    public AuthService(
        UserRepository userRepository,
        JwtService jwtService,
        AuthenticationManager authenticationManager,
        RefreshTokenRepository refreshTokenRepository,
        UserDetailsServiceImpl userDetailsService,
        PasswordEncoder passwordEncoder,
        ActiveSessionService activeSessionService,
        ApplicationEventPublisher events
    ) {
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
        this.refreshTokenRepository = refreshTokenRepository;
        this.userDetailsService = userDetailsService;
        this.passwordEncoder = passwordEncoder;
        this.activeSessionService = activeSessionService;
        this.events = events;
    }

    @Transactional
    public AuthenticationResponse authenticate(String email, String password, String previousRefreshToken) {
        String normalizedEmail = "";
        if (email != null) {
            normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        }
        authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(normalizedEmail, password)
        );

        User user = findUser(normalizedEmail);
        revokeSession(previousRefreshToken);
        AuthenticationResponse response = createSession(user, UUID.randomUUID().toString());
        userRepository.recordLogin(user.getId(), Instant.now());
        return response;
    }

    @Transactional
    public AuthenticationResponse refreshToken(String refreshToken) {
        RefreshToken storedToken = refreshTokenRepository
            .findByToken(refreshToken)
            .orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Refresh token not found")
            );

        if (storedToken.getExpirationDate().isBefore(Instant.now()) || !hasMatchingRefreshJwt(storedToken)) {
            refreshTokenRepository.delete(storedToken);
            events.publishEvent(new SessionInvalidatedEvent(storedToken.getSessionId()));
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Refresh token is invalid");
        }

        User user = storedToken.getUser();
        if (user.getStatus() != UserStatus.ACTIVE) {
            refreshTokenRepository.delete(storedToken);
            events.publishEvent(new SessionInvalidatedEvent(storedToken.getSessionId()));
            throw new ApiException(HttpStatus.FORBIDDEN, "AUTH_USER_INACTIVE", "The user is inactive");
        }

        UserDetails userDetails = userDetailsService.loadUserByUsername(user.getEmail());
        return new AuthenticationResponse(
            jwtService.generateToken(userDetails, storedToken.getSessionId()),
            storedToken.getToken(),
            jwtService.getJwtExpiration(),
            user.isMustChangePassword(),
            storedToken.getSessionId()
        );
    }

    @Transactional
    public void logout(String refreshToken) {
        revokeSession(refreshToken);
    }

    @Transactional(readOnly = true)
    public UserResponseDTO getAuthenticatedUser() {
        String userEmail = SecurityContextUtil.getCurrentUserEmail();
        if (userEmail == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "No authenticated user found");
        }

        User user = findUser(userEmail);
        return new UserResponseDTO(
            user.getId(),
            user.getEmail(),
            user.getDocument(),
            user.getFirstName(),
            user.getLastName(),
            user.getInstitution(),
            user.getStatus().name(),
            user.getPreferredLocale(),
            user.isMustChangePassword(),
            user.getRole().getName()
        );
    }

    @Transactional
    public void changePassword(String currentPassword, String newPassword) {
        String userEmail = SecurityContextUtil.getCurrentUserEmail();
        if (userEmail == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "No authenticated user found");
        }

        User user = findUser(userEmail);
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AUTH_INVALID_CURRENT_PASSWORD",
                "Current password is incorrect"
            );
        }
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "PASSWORD_UNCHANGED",
                "The new password must be different"
            );
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        userRepository.save(user);
        refreshTokenRepository
            .findByUser_Id(user.getId())
            .ifPresent(stored -> events.publishEvent(new SessionInvalidatedEvent(stored.getSessionId())));
        refreshTokenRepository.deleteByUser_Id(user.getId());
    }

    public boolean validateToken(String token) {
        try {
            String username = jwtService.extractUsername(token);
            String sessionId = jwtService.extractSessionId(token);
            UserDetails userDetails = userDetailsService.loadUserByUsername(username);
            return (
                userDetails.isEnabled() &&
                sessionId != null &&
                jwtService.isTokenValid(token, userDetails) &&
                activeSessionService.hasActiveSession(sessionId, username)
            );
        } catch (Exception ignored) {
            return false;
        }
    }

    private AuthenticationResponse createSession(User user, String sessionId) {
        UserDetails userDetails = userDetailsService.loadUserByUsername(user.getEmail());
        String jwtToken = jwtService.generateToken(userDetails, sessionId);
        String refreshToken = jwtService.generateRefreshToken(userDetails, sessionId);

        RefreshToken storedToken = refreshTokenRepository
            .findByUser_Id(user.getId())
            .orElseGet(RefreshToken::new);
        if (storedToken.getSessionId() != null) {
            events.publishEvent(new SessionInvalidatedEvent(storedToken.getSessionId()));
        }
        storedToken.setToken(refreshToken);
        storedToken.setUser(user);
        storedToken.setSessionId(sessionId);
        storedToken.setExpirationDate(Instant.now().plusMillis(jwtService.getRefreshExpiration()));
        refreshTokenRepository.save(storedToken);

        return new AuthenticationResponse(
            jwtToken,
            refreshToken,
            jwtService.getJwtExpiration(),
            user.isMustChangePassword(),
            sessionId
        );
    }

    private void revokeSession(String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokenRepository.findByToken(refreshToken).ifPresent(stored -> {
                refreshTokenRepository.delete(stored);
                events.publishEvent(new SessionInvalidatedEvent(stored.getSessionId()));
            });
        }
    }

    private boolean hasMatchingRefreshJwt(RefreshToken storedToken) {
        try {
            return (
                storedToken.getUser().getEmail().equals(jwtService.extractUsername(storedToken.getToken())) &&
                storedToken.getSessionId().equals(jwtService.extractSessionId(storedToken.getToken()))
            );
        } catch (Exception ignored) {
            return false;
        }
    }

    private User findUser(String email) {
        return userRepository
            .findByEmail(email)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }
}
