package com.idtc.backend.program.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import java.time.Instant;

public record ProgramResponse(
    String id,
    String name,
    PublicationStatus status,
    String ownerEmail,
    AcademicAccessRole accessRole,
    Long contentVersion,
    Instant createdAt,
    Instant updatedAt,
    Instant publishedAt,
    Long formVersionId,
    SemanticResourceSubmission root
) {}
