package com.idtc.backend.development.dto;

public record DashboardFindingResponse(
    String id,
    DashboardFindingType type,
    DashboardFindingScope scope,
    String subjectId,
    String subjectLabel,
    Integer affectedStudents,
    Double measuredValue,
    Double threshold,
    Integer periodDays
) {}
