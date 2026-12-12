package com.idtc.backend.development.dto;

import java.time.Instant;

public record DashboardStudentActivityResponse(String label, Instant occurredAt) {}
