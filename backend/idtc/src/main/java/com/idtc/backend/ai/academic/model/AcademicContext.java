package com.idtc.backend.ai.academic.model;

import java.util.List;

public record AcademicContext(
    AcademicContextType type,
    String programId,
    String planningId,
    String revisionId,
    String developmentId,
    List<AcademicContextDocument> documents,
    String formKey,
    Long formVersionId
) {
    public AcademicContext {
        if (type == null) {
            throw new IllegalArgumentException("type es obligatorio");
        }
        if (documents == null) {
            documents = List.of();
        } else {
            documents = List.copyOf(documents);
        }
        if (documents.isEmpty()) {
            throw new IllegalArgumentException("documents no puede estar vacio");
        }
    }

    public AcademicContext(
        AcademicContextType type,
        String programId,
        String planningId,
        String revisionId,
        String developmentId,
        List<AcademicContextDocument> documents
    ) {
        this(type, programId, planningId, revisionId, developmentId, documents, null, null);
    }
}
