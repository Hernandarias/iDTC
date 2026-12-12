package com.idtc.backend.planning.dto;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreatePlanningRequest(
    @NotBlank String programId,
    @NotNull Long formVersionId,
    @NotNull SemanticResourceSubmission root
) {}
