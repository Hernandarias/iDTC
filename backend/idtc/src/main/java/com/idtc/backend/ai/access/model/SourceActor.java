package com.idtc.backend.ai.access.model;

public record SourceActor(long userId, String email, String institutionKey, SourceActorRole role) {
    public SourceActor {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId debe ser positivo");
        }
        email = requireText(email, "email");
        institutionKey = requireText(institutionKey, "institutionKey");
        if (role == null) {
            throw new IllegalArgumentException("role es obligatorio");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return value.trim();
    }
}
