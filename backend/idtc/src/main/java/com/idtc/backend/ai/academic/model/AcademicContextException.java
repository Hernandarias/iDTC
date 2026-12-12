package com.idtc.backend.ai.academic.model;

public final class AcademicContextException extends RuntimeException {

    private final Reason reason;

    public AcademicContextException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        INVALID_ID,
        NOT_FOUND,
        CONTEXT_MISMATCH,
    }
}
