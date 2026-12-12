package com.idtc.backend.collaboration.dto;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record VersionedFormSubmissionRequest(
    @NotNull Long expectedContentVersion,
    @NotNull Long formVersionId,
    @NotNull @Valid SemanticResourceSubmission root
) {}
