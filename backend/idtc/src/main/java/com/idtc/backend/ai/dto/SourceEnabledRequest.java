package com.idtc.backend.ai.dto;

import jakarta.validation.constraints.PositiveOrZero;

public record SourceEnabledRequest(boolean enabled, @PositiveOrZero long expectedVersion) {}
