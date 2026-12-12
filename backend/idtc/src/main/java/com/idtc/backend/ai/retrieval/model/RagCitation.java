package com.idtc.backend.ai.retrieval.model;

public record RagCitation(
    String reference,
    String sourceId,
    String sourceName,
    String revisionId,
    String locator,
    String type
) {
    public RagCitation(
        String reference,
        String sourceId,
        String sourceName,
        String revisionId,
        String locator
    ) {
        this(reference, sourceId, sourceName, revisionId, locator, "SYSTEM_DOCUMENT");
    }
}
