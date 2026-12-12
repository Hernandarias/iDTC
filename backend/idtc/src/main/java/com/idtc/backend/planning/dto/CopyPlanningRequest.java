package com.idtc.backend.planning.dto;

import jakarta.validation.constraints.Size;

public record CopyPlanningRequest(@Size(max = 200) String name, String revisionId) {}
