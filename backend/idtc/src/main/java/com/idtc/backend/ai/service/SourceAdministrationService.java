package com.idtc.backend.ai.service;

import com.idtc.backend.ai.access.academic.ProgramSourceAccessReader;
import com.idtc.backend.ai.access.model.SourceActor;
import com.idtc.backend.ai.access.model.SourceActorRole;
import com.idtc.backend.ai.access.port.AcademicAccessPolicy;
import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.ai.catalog.model.ControlledSource;
import com.idtc.backend.ai.catalog.model.IngestionJob;
import com.idtc.backend.ai.catalog.model.RevisionDefinition;
import com.idtc.backend.ai.catalog.model.RevisionIngestion;
import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceCatalogException;
import com.idtc.backend.ai.catalog.model.SourceDefinition;
import com.idtc.backend.ai.catalog.model.SourceOriginType;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.catalog.model.SourceRevisionStatus;
import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import com.idtc.backend.ai.dto.CreateSourceRequest;
import com.idtc.backend.ai.dto.SourceAccess;
import com.idtc.backend.ai.dto.SourceDetailResponse;
import com.idtc.backend.ai.dto.SourceResponse;
import com.idtc.backend.ai.dto.SourceRevisionResponse;
import com.idtc.backend.ai.dto.UpdateSourceRequest;
import com.idtc.backend.ai.ingestion.AllowedAiFiles;
import com.idtc.backend.ai.ingestion.port.SourceContentTypeDetector;
import com.idtc.backend.ai.port.SemanticIndexCleaner;
import com.idtc.backend.shared.api.ApiException;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
@ConditionalOnExpression(
    "'${app.ai.vector.provider:none}' == 'pgvector'" + " || '${app.ai.vector.provider:none}' == 'simple'"
)
public class SourceAdministrationService {

    private final ControlledSourceCatalog catalog;
    private final SourceArtifactStore artifactStore;
    private final SemanticIndexCleaner indexCleaner;
    private final SourceActorProvider actorProvider;
    private final AcademicAccessPolicy accessPolicy;
    private final ProgramSourceAccessReader programAccess;
    private final SourceContentTypeDetector contentTypeDetector;
    private final long maxArtifactBytes;

    public SourceAdministrationService(
        ControlledSourceCatalog catalog,
        SourceArtifactStore artifactStore,
        @Qualifier("semanticIndexCleaner") SemanticIndexCleaner indexCleaner,
        SourceActorProvider actorProvider,
        AcademicAccessPolicy accessPolicy,
        ProgramSourceAccessReader programAccess,
        SourceContentTypeDetector contentTypeDetector,
        @Value("${app.ai.catalog.max-artifact-bytes}") long maxArtifactBytes
    ) {
        this.catalog = catalog;
        this.artifactStore = artifactStore;
        this.indexCleaner = indexCleaner;
        this.actorProvider = actorProvider;
        this.accessPolicy = accessPolicy;
        this.programAccess = programAccess;
        this.contentTypeDetector = contentTypeDetector;
        this.maxArtifactBytes = maxArtifactBytes;
    }

    public List<SourceResponse> listForAdministrator() {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        return catalog
            .listGeneralSources()
            .stream()
            .filter(source -> accessPolicy.canAudit(actor, source))
            .map(source -> response(source, actor))
            .toList();
    }

