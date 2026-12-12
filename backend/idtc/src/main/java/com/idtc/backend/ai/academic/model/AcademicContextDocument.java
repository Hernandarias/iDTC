package com.idtc.backend.ai.academic.model;

public record AcademicContextDocument(
    String id,
    AcademicDocumentKind kind,
    String title,
    boolean primary,
    String version,
    String checksum,
    String content
) {
    public AcademicContextDocument {
        id = requireText(id, "id");
        if (kind == null) {
            throw new IllegalArgumentException("kind es obligatorio");
        }
        title = requireText(title, "title");
        version = requireText(version, "version");
        checksum = requireText(checksum, "checksum");
        content = requireText(content, "content");
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return value.trim();
    }
}
