package com.idtc.backend.development.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record LogbookEntryRequest(@NotBlank @Size(max = 4000) String description, @NotNull Instant date) {}
