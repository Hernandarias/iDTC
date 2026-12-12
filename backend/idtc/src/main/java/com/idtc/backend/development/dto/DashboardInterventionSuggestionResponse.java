package com.idtc.backend.development.dto;

import java.util.List;

public record DashboardInterventionSuggestionResponse(
    String title,
    String situation,
    String recommendedAction,
    String rationale,
    DashboardInterventionPriority priority,
    List<String> evidenceIds
) {}
