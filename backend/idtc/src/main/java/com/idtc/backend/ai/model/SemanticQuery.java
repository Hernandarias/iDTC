package com.idtc.backend.ai.model;

import java.util.Set;

public record SemanticQuery(
    String text,
    int topK,
    double similarityThreshold,
    Set<String> allowedRevisionIds
) {
    public SemanticQuery {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text es obligatorio");
        }
        if (topK <= 0) {
            throw new IllegalArgumentException("topK debe ser positivo");
        }
        if (similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold debe estar entre 0 y 1");
        }
        if (allowedRevisionIds == null) {
            allowedRevisionIds = Set.of();
        } else {
            allowedRevisionIds = Set.copyOf(allowedRevisionIds);
        }
    }

    public SemanticQuery(String text, int topK, double similarityThreshold) {
        this(text, topK, similarityThreshold, Set.of());
    }
}
