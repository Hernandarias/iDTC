package com.idtc.backend.ai.dto;

import com.idtc.backend.ai.academic.model.AcademicContextRequest;

public record AssistantAcademicContextRequest(
    String programId,
    String planningId,
    String revisionId,
    String developmentId,
    String locale
) {
    public AcademicContextRequest toDomain() {
        String program = clean(programId);
        String planning = clean(planningId);
        String revision = clean(revisionId);
        String development = clean(developmentId);
        String language = clean(locale);
        if (program != null && planning == null && revision == null && development == null) {
            return AcademicContextRequest.program(program, language);
        }
        if (development != null && program == null && planning == null && revision == null) {
            return AcademicContextRequest.development(development, language);
        }
        if (planning != null && revision != null && program == null && development == null) {
            return AcademicContextRequest.revision(planning, revision, language);
        }
        if (planning != null && revision == null && program == null && development == null) {
            return AcademicContextRequest.planning(planning, language);
        }
        throw new IllegalArgumentException("El contexto academico no define una seleccion valida");
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
