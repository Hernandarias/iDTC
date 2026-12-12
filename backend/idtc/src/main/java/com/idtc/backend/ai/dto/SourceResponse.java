package com.idtc.backend.ai.dto;

import com.idtc.backend.ai.catalog.model.ControlledSource;
import com.idtc.backend.ai.catalog.model.SourceOriginType;
import java.time.Instant;

public record SourceResponse(
    String id,
    String name,
    String description,
    String category,
    SourceOriginType originType,
    boolean enabled,
    Instant createdAt,
    Instant updatedAt,
    long version,
    SourceRevisionResponse latestRevision,
    SourceAccess access
) {
    public static SourceResponse from(
        ControlledSource source,
        SourceRevisionResponse latestRevision,
        SourceAccess access
    ) {
        return new SourceResponse(
            source.id(),
            source.name(),
            source.description(),
            source.category(),
            source.originType(),
            source.enabled(),
            source.createdAt(),
            source.updatedAt(),
            source.version(),
            latestRevision,
            access
        );
    }
}
