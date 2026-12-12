package com.idtc.backend.ai.model;

public record AssistantImage(String fileName, String mimeType, byte[] bytes) {
    public AssistantImage {
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }
}
