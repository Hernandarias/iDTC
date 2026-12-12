package com.idtc.backend.ai.model;

import java.util.List;

public record AssistantModelRequest(
    String systemInstruction,
    String userMessage,
    List<AssistantImage> images
) {
    public AssistantModelRequest {
        if (images == null) {
            images = List.of();
        } else {
            images = List.copyOf(images);
        }
    }

    public AssistantModelRequest(String systemInstruction, String userMessage) {
        this(systemInstruction, userMessage, List.of());
    }
}
