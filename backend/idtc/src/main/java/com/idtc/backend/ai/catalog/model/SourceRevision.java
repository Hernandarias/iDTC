package com.idtc.backend.ai.catalog.model;

import java.time.Instant;

public record SourceRevision(
    String id,
    String sourceId,
    int revisionNumber,
    String checksumSha256,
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
    Instant activatedAt
) {}
