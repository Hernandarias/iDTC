package com.idtc.backend.development.dto;

import java.util.List;

public record DashboardStudentResponse(
    String id,
    String name,
    String email,
    String groupName,
    Integer deliveredActivities,
    Integer pendingActivities,
    Double averageGrade,
    DashboardStudentActivityResponse lastActivity,
    List<DashboardStudentWeeklyActivityResponse> weeklyActivity,
    String teacherObservations,
    List<DashboardStudentEvaluationResponse> activities
) {}
