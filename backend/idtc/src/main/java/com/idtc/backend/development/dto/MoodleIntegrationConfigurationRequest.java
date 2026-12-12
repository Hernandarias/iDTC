package com.idtc.backend.development.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MoodleIntegrationConfigurationRequest(
    @NotBlank @Size(max = 1000) String baseUrl,
    @NotBlank @Size(max = 500) String courseName,
    boolean confirmReuse
) {}
