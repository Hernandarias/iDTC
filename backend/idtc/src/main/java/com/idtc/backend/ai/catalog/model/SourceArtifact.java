package com.idtc.backend.ai.catalog.model;

import java.util.Arrays;

public record SourceArtifact(String revisionId, byte[] content) {
    public SourceArtifact {
        if (revisionId == null || revisionId.isBlank()) {
            throw new IllegalArgumentException("revisionId es obligatorio");
        }
        if (content == null) {
            throw new IllegalArgumentException("content es obligatorio");
        }
        content = Arrays.copyOf(content, content.length);
    }

    @Override
    public byte[] content() {
        return Arrays.copyOf(content, content.length);
    }
}