    public SourceDetailResponse getForAdministrator(String sourceId) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        ControlledSource source = requireSource(sourceId);
        requireAudit(actor, source);
        return detail(source, actor);
    }

    public SourceResponse createForAdministrator(CreateSourceRequest request) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        SourceDefinition definition = definition(
            request.name(),
            request.description(),
            request.category(),
            actor.userId()
        );
        return response(catalogCall(() -> catalog.create(definition)), actor);
    }

    public SourceResponse updateForAdministrator(String sourceId, UpdateSourceRequest request) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        return update(sourceId, request, actor, null);
    }

    public SourceResponse setEnabledForAdministrator(String sourceId, long expectedVersion, boolean enabled) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        return setEnabled(sourceId, expectedVersion, enabled, actor, null);
    }

    @Transactional(transactionManager = "aiTransactionManager")
    public SourceRevisionResponse uploadForAdministrator(String sourceId, MultipartFile file) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        return upload(sourceId, file, actor, null);
    }

    @Transactional(transactionManager = "aiTransactionManager")
    public SourceRevisionResponse reindexForAdministrator(String sourceId) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        return reindex(sourceId, actor, null);
    }

    @Transactional(transactionManager = "aiTransactionManager")
    public void deleteForAdministrator(String sourceId, long expectedVersion) {
        SourceActor actor = requireRole(SourceActorRole.ADMIN);
        delete(sourceId, expectedVersion, actor, null);
    }

    public List<SourceResponse> listForProgram(String programId) {
        SourceActor actor = requireProgramAccess(programId, false);
        return catalog
            .listProgramSources(programId)
            .stream()
            .map(source -> response(source, actor))
            .toList();
    }

    public SourceDetailResponse getForProgram(String programId, String sourceId) {
        SourceActor actor = requireProgramAccess(programId, false);
        return detail(requireProgramSource(programId, sourceId), actor);
    }

    public SourceResponse createForProgram(String programId, CreateSourceRequest request) {
        SourceActor actor = requireProgramAccess(programId, true);
        SourceDefinition definition = definition(
            request.name(),
            request.description(),
            request.category(),
            actor.userId(),
            programId
        );
        return response(catalogCall(() -> catalog.create(definition)), actor);
    }

    public SourceResponse updateForProgram(String programId, String sourceId, UpdateSourceRequest request) {
        SourceActor actor = requireProgramAccess(programId, true);
        return update(sourceId, request, actor, programId);
    }

    public SourceResponse setEnabledForProgram(
        String programId,
        String sourceId,
        long expectedVersion,
        boolean enabled
    ) {
        SourceActor actor = requireProgramAccess(programId, false);
        return setEnabled(sourceId, expectedVersion, enabled, actor, programId);
    }

    @Transactional(transactionManager = "aiTransactionManager")
    public SourceRevisionResponse uploadForProgram(String programId, String sourceId, MultipartFile file) {
        SourceActor actor = requireProgramAccess(programId, true);
        return upload(sourceId, file, actor, programId);
    }

    @Transactional(transactionManager = "aiTransactionManager")
    public SourceRevisionResponse reindexForProgram(String programId, String sourceId) {
        SourceActor actor = requireProgramAccess(programId, true);
        return reindex(sourceId, actor, programId);
    }

    @Transactional(transactionManager = "aiTransactionManager")
    public void deleteForProgram(String programId, String sourceId, long expectedVersion) {
        SourceActor actor = requireProgramAccess(programId, true);
        delete(sourceId, expectedVersion, actor, programId);
    }

    private SourceResponse update(
        String sourceId,
        UpdateSourceRequest request,
        SourceActor actor,
        String programId
    ) {
        ControlledSource source = requireManagedSource(actor, sourceId, programId);
        SourceDefinition definition = definition(
            request.name(),
            request.description(),
            request.category(),
            source.createdByUserId(),
            source.programId()
        );
        return response(
            catalogCall(() -> catalog.update(sourceId, request.expectedVersion(), definition)),
            actor
        );
    }

    private SourceResponse setEnabled(
        String sourceId,
        long expectedVersion,
        boolean enabled,
        SourceActor actor,
        String programId
    ) {
        requireManagedSource(actor, sourceId, programId);
        if (enabled) {
            SourceRevision latest = catalog.listRevisions(sourceId).stream().findFirst().orElse(null);
            if (latest == null || !latest.active() || latest.status() != SourceRevisionStatus.READY) {
                throw invalidState(
                    "El documento debe terminar de procesarse correctamente antes de habilitarlo."
                );
            }
        }
        return response(catalogCall(() -> catalog.setEnabled(sourceId, expectedVersion, enabled)), actor);
    }

    private SourceRevisionResponse upload(
        String sourceId,
        MultipartFile file,
        SourceActor actor,
        String programId
    ) {
        requireManagedSource(actor, sourceId, programId);
        if (!catalog.listRevisions(sourceId).isEmpty()) {
            throw invalidState(
                "El documento ya tiene un archivo. Creá otro documento para cargar uno diferente."
            );
        }
        UploadedArtifact upload = read(file);
        RevisionIngestion ingestion = catalogCall(() ->
            catalog.enqueueRevisionIfNewContent(sourceId, upload.definition())
        );
        catalogCall(() -> {
            artifactStore.store(new SourceArtifact(ingestion.revision().id(), upload.content()));
            return null;
        });
        return SourceRevisionResponse.from(ingestion.revision(), ingestion.job());
    }

    private SourceRevisionResponse reindex(String sourceId, SourceActor actor, String programId) {
        requireManagedSource(actor, sourceId, programId);
        List<SourceRevision> revisions = catalog.listRevisions(sourceId);
        if (
            revisions
                .stream()
                .anyMatch(
                    revision ->
                        revision.status() == SourceRevisionStatus.PENDING ||
                        revision.status() == SourceRevisionStatus.PROCESSING
                )
        ) {
            throw invalidState("Esperá a que termine el procesamiento actual.");
        }
        SourceRevision original = revisions
            .stream()
            .filter(revision -> revision.active() && revision.status() == SourceRevisionStatus.READY)
            .findFirst()
            .orElseGet(() ->
                revisions
                    .stream()
                    .filter(revision -> revision.status() == SourceRevisionStatus.FAILED)
                    .findFirst()
                    .orElseThrow(() -> invalidState("La fuente no tiene un archivo para reindexar"))
            );
        SourceArtifact artifact = artifactStore
            .find(original.id())
            .orElseThrow(() -> invalidState("No se conserva el archivo original para reindexar"));
        RevisionDefinition definition = new RevisionDefinition(
            original.checksumSha256(),
            original.originalFileName(),
            original.detectedMimeType(),
            original.sizeBytes()
        );
        RevisionIngestion ingestion = catalogCall(() -> catalog.enqueueRevision(sourceId, definition));
        catalogCall(() -> {
            artifactStore.store(new SourceArtifact(ingestion.revision().id(), artifact.content()));
            return null;
        });
        return SourceRevisionResponse.from(ingestion.revision(), ingestion.job());
    }

    private void delete(String sourceId, long expectedVersion, SourceActor actor, String programId) {
        requireManagedSource(actor, sourceId, programId);
        catalogCall(() -> {
            catalog.delete(sourceId, expectedVersion);
            return null;
        });
        indexCleaner.deleteBySource(sourceId);
    }

    private SourceDetailResponse detail(ControlledSource source, SourceActor actor) {
        List<SourceRevisionResponse> revisions = catalog
            .listRevisions(source.id())
            .stream()
            .map(this::revisionResponse)
            .toList();
        SourceRevisionResponse latest;
        if (revisions.isEmpty()) {
            latest = null;
        } else {
            latest = revisions.getFirst();
        }
        return new SourceDetailResponse(
            SourceResponse.from(source, latest, access(actor, source)),
            revisions
        );
    }

    private SourceResponse response(ControlledSource source, SourceActor actor) {
        SourceRevisionResponse latest = catalog
            .listRevisions(source.id())
            .stream()
            .findFirst()
            .map(this::revisionResponse)
            .orElse(null);
        return SourceResponse.from(source, latest, access(actor, source));
    }

    private SourceRevisionResponse revisionResponse(SourceRevision revision) {
        IngestionJob job = catalog.findJobByRevision(revision.id()).orElse(null);
        return SourceRevisionResponse.from(revision, job);
    }

    private ControlledSource requireManagedSource(SourceActor actor, String sourceId, String programId) {
        ControlledSource source;
        if (programId == null) {
            source = requireSource(sourceId);
        } else {
            source = requireProgramSource(programId, sourceId);
        }
        if (programId == null) {
            requireManage(actor, source);
        }
        return source;
    }

    private ControlledSource requireProgramSource(String programId, String sourceId) {
        return catalog
            .findProgramSource(programId, sourceId)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "AI_SOURCE_NOT_FOUND", "Fuente no encontrada")
            );
    }

    private SourceActor requireProgramAccess(String programId, boolean mutation) {
        SourceActor actor = requireRole(SourceActorRole.TEACHER);
        programAccess.requireManagement(programId, actor.email(), mutation);
        return actor;
    }

    private ControlledSource requireSource(String sourceId) {
        return catalog
            .findSource(sourceId)
            .filter(source -> source.programId() == null)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "AI_SOURCE_NOT_FOUND", "Fuente no encontrada")
            );
    }

    private void requireManage(SourceActor actor, ControlledSource source) {
        if (!accessPolicy.canManage(actor, source)) {
            throw forbidden("No tiene permisos para administrar esta fuente");
        }
    }

    private void requireAudit(SourceActor actor, ControlledSource source) {
        if (!accessPolicy.canAudit(actor, source)) {
            throw forbidden("No tiene permisos para consultar esta fuente");
        }
    }

    private SourceActor requireRole(SourceActorRole role) {
        SourceActor actor = actorProvider.currentActor();
        if (actor.role() != role) {
            throw forbidden("El rol autenticado no puede realizar esta operacion");
        }
        return actor;
    }

    private SourceAccess access(SourceActor actor, ControlledSource source) {
        if (source.programId() != null) {
            return SourceAccess.MANAGE;
        }
        if (accessPolicy.canManage(actor, source)) {
            return SourceAccess.MANAGE;
        }
        if (accessPolicy.canAudit(actor, source)) {
            return SourceAccess.AUDIT;
        }
        return SourceAccess.CONSULT;
    }

    private SourceDefinition definition(
        String name,
        String description,
        String category,
        long createdByUserId
    ) {
        return definition(name, description, category, createdByUserId, null);
    }

    private SourceDefinition definition(
        String name,
        String description,
        String category,
        long createdByUserId,
        String programId
    ) {
        try {
            return new SourceDefinition(
                name,
                description,
                category,
                SourceOriginType.UPLOAD,
                createdByUserId,
                programId
            );
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AI_SOURCE_INVALID", exception.getMessage());
        }
    }

    private UploadedArtifact read(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_SOURCE_FILE_EMPTY",
                "El archivo es obligatorio"
            );
        }
        if (file.getSize() > maxArtifactBytes) {
            throw new ApiException(
                HttpStatus.CONTENT_TOO_LARGE,
                "AI_SOURCE_FILE_TOO_LARGE",
                "El archivo supera el limite configurado"
            );
        }
        String fileName = normalizeFileName(file.getOriginalFilename());
        try {
            byte[] content = file.getBytes();
            if (content.length > maxArtifactBytes) {
                throw new ApiException(
                    HttpStatus.CONTENT_TOO_LARGE,
                    "AI_SOURCE_FILE_TOO_LARGE",
                    "El archivo supera el limite configurado"
                );
            }
            String mime = contentTypeDetector.detect(content, fileName);
            if (!AllowedAiFiles.source(fileName, mime)) {
                throw new IllegalArgumentException("La extensión no corresponde al formato del archivo.");
            }
            RevisionDefinition definition = new RevisionDefinition(
                sha256(content),
                fileName,
                mime,
                content.length
            );
            return new UploadedArtifact(definition, content);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "AI_SOURCE_MIME_UNSUPPORTED",
                "El contenido del archivo no corresponde a un formato admitido"
            );
        } catch (IOException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_SOURCE_FILE_UNREADABLE",
                "No se pudo leer el archivo"
            );
        }
    }

    private String normalizeFileName(String originalFileName) {
        if (originalFileName == null || originalFileName.isBlank()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_SOURCE_FILE_NAME_INVALID",
                "El archivo no tiene nombre"
            );
        }
        String normalized = originalFileName.replace('\\', '/');
        normalized = normalized.substring(normalized.lastIndexOf('/') + 1).trim();
        if (normalized.isBlank() || normalized.length() > 255) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_SOURCE_FILE_NAME_INVALID",
                "El nombre del archivo es invalido"
            );
        }
        return normalized;
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no esta disponible", exception);
        }
    }

    private <T> T catalogCall(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (SourceCatalogException exception) {
            HttpStatus status = switch (exception.getReason()) {
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> HttpStatus.CONFLICT;
                case INVALID_STATE -> HttpStatus.UNPROCESSABLE_CONTENT;
            };
            String code = switch (exception.getReason()) {
                case NOT_FOUND -> "AI_SOURCE_NOT_FOUND";
                case CONFLICT -> "AI_SOURCE_CONFLICT";
                case INVALID_STATE -> "AI_SOURCE_INVALID_STATE";
            };
            throw new ApiException(status, code, exception.getMessage());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AI_SOURCE_INVALID", exception.getMessage());
        }
    }

    private ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, "AI_SOURCE_ACCESS_DENIED", message);
    }

    private ApiException invalidState(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "AI_SOURCE_INVALID_STATE", message);
    }

    private record UploadedArtifact(RevisionDefinition definition, byte[] content) {}
}
