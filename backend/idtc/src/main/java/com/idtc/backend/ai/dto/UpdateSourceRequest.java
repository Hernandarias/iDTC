package com.idtc.backend.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record UpdateSourceRequest(
    @NotBlank @Size(max = 200) String name,
    String description,
    @NotBlank @Size(max = 80) String category,
    @PositiveOrZero long expectedVersion
) {}
