package com.idtc.backend.development.dto;

public record DashboardStudentParticipationResponse(
    String studentName,
    int interventions,
    Double sharePercentage
) {}
