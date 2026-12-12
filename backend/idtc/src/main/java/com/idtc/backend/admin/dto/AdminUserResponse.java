package com.idtc.backend.admin.dto;

import com.idtc.backend.auth.entity.UserStatus;
import java.time.Instant;

public record AdminUserResponse(
    Long id,
    String email,
    String document,
    String firstName,
    String lastName,
    String institution,
    UserStatus status,
    String preferredLocale,
    boolean mustChangePassword,
    String role,
    Instant createdAt,
    Instant updatedAt,
    Instant lastLoginAt
) {}
