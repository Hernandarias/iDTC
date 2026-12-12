package com.idtc.backend.development.repository;

import com.idtc.backend.development.model.MoodleConnection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MoodleConnectionRepository extends JpaRepository<MoodleConnection, Long> {
    Optional<MoodleConnection> findByDevelopmentIdAndOwnerEmailIgnoreCase(
        String developmentId,
        String ownerEmail
    );

    boolean existsByBaseUrlIgnoreCaseAndDevelopmentIdNot(String baseUrl, String developmentId);

    List<MoodleConnection> findByCourseIdAndDevelopmentIdNot(Long courseId, String developmentId);
}
