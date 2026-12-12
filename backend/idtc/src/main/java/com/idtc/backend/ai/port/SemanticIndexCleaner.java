package com.idtc.backend.ai.port;

public interface SemanticIndexCleaner {
    void deleteBySource(String sourceId);

    void deleteByRevision(String revisionId);
}
