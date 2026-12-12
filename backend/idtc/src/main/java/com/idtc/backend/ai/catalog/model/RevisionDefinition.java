package com.idtc.backend.ai.catalog.model;

import java.util.Locale;

public record RevisionDefinition(
    String checksumSha256,
    String originalFileName,
    String detectedMimeType,
    long sizeBytes
) {
    public RevisionDefinition {
        checksumSha256 = requireText(checksumSha256, "checksumSha256").toLowerCase(Locale.ROOT);
        originalFileName = requireText(originalFileName, "originalFileName");
        detectedMimeType = requireText(detectedMimeType, "detectedMimeType");
        if (!checksumSha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("checksumSha256 debe ser un SHA-256 hexadecimal");
        }
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes no puede ser negativo");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return value.trim();
    }
}
