package com.idtc.backend.planning.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.shared.model.PublicationStatus;
import java.time.Instant;
import java.util.List;

public record PlanningSummaryResponse(
    String id,
    String name,
    Integer year,
    String period,
    PublicationStatus status,
    AcademicAccessRole accessRole,
    String programId,
    String programName,
    AcademicAccessRole programAccessRole,
    List<DevelopmentItem> developments,
    Instant updatedAt
) {
    public record DevelopmentItem(
        String id,
        String name,
        DevelopmentStatus status,
        AcademicAccessRole accessRole,
        String currentRevisionId,
        Integer currentRevisionNumber,
        String currentRevisionName,
        Instant createdAt,
        Instant updatedAt
    ) {}
}
