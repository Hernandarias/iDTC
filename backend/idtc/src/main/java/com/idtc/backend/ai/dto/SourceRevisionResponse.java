package com.idtc.backend.ai.dto;

import com.idtc.backend.ai.catalog.model.IngestionJob;
import com.idtc.backend.ai.catalog.model.IngestionJobStatus;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.catalog.model.SourceRevisionStatus;
import java.time.Instant;

public record SourceRevisionResponse(
    String id,
    int revisionNumber,
    String originalFileName,
    String detectedMimeType,
    long sizeBytes,
    SourceRevisionStatus status,
    String sanitizedError,
    String embeddingModel,
    Integer embeddingDimensions,
    boolean active,
    Instant createdAt,
    Instant updatedAt,
    Instant activatedAt,
    IngestionJobStatus ingestionStatus,
    int ingestionAttempts,
    Instant nextAttemptAt
) {
    public static SourceRevisionResponse from(SourceRevision revision, IngestionJob job) {
        IngestionJobStatus ingestionStatus = null;
        int attempts = 0;
        Instant nextAttempt = null;
        if (job != null) {
            ingestionStatus = job.status();
            attempts = job.attemptCount();
            nextAttempt = job.nextAttemptAt();
        }
        return new SourceRevisionResponse(
            revision.id(),
            revision.revisionNumber(),
            revision.originalFileName(),
            revision.detectedMimeType(),
            revision.sizeBytes(),
            revision.status(),
            revision.sanitizedError(),
            revision.embeddingModel(),
            revision.embeddingDimensions(),
            revision.active(),
            revision.createdAt(),
            revision.updatedAt(),
            revision.activatedAt(),
            ingestionStatus,
            attempts,
            nextAttempt
        );
    }
}
