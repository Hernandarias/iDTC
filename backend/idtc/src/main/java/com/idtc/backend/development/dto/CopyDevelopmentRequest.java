package com.idtc.backend.development.dto;

import jakarta.validation.constraints.Size;

public record CopyDevelopmentRequest(@Size(max = 200) String name) {}
