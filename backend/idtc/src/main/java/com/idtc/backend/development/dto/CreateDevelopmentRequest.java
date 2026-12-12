package com.idtc.backend.development.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateDevelopmentRequest(
    @NotBlank @Size(max = 200) String name,
    @NotBlank String planningId,
    String revisionId
) {}
