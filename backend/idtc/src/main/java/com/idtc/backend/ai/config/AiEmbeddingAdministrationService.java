package com.idtc.backend.ai.config;

import com.idtc.backend.ai.catalog.model.RevisionDefinition;
import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.catalog.model.SourceRevisionStatus;
import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import com.idtc.backend.shared.api.ApiException;
import java.util.List;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnExpression("${app.ai.enabled:false} && '${app.ai.vector.provider:none}' != 'none'")
public class AiEmbeddingAdministrationService {

    private final ControlledSourceCatalog catalog;
    private final SourceArtifactStore artifacts;
    private final AiEmbeddingProfileService profiles;
    private final ApiKeyPoolService keys;
    private final EmbeddingModel onnxModel;
    private final EmbeddingModel geminiModel;
    private final boolean enabled;

    public AiEmbeddingAdministrationService(
        ControlledSourceCatalog catalog,
        SourceArtifactStore artifacts,
        AiEmbeddingProfileService profiles,
        ApiKeyPoolService keys,
        @Qualifier("onnxE5EmbeddingModel") EmbeddingModel onnxModel,
        @Qualifier("gemini2EmbeddingModel") EmbeddingModel geminiModel,
        @Value("${app.ai.enabled:false}") boolean enabled
    ) {
        this.catalog = catalog;
        this.artifacts = artifacts;
        this.profiles = profiles;
        this.keys = keys;
        this.onnxModel = onnxModel;
        this.geminiModel = geminiModel;
        this.enabled = enabled;
    }

    public Status status() {
        EmbeddingProfile current = profiles.current();
        int active = 0;
        int pending = 0;
        int outdated = 0;
        for (var source : catalog.listSources()) {
            List<SourceRevision> revisions = catalog.listRevisions(source.id());
            SourceRevision activeRevision = revisions
                .stream()
                .filter(this::activeReady)
                .findFirst()
                .orElse(null);
            if (activeRevision != null) {
                active++;
                if (EmbeddingProfile.forRevision(activeRevision) != current) {
                    outdated++;
                }
            }
            if (revisions.stream().anyMatch(this::pending)) {
                pending++;
            }
        }
        return new Status(
            current.name(),
            current.provider(),
            current.model(),
            current.dimensions(),
            enabled,
            active,
            pending,
            outdated
        );
    }

    public synchronized ReindexResult select(String profileName) {
        if (profileName == null) {
            profileName = "";
        }
        EmbeddingProfile requested;
        try {
            requested = EmbeddingProfile.valueOf(profileName);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_CONFIG_INVALID",
                "Seleccioná un modelo de embeddings válido."
            );
        }
        if (!enabled) {
            throw unavailable();
        }
        if (requested == profiles.current()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_CONFIG_INVALID",
                "Ese modelo de embeddings ya está activo."
            );
        }
        if (requested == EmbeddingProfile.GEMINI_2 && !keys.hasActiveKey("gemini")) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_KEY_REQUIRED",
                "Agregá una clave de Gemini antes de cambiar el modelo de embeddings."
            );
        }
        for (var source : catalog.listSources()) {
            List<SourceRevision> revisions = catalog.listRevisions(source.id());
            if (revisions.stream().anyMatch(this::pending)) {
                throw new ApiException(
                    HttpStatus.CONFLICT,
                    "AI_EMBEDDING_BUSY",
                    "Esperá a que termine la indexación en curso."
                );
            }
            SourceRevision active = revisions.stream().filter(this::activeReady).findFirst().orElse(null);
            if (active != null && artifacts.find(active.id()).isEmpty()) {
                throw new ApiException(
                    HttpStatus.CONFLICT,
                    "AI_EMBEDDING_ARTIFACT_MISSING",
                    "Una fuente activa no conserva su archivo original para reindexar."
                );
            }
        }
        verifyModel(requested);
        profiles.select(requested);
        return reindex();
    }

    private void verifyModel(EmbeddingProfile profile) {
        try {
            EmbeddingModel model = geminiModel;
            if (profile == EmbeddingProfile.ONNX_E5) {
                model = onnxModel;
            }
            float[] vector = model.embed("comprobación del modelo de búsqueda");
            if (vector == null || vector.length != profile.dimensions()) {
                throw new IllegalStateException("Dimensiones inesperadas");
            }
        } catch (RuntimeException exception) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_EMBEDDING_TEST_FAILED",
                "No se pudo comprobar el modelo de búsqueda. Revisá su clave, cuota y conexión."
            );
        }
    }

    //la evidencia activa se conserva hasta que cada revisión de reemplazo termina de indexarse;
    public synchronized ReindexResult reindex() {
        if (!enabled) {
            throw unavailable();
        }
        int queued = 0;
        int skipped = 0;
        for (var source : catalog.listSources()) {
            List<SourceRevision> revisions = catalog.listRevisions(source.id());
            SourceRevision active = revisions.stream().filter(this::activeReady).findFirst().orElse(null);
            if (active == null || revisions.stream().anyMatch(this::pending)) {
                skipped++;
                continue;
            }
            SourceArtifact original = artifacts.find(active.id()).orElse(null);
            if (original == null) {
                skipped++;
                continue;
            }
            var next = catalog.enqueueRevision(
                source.id(),
                new RevisionDefinition(
                    active.checksumSha256(),
                    active.originalFileName(),
                    active.detectedMimeType(),
                    active.sizeBytes()
                )
            );
            artifacts.store(new SourceArtifact(next.revision().id(), original.content()));
            queued++;
        }
        return new ReindexResult(queued, skipped);
    }

    private boolean activeReady(SourceRevision revision) {
        return revision.active() && revision.status() == SourceRevisionStatus.READY;
    }

    private boolean pending(SourceRevision revision) {
        return (
            revision.status() == SourceRevisionStatus.PENDING ||
            revision.status() == SourceRevisionStatus.PROCESSING
        );
    }

    private ApiException unavailable() {
        return new ApiException(
            HttpStatus.SERVICE_UNAVAILABLE,
            "AI_DISABLED",
            "La indexación de IA no está habilitada."
        );
    }

    public record Status(
        String profile,
        String provider,
        String model,
        int dimensions,
        boolean enabled,
        int activeSources,
        int pendingSources,
        int outdatedSources
    ) {}

    public record ReindexResult(int queued, int skipped) {}
}
