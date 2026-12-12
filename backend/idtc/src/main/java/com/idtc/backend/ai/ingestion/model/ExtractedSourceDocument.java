package com.idtc.backend.ai.ingestion.model;

public record ExtractedSourceDocument(String content, String locator) {
    public ExtractedSourceDocument {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content es obligatorio");
        }
        if (locator == null || locator.isBlank()) {
            throw new IllegalArgumentException("locator es obligatorio");
        }
    }
}
