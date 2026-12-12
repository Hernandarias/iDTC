package com.idtc.backend.auth.repository;

import com.idtc.backend.auth.entity.RefreshToken;
import com.idtc.backend.auth.entity.User;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
    Optional<RefreshToken> findByToken(String token);
    Optional<RefreshToken> findByUser_Id(Long id);
    void deleteByUser(User user);
    void deleteByUser_Id(Long id);
    boolean existsBySessionIdAndUser_EmailAndExpirationDateAfter(
        String sessionId,
        String email,
        Instant instant
    );
}
