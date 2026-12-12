package com.idtc.backend.development.dto;

public record DashboardStudentQuestionResponse(
    String label,
    Double score,
    Double maximum,
    Double percentage
) {}
