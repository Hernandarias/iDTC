package com.idtc.backend.development.dto;

public record DashboardGeneralIndicatorsResponse(
    Integer studentCount,
    Integer plannedStudentCount,
    Integer activityCount,
    Integer evaluationCount,
    Double averageGrade,
    Integer studentsWithoutSubmissions,
    Integer lowPerformanceStudents,
    Integer openAlertCount
) {}
