package com.idtc.backend.development.dto;

import java.time.LocalDate;
import java.util.Map;

public record DashboardWeeklyEventCountResponse(
    LocalDate weekStart,
    String eventType,
    int count,
    Map<String, Integer> activities
) {}
