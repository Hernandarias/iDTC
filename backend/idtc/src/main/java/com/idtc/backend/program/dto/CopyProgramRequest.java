package com.idtc.backend.program.dto;

import jakarta.validation.constraints.Size;

public record CopyProgramRequest(@Size(max = 200) String name) {}
