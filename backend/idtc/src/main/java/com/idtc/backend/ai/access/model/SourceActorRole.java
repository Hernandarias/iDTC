package com.idtc.backend.ai.access.model;

import java.util.Locale;

public enum SourceActorRole {
    ADMIN,
    TEACHER,
    STUDENT,
    UNKNOWN;

    public static SourceActorRole from(String roleName) {
        if (roleName == null || roleName.isBlank()) {
            return UNKNOWN;
        }
        try {
            return valueOf(roleName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return UNKNOWN;
        }
    }
}
