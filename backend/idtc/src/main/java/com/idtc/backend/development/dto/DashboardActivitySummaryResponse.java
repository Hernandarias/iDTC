package com.idtc.backend.development.dto;

import java.time.Instant;

public record DashboardActivitySummaryResponse(
    String id,
    String name,
    String type,
    int deliveredStudents,
    int pendingStudents,
    Double averageGrade,
    Double gradeStandardDeviation,
    int gradedStudents,
    int overdueStudents,
    Instant opensAt,
    Instant dueAt,
    Boolean visible,
    Boolean restricted
) {}
