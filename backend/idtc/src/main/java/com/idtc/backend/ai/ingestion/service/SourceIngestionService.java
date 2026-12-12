package com.idtc.backend.ai.ingestion.service;

import com.idtc.backend.ai.catalog.model.ControlledSource;
import com.idtc.backend.ai.catalog.model.RevisionIngestion;
import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceCatalogException;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.catalog.model.SourceRevisionStatus;
import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import com.idtc.backend.ai.ingestion.port.SourceTextExtractor;
import com.idtc.backend.ai.model.SemanticDocument;
import com.idtc.backend.ai.port.SemanticIndex;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

public class SourceIngestionService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SourceIngestionService.class);

    private final ControlledSourceCatalog catalog;
    private final SourceArtifactStore artifactStore;
    private final SourceTextExtractor textExtractor;
    private final SemanticIndex semanticIndex;
    private final Supplier<EmbeddingSpec> embeddingSpec;
    private final int maxChunks;
    private final int maxAttempts;
    private final long retryDelaySeconds;
    private final TokenTextSplitter splitter;

    public SourceIngestionService(
        ControlledSourceCatalog catalog,
        SourceArtifactStore artifactStore,
        SourceTextExtractor textExtractor,
        SemanticIndex semanticIndex,
        Supplier<EmbeddingSpec> embeddingSpec,
        int chunkSize,
        int minChunkSizeChars,
        int minChunkLengthToEmbed,
        int maxChunks,
        int maxAttempts,
        long retryDelaySeconds
    ) {
        if (
            embeddingSpec == null ||
            chunkSize <= 0 ||
            minChunkSizeChars < 0 ||
            minChunkLengthToEmbed < 0 ||
            maxChunks <= 0 ||
            maxAttempts <= 0 ||
            retryDelaySeconds < 0
        ) {
            throw new IllegalArgumentException("La configuracion de ingesta es invalida");
        }
        this.catalog = catalog;
        this.artifactStore = artifactStore;
        this.textExtractor = textExtractor;
        this.semanticIndex = semanticIndex;
        this.embeddingSpec = embeddingSpec;
        this.maxChunks = maxChunks;
        this.maxAttempts = maxAttempts;
        this.retryDelaySeconds = retryDelaySeconds;
        this.splitter = TokenTextSplitter.builder()
            .withChunkSize(chunkSize)
            .withMinChunkSizeChars(minChunkSizeChars)
            .withMinChunkLengthToEmbed(minChunkLengthToEmbed)
            .withMaxNumChunks(maxChunks)
            .withKeepSeparator(true)
            .build();
    }

    public SourceIngestionService(
        ControlledSourceCatalog catalog,
        SourceArtifactStore artifactStore,
        SourceTextExtractor textExtractor,
        SemanticIndex semanticIndex,
        String embeddingModel,
        int embeddingDimensions,
        int chunkSize,
        int minChunkSizeChars,
        int minChunkLengthToEmbed,
        int maxChunks,
        int maxAttempts,
        long retryDelaySeconds
    ) {
        this(
            catalog,
            artifactStore,
            textExtractor,
            semanticIndex,
            () -> new EmbeddingSpec(embeddingModel, embeddingDimensions),
            chunkSize,
            minChunkSizeChars,
            minChunkLengthToEmbed,
            maxChunks,
            maxAttempts,
            retryDelaySeconds
        );
    }

    public void ingest(RevisionIngestion ingestion) {
        boolean activated = false;
        String claimToken = ingestion.job().claimToken();
        if (claimToken == null || claimToken.isBlank()) {
            throw new IllegalArgumentException("La ingesta no tiene un claim vigente");
        }
        try {
            catalog.assertIngestionClaim(ingestion.revision().id(), claimToken);
            SourceRevision revision = requireProcessingRevision(ingestion.revision().id());
            ControlledSource source = catalog
                .findSource(revision.sourceId())
                .orElseThrow(() -> new IllegalStateException("La fuente fue eliminada"));
            SourceArtifact artifact = artifactStore
                .find(revision.id())
                .orElseThrow(() -> new IllegalStateException("No se encontro el archivo original"));
            String previousRevisionId = catalog
                .listRevisions(source.id())
                .stream()
                .filter(candidate -> candidate.active() && candidate.status() == SourceRevisionStatus.READY)
                .map(SourceRevision::id)
                .findFirst()
                .orElse(null);
            EmbeddingSpec target = embeddingSpec.get();
            List<SemanticDocument> chunks = chunks(source, revision, artifact);

            catalog.assertIngestionClaim(revision.id(), claimToken);
            requireSameTarget(target);
            semanticIndex.deleteByRevision(revision.id());
            semanticIndex.upsert(chunks);
            catalog.assertIngestionClaim(revision.id(), claimToken);
            requireSameTarget(target);
            verifyWrittenChunks(revision, chunks.size());
            requireProcessingRevision(revision.id());
            SourceRevision activatedRevision = catalog.activateRevision(
                revision.id(),
                claimToken,
                target.model(),
                target.dimensions()
            );
            activated = activatedRevision.active();
            if (!activated) {
                discardRevisionChunks(revision.id());
                return;
            }
            if (previousRevisionId != null && !previousRevisionId.equals(revision.id())) {
                semanticIndex.deleteByRevision(previousRevisionId);
            }
        } catch (RuntimeException exception) {
            LOGGER.warn(
                "Fallo de ingesta para la revision {}: {}: {}",
                ingestion.revision().id(),
                exception.getClass().getSimpleName(),
                exception.getMessage()
            );
            if (!activated) {
                failCurrentAttempt(
                    ingestion.revision().id(),
                    claimToken,
                    ingestion.job().attemptCount(),
                    exception
                );
            }
        }
    }

    private void requireSameTarget(EmbeddingSpec target) {
        if (!target.equals(embeddingSpec.get())) {
            throw new IllegalStateException("El modelo de embeddings cambió durante la ingesta.");
        }
    }

    public record EmbeddingSpec(String model, int dimensions) {
        public EmbeddingSpec {
            if (model == null || model.isBlank() || dimensions <= 0) {
                throw new IllegalArgumentException("El modelo de embeddings es inválido.");
            }
        }
    }

    private List<SemanticDocument> chunks(
        ControlledSource source,
        SourceRevision revision,
        SourceArtifact artifact
    ) {
        List<Document> extracted = textExtractor
            .extract(revision, artifact)
            .stream()
            .map(document -> new Document(document.content(), metadata(source, revision, document.locator())))
            .toList();
        List<Document> split = splitter.apply(extracted);
        if (split.isEmpty()) {
            throw new IllegalArgumentException("El archivo no contiene fragmentos indexables");
        }
        if (split.size() > maxChunks) {
            throw new IllegalArgumentException("El archivo supera el limite de fragmentos configurado");
        }
        List<SemanticDocument> chunks = new ArrayList<>(split.size());
        for (int index = 0; index < split.size(); index++) {
            Document chunk = split.get(index);
            String content = chunk.getText().trim();
            if (content.isBlank()) {
                continue;
            }
            Map<String, Object> metadata = new HashMap<>(chunk.getMetadata());
            metadata.put("chunkNumber", index + 1);
            metadata.put("chunkChecksum", sha256(content));
            chunks.add(new SemanticDocument(revision.id() + ":" + (index + 1), content, metadata));
        }
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("El archivo no contiene fragmentos indexables");
        }
        return List.copyOf(chunks);
    }

    private Map<String, Object> metadata(ControlledSource source, SourceRevision revision, String locator) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("sourceId", source.id());
        metadata.put("revisionId", revision.id());
        metadata.put("revisionChecksum", revision.checksumSha256());
        metadata.put("category", source.category());
        metadata.put("locator", locator);
        return metadata;
    }

    private void verifyWrittenChunks(SourceRevision revision, int expectedCount) {
        if (semanticIndex.countByRevision(revision.id(), revision.checksumSha256()) != expectedCount) {
            discardRevisionChunks(revision.id());
            throw new IllegalStateException("El indice no contiene todos los fragmentos esperados");
        }
    }

    private void discardRevisionChunks(String revisionId) {
        try {
            semanticIndex.deleteByRevision(revisionId);
        } catch (RuntimeException ignored) {
            //la proxima ejecucion limpia los fragmentos antes de reintentar
        }
    }

    private SourceRevision requireProcessingRevision(String revisionId) {
        SourceRevision revision = catalog
            .findRevision(revisionId)
            .orElseThrow(() -> new IllegalStateException("La revision fue eliminada"));
        if (revision.status() != SourceRevisionStatus.PROCESSING) {
            throw new IllegalStateException("La revision ya no esta disponible para ingesta");
        }
        return revision;
    }

    private void failCurrentAttempt(
        String revisionId,
        String claimToken,
        int attempts,
        RuntimeException failure
    ) {
        try {
            Instant retryAt;
            if (attempts < maxAttempts) {
                retryAt = Instant.now().plusSeconds(retryDelaySeconds);
            } else {
                retryAt = null;
            }
            catalog.failRevision(revisionId, claimToken, safeFailure(failure), retryAt);
            discardRevisionChunks(revisionId);
        } catch (SourceCatalogException ignored) {
            //otro intento o la eliminacion de la fuente ya resolvio este trabajo
        }
    }

    private String safeFailure(RuntimeException failure) {
        if (failure instanceof RestClientResponseException response) {
            if (response.getStatusCode().value() == 429) {
                return "AI_INGESTION_QUOTA";
            }
            return "AI_INGESTION_PROVIDER_REJECTED";
        }
        if (failure instanceof ResourceAccessException) {
            return "AI_INGESTION_TIMEOUT";
        }
        if (failure instanceof IllegalArgumentException && failure.getMessage() != null) {
            String message = failure.getMessage().toLowerCase(Locale.ROOT);
            if (message.contains("limite") || message.contains("límite") || message.contains("supera")) {
                return "AI_INGESTION_LIMIT";
            }
            return "AI_INGESTION_INVALID_FILE";
        }
        return "AI_INGESTION_FAILED";
    }

    private static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no esta disponible", exception);
        }
    }
}
