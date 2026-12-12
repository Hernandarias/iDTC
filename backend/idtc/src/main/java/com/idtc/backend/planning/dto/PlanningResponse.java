package com.idtc.backend.planning.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import java.time.Instant;
import java.util.List;

public record PlanningResponse(
    String id,
    String name,
    Integer year,
    String period,
    PublicationStatus status,
    String ownerEmail,
    AcademicAccessRole accessRole,
    Long contentVersion,
    String programId,
    String programName,
    AcademicAccessRole programAccessRole,
    Instant createdAt,
    Instant updatedAt,
    Instant publishedAt,
    RevisionSummaryResponse selectedRevision,
    List<RevisionSummaryResponse> revisions,
    List<PlanningSummaryResponse.DevelopmentItem> developments,
    Long planningFormVersionId,
    SemanticResourceSubmission planningRoot,
    Long revisionFormVersionId,
    SemanticResourceSubmission revisionRoot
) {}
