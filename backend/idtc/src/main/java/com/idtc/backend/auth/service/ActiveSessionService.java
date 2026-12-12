package com.idtc.backend.auth.service;

import com.idtc.backend.auth.repository.RefreshTokenRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class ActiveSessionService {

    private final RefreshTokenRepository refreshTokenRepository;

    public ActiveSessionService(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    public boolean hasActiveSession(String sessionId, String userEmail) {
        if (sessionId == null || sessionId.isBlank() || userEmail == null || userEmail.isBlank()) {
            return false;
        }
        return refreshTokenRepository.existsBySessionIdAndUser_EmailAndExpirationDateAfter(
            sessionId,
            userEmail,
            Instant.now()
        );
    }
}
