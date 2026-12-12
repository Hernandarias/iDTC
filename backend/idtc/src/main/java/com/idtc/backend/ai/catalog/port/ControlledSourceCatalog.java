package com.idtc.backend.ai.catalog.port;

import com.idtc.backend.ai.catalog.model.ControlledSource;
import com.idtc.backend.ai.catalog.model.IngestionJob;
import com.idtc.backend.ai.catalog.model.RevisionDefinition;
import com.idtc.backend.ai.catalog.model.RevisionIngestion;
import com.idtc.backend.ai.catalog.model.SourceDefinition;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ControlledSourceCatalog {
    ControlledSource create(SourceDefinition definition);

    Optional<ControlledSource> findSource(String sourceId);

    Optional<ControlledSource> findProgramSource(String programId, String sourceId);

    List<ControlledSource> listGeneralSources();

    List<ControlledSource> listProgramSources(String programId);

    //sólo las tareas internas pueden recorrer el catálogo completo sin filtrar por actor;
    List<ControlledSource> listSources();

    ControlledSource update(String sourceId, long expectedVersion, SourceDefinition definition);

    ControlledSource setEnabled(String sourceId, long expectedVersion, boolean enabled);

    void delete(String sourceId, long expectedVersion);

    RevisionIngestion enqueueRevision(String sourceId, RevisionDefinition definition);

    RevisionIngestion enqueueRevisionIfNewContent(String sourceId, RevisionDefinition definition);

    Optional<SourceRevision> findRevision(String revisionId);

    List<SourceRevision> listRevisions(String sourceId);

    Optional<IngestionJob> findJobByRevision(String revisionId);

    Optional<RevisionIngestion> claimNextIngestion(Instant now, Instant leaseExpiresAt, int maxAttempts);

    RevisionIngestion beginIngestion(String revisionId, Instant startedAt);

    void assertIngestionClaim(String revisionId, String claimToken);

    SourceRevision activateRevision(
        String revisionId,
        String claimToken,
        String embeddingModel,
        int embeddingDimensions
    );

    SourceRevision failRevision(
        String revisionId,
        String claimToken,
        String sanitizedError,
        Instant nextAttemptAt
    );
}
