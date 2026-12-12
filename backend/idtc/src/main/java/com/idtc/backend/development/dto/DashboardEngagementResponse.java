package com.idtc.backend.development.dto;

import java.util.List;

public record DashboardEngagementResponse(
    boolean participationImported,
    boolean teachingImported,
    List<DashboardWeeklyEngagementResponse> weekly,
    List<DashboardWeeklyEventCountResponse> weeklyParticipationByType,
    Integer activeStudents,
    Double activeStudentsPercentage,
    Integer decliningStudents,
    List<String> decliningStudentNames,
    Integer inactiveStudents,
    List<String> inactiveStudentNames,
    int inactivityWindowDays,
    Integer irregularAttendanceStudents,
    Integer isolatedStudents,
    Double topParticipationShare,
    List<DashboardStudentParticipationResponse> socialParticipation,
    List<DashboardActivityInsightResponse> resubmissions,
    List<DashboardActivityInsightResponse> consultations,
    Double averageResponseHours,
    Integer pendingEvaluations,
    List<DashboardPendingEvaluationResponse> pendingEvaluationDetails
) {
    public DashboardEngagementResponse {
        if (pendingEvaluationDetails == null) {
            pendingEvaluationDetails = List.of();
        } else {
            pendingEvaluationDetails = List.copyOf(pendingEvaluationDetails);
        }
        if (weekly == null) {
            weekly = List.of();
        } else {
            weekly = List.copyOf(weekly);
        }
        if (weeklyParticipationByType == null) {
            weeklyParticipationByType = List.of();
        } else {
            weeklyParticipationByType = List.copyOf(weeklyParticipationByType);
        }
        if (decliningStudentNames == null) {
            decliningStudentNames = List.of();
        } else {
            decliningStudentNames = List.copyOf(decliningStudentNames);
        }
        if (inactiveStudentNames == null) {
            inactiveStudentNames = List.of();
        } else {
            inactiveStudentNames = List.copyOf(inactiveStudentNames);
        }
        if (socialParticipation == null) {
            socialParticipation = List.of();
        } else {
            socialParticipation = List.copyOf(socialParticipation);
        }
        if (resubmissions == null) {
            resubmissions = List.of();
        } else {
            resubmissions = List.copyOf(resubmissions);
        }
        if (consultations == null) {
            consultations = List.of();
        } else {
            consultations = List.copyOf(consultations);
        }
    }

    public static DashboardEngagementResponse empty() {
        return new DashboardEngagementResponse(
            false,
            false,
            List.of(),
            List.of(),
            null,
            null,
            null,
            List.of(),
            null,
            List.of(),
            7,
            null,
            null,
            null,
            List.of(),
            List.of(),
            List.of(),
            null,
            null,
            List.of()
        );
    }
}
