package com.idtc.backend.development.dto;

public record DashboardActivityInsightResponse(
    String activityName,
    int count,
    int total,
    Double percentage
) {}
