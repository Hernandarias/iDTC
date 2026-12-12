package com.idtc.backend.ai.catalog.model;

public class SourceCatalogException extends RuntimeException {

    private final Reason reason;

    public SourceCatalogException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }

    public enum Reason {
        NOT_FOUND,
        CONFLICT,
        INVALID_STATE,
    }
}
