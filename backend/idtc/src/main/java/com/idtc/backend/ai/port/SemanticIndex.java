package com.idtc.backend.ai.port;

import com.idtc.backend.ai.model.SemanticDocument;
import com.idtc.backend.ai.model.SemanticMatch;
import com.idtc.backend.ai.model.SemanticQuery;
import java.util.List;

public interface SemanticIndex extends SemanticIndexCleaner {
    void upsert(List<SemanticDocument> documents);

    long countByRevision(String revisionId, String revisionChecksum);

    List<SemanticMatch> search(SemanticQuery query);
}
