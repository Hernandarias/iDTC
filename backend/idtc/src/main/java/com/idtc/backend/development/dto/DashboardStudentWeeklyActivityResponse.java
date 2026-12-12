package com.idtc.backend.development.dto;

import java.time.LocalDate;

public record DashboardStudentWeeklyActivityResponse(
    LocalDate weekStart,
    int activityCount,
    int participationCount,
    int socialCount
) {}
