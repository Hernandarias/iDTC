package com.idtc.backend.planning.dto;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;

public record PlanningTemplateResponse(
    String programId,
    Long formVersionId,
    SemanticResourceSubmission root
) {}
