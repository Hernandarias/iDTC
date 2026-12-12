package com.idtc.backend.development.dto;

import java.time.Instant;
import java.util.List;

public record DashboardInterventionSuggestionsResponse(
    DashboardInterventionStatus status,
    boolean partialContext,
    List<DashboardInterventionSuggestionResponse> suggestions,
    Instant generatedAt
) {
    public DashboardInterventionSuggestionsResponse {
        if (suggestions == null) {
            suggestions = List.of();
        } else {
            suggestions = List.copyOf(suggestions);
        }
    }
}
