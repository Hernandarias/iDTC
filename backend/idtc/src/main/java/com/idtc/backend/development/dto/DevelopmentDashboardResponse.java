package com.idtc.backend.development.dto;

import java.time.Instant;
import java.util.List;

public record DevelopmentDashboardResponse(
    DashboardAvailability availability,
    Instant updatedAt,
    DashboardGeneralIndicatorsResponse general,
    List<DashboardModuleIndicatorsResponse> modules,
    List<DashboardFindingResponse> findings,
    List<DashboardStudentResponse> students,
    List<DashboardActivitySummaryResponse> activitySummaries,
    List<DashboardActivityQuestionsResponse> activityQuestions,
    DashboardEngagementResponse engagement,
    MoodleConnectionResponse moodle
) {
    public DevelopmentDashboardResponse {
        if (findings == null) {
            findings = List.of();
        } else {
            findings = List.copyOf(findings);
        }
        if (activitySummaries == null) {
            activitySummaries = List.of();
        } else {
            activitySummaries = List.copyOf(activitySummaries);
        }
        if (activityQuestions == null) {
            activityQuestions = List.of();
        } else {
            activityQuestions = List.copyOf(activityQuestions);
        }
        if (engagement == null) {
            engagement = DashboardEngagementResponse.empty();
        }
    }
}
