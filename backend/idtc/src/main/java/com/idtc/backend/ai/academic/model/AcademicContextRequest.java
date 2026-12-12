package com.idtc.backend.ai.academic.model;

public record AcademicContextRequest(
    AcademicContextType type,
    String programId,
    String planningId,
    String revisionId,
    String developmentId,
    String language
) {
    public AcademicContextRequest {
        if (type == null) {
            throw new IllegalArgumentException("type es obligatorio");
        }
        programId = clean(programId);
        planningId = clean(planningId);
        revisionId = clean(revisionId);
        developmentId = clean(developmentId);
        language = clean(language);
        if (language == null) {
            language = "es";
        }
        switch (type) {
            case PROGRAM -> requireOnly(programId, planningId, revisionId, developmentId, "programId");
            case PLANNING -> requireOnly(planningId, programId, revisionId, developmentId, "planningId");
            case PLANNING_REVISION -> {
                if (planningId == null || revisionId == null || programId != null || developmentId != null) {
                    throw invalidSelection();
                }
            }
            case DEVELOPMENT -> requireOnly(
                developmentId,
                programId,
                planningId,
                revisionId,
                "developmentId"
            );
        }
    }

    public static AcademicContextRequest program(String programId, String language) {
        return new AcademicContextRequest(AcademicContextType.PROGRAM, programId, null, null, null, language);
    }

    public static AcademicContextRequest planning(String planningId, String language) {
        return new AcademicContextRequest(
            AcademicContextType.PLANNING,
            null,
            planningId,
            null,
            null,
            language
        );
    }

    public static AcademicContextRequest revision(String planningId, String revisionId, String language) {
        return new AcademicContextRequest(
            AcademicContextType.PLANNING_REVISION,
            null,
            planningId,
            revisionId,
            null,
            language
        );
    }

    public static AcademicContextRequest development(String developmentId, String language) {
        return new AcademicContextRequest(
            AcademicContextType.DEVELOPMENT,
            null,
            null,
            null,
            developmentId,
            language
        );
    }

    private static void requireOnly(
        String required,
        String firstForbidden,
        String secondForbidden,
        String thirdForbidden,
        String field
    ) {
        if (required == null || firstForbidden != null || secondForbidden != null || thirdForbidden != null) {
            throw new IllegalArgumentException(field + " no define una seleccion academica valida");
        }
    }

    private static IllegalArgumentException invalidSelection() {
        return new IllegalArgumentException("La seleccion de revision no es valida");
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
