package com.idtc.backend.ai.model;

import java.util.Map;

public record SemanticDocument(String id, String content, Map<String, Object> metadata) {
    public SemanticDocument {
        if (metadata == null) {
            metadata = Map.of();
        } else {
            metadata = Map.copyOf(metadata);
        }
    }
}
