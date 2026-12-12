package com.idtc.backend.development.dto;

import java.time.Instant;

public record DashboardStudentEventResponse(
    String event,
    String activity,
    String context,
    String component,
    Instant occurredAt,
    boolean active,
    boolean participation,
    boolean social,
    String sourceFile,
    int sourceRow
) {}
