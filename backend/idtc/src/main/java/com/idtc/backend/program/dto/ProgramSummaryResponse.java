package com.idtc.backend.program.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.shared.model.PublicationStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record ProgramSummaryResponse(
    String id,
    String name,
    PublicationStatus status,
    AcademicAccessRole accessRole,
    BigDecimal credits,
    String knowledgeArea,
    Instant updatedAt
) {}
