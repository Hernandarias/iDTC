package com.idtc.backend.development.dto;

import java.util.List;

public record DashboardModuleIndicatorsResponse(
    String id,
    String name,
    Integer plannedActivities,
    Integer plannedEvaluations,
    Double averageGrade,
    Integer pendingSubmissions,
    Integer associatedResources,
    List<String> resourceNames,
    Integer registeredParticipation
) {}
