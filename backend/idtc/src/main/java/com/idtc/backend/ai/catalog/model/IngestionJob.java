package com.idtc.backend.ai.catalog.model;

import java.time.Instant;

public record IngestionJob(
    String id,
    String revisionId,
    IngestionJobStatus status,
    int attemptCount,
    Instant nextAttemptAt,
    Instant leaseExpiresAt,
    String claimToken,
    Instant startedAt,
    Instant finishedAt,
    String sanitizedError,
    Instant createdAt,
    Instant updatedAt
) {}
