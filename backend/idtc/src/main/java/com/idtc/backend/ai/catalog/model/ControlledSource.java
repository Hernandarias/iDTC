package com.idtc.backend.ai.catalog.model;

import java.time.Instant;

public record ControlledSource(
    String id,
    String name,
    String description,
    String category,
    SourceOriginType originType,
    boolean enabled,
    long createdByUserId,
    Instant createdAt,
    Instant updatedAt,
    long version,
    String programId
) {
    public ControlledSource(
        String id,
        String name,
        String description,
        String category,
        SourceOriginType originType,
        boolean enabled,
        long createdByUserId,
        Instant createdAt,
        Instant updatedAt,
        long version
    ) {
        this(
            id,
            name,
            description,
            category,
            originType,
            enabled,
            createdByUserId,
            createdAt,
            updatedAt,
            version,
            null
        );
    }
}
