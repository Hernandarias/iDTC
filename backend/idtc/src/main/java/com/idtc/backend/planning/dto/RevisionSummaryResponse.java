package com.idtc.backend.planning.dto;

import java.time.Instant;

public record RevisionSummaryResponse(
    String id,
    int number,
    String name,
    String parentRevisionId,
    String originDevelopmentId,
    String originDevelopmentName,
    String rationale,
    Instant createdAt,
    String createdBy,
    Long formVersionId
) {}
