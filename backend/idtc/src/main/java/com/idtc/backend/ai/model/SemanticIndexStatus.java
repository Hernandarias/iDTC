package com.idtc.backend.ai.model;

public record SemanticIndexStatus(boolean reachable, String extensionVersion) {
    public static SemanticIndexStatus unavailable() {
        return new SemanticIndexStatus(false, null);
    }
}
