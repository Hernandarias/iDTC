package com.idtc.backend.development.dto;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreatePlanningRevisionRequest(
    String expectedRevisionId,
    @NotBlank @Size(max = 2000) String rationale,
    @NotNull Long formVersionId,
    @NotNull SemanticResourceSubmission root
) {}
