package com.idtc.backend.development.dto;

import com.idtc.backend.development.model.MoodleConnection;
import java.time.Instant;

public record MoodleConnectionResponse(
    MoodleConnectionStatus status,
    String baseUrl,
    Long courseId,
    String courseName,
    Instant lastImportedAt,
    String configuredBy,
    boolean manualImportsAllowed,
    Long maxBackupBytes
) {
    public static MoodleConnectionResponse disconnected() {
        return disconnected(null);
    }

    public static MoodleConnectionResponse disconnected(Long maxBackupBytes) {
        return new MoodleConnectionResponse(
            MoodleConnectionStatus.DISCONNECTED,
            null,
            null,
            null,
            null,
            null,
            false,
            maxBackupBytes
        );
    }

    public static MoodleConnectionResponse fromConnection(
        MoodleConnection connection,
        boolean manualImportsAllowed,
        long maxBackupBytes
    ) {
        return new MoodleConnectionResponse(
            MoodleConnectionStatus.CONNECTED,
            connection.getBaseUrl(),
            connection.getCourseId(),
            connection.getCourseName(),
            connection.getLastImportedAt(),
            connection.getConfiguredBy(),
            manualImportsAllowed,
            maxBackupBytes
        );
    }
}
