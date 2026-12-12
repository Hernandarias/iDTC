package com.idtc.backend.ai.retrieval.model;

public record ConversationMessage(ConversationRole role, String content) {
    public ConversationMessage {
        if (role == null) {
            throw new IllegalArgumentException("role es obligatorio");
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content es obligatorio");
        }
        content = content.trim();
    }
}
