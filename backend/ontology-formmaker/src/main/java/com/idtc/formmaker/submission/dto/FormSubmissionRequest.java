package com.idtc.formmaker.submission.dto;

import jakarta.validation.constraints.NotNull;

public record FormSubmissionRequest(@NotNull Long formVersionId, @NotNull SemanticResourceSubmission root) {}
