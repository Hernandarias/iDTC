package com.idtc.backend.development.dto;

import java.time.Instant;

public record DashboardPendingEvaluationResponse(
    String studentId,
    String studentName,
    String activity,
    Instant submittedAt
) {}
