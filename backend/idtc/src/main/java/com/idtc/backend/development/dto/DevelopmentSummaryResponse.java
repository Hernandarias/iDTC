package com.idtc.backend.development.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.development.model.DevelopmentStatus;
import java.time.Instant;

public record DevelopmentSummaryResponse(
    String id,
    String name,
    DevelopmentStatus status,
    AcademicAccessRole accessRole,
    String planningId,
    String planningName,
    AcademicAccessRole planningAccessRole,
    String initialRevisionId,
    Integer initialRevisionNumber,
    String currentRevisionId,
    Integer currentRevisionNumber,
    String currentRevisionName,
    Instant updatedAt
) {}
