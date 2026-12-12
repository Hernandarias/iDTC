package com.idtc.backend.planning.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RevisionNameRequest(@NotBlank @Size(max = 160) String name) {}
