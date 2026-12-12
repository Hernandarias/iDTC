package com.idtc.backend.ai.catalog.port;

import com.idtc.backend.ai.catalog.model.SourceArtifact;
import java.util.Optional;

public interface SourceArtifactStore {
    void store(SourceArtifact artifact);

    Optional<SourceArtifact> find(String revisionId);

    void delete(String revisionId);
}
