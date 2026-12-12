package com.idtc.backend.development.dto;

import java.time.Instant;
import java.util.List;

public record DashboardStudentEvaluationResponse(
    String activityId,
    String activityName,
    String activityType,
    String status,
    boolean deliveryKnown,
    boolean delivered,
    boolean overdue,
    Double grade,
    Double maximumGrade,
    Double gradePercentage,
    Instant occurredAt,
    Instant opensAt,
    Instant dueAt,
    Boolean visible,
    Boolean restricted,
    Instant gradedAt,
    List<DashboardStudentQuestionResponse> questions
) {}
