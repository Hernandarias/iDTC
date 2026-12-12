package com.idtc.backend.ai.ingestion.port;

import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.ingestion.model.ExtractedSourceDocument;
import java.util.List;

public interface SourceTextExtractor {
    List<ExtractedSourceDocument> extract(SourceRevision revision, SourceArtifact artifact);
}
