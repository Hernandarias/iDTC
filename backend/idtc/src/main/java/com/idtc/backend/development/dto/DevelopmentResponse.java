package com.idtc.backend.development.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.planning.dto.RevisionSummaryResponse;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import java.time.Instant;
import java.util.List;

public record DevelopmentResponse(
    String id,
    String name,
    DevelopmentStatus status,
    String ownerEmail,
    AcademicAccessRole accessRole,
    String planningId,
    String planningName,
    String planningStatus,
    AcademicAccessRole planningAccessRole,
    String programId,
    String programName,
    AcademicAccessRole programAccessRole,
    RevisionSummaryResponse initialRevision,
    RevisionSummaryResponse currentRevision,
    List<RevisionSummaryResponse> revisionHistory,
    List<LogbookEntryResponse> logbook,
    Long formVersionId,
    SemanticResourceSubmission root,
    Instant createdAt,
    Instant updatedAt,
    Instant activatedAt
) {}
