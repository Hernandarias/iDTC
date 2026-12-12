package com.idtc.backend.development.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameDevelopmentRequest(@NotBlank @Size(max = 200) String name) {}
