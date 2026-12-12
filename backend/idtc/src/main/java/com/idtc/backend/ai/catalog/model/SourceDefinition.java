package com.idtc.backend.ai.catalog.model;

import java.util.UUID;

public record SourceDefinition(
    String name,
    String description,
    String category,
    SourceOriginType originType,
    long createdByUserId,
    String programId
) {
    public SourceDefinition(
        String name,
        String description,
        String category,
        SourceOriginType originType,
        long createdByUserId
    ) {
        this(name, description, category, originType, createdByUserId, null);
    }

    public SourceDefinition {
        name = requireText(name, "name");
        category = requireText(category, "category");
        originType = requireValue(originType, "originType");
        description = normalizeOptional(description);
        programId = normalizeOptional(programId);
        if (programId != null) {
            try {
                programId = UUID.fromString(programId).toString();
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("programId debe ser un UUID valido", exception);
            }
        }
        if (createdByUserId <= 0) {
            throw new IllegalArgumentException("createdByUserId debe ser positivo");
        }
    }

    private static String requireText(String value, String field) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return normalized;
    }

    private static <T> T requireValue(T value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return value;
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
