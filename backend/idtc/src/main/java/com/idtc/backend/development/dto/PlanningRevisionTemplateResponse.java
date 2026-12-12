package com.idtc.backend.development.dto;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;

public record PlanningRevisionTemplateResponse(
    String expectedRevisionId,
    Long formVersionId,
    SemanticResourceSubmission root
) {}
