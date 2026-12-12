package com.idtc.backend.development.dto;

public record DashboardQuestionPerformanceResponse(
    String label,
    Double averageScore,
    Double maximumScore,
    Double averagePercentage,
    int gradedResponses,
    String text
) {}
