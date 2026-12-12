package com.idtc.backend.development.dto;

import java.time.LocalDate;

public record DashboardWeeklyEngagementResponse(
    LocalDate weekStart,
    int attendanceStudents,
    Double attendancePercentage,
    int activeStudents,
    Double activePercentage,
    int participationActions,
    int teachingActions,
    int announcements
) {}
