package com.idtc.backend.ai.catalog.jdbc;

import com.idtc.backend.ai.catalog.model.ControlledSource;
import com.idtc.backend.ai.catalog.model.IngestionJob;
import com.idtc.backend.ai.catalog.model.IngestionJobStatus;
import com.idtc.backend.ai.catalog.model.RevisionDefinition;
import com.idtc.backend.ai.catalog.model.RevisionIngestion;
import com.idtc.backend.ai.catalog.model.SourceCatalogException;
import com.idtc.backend.ai.catalog.model.SourceDefinition;
import com.idtc.backend.ai.catalog.model.SourceOriginType;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.catalog.model.SourceRevisionStatus;
import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Transactional;

public class JdbcControlledSourceCatalog implements ControlledSourceCatalog {

    private static final RowMapper<ControlledSource> SOURCE_ROW_MAPPER =
        JdbcControlledSourceCatalog::mapSource;
    private static final RowMapper<SourceRevision> REVISION_ROW_MAPPER =
        JdbcControlledSourceCatalog::mapRevision;
    private static final RowMapper<IngestionJob> JOB_ROW_MAPPER = JdbcControlledSourceCatalog::mapJob;

    private final JdbcTemplate jdbcTemplate;

    public JdbcControlledSourceCatalog(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public ControlledSource create(SourceDefinition definition) {
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update(
            """
            INSERT INTO ai_catalog.ai_source (
                id, name, description, category, origin_type, created_by_user_id, program_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            id,
            definition.name(),
            definition.description(),
            definition.category(),
            definition.originType().name(),
            definition.createdByUserId(),
            definition.programId()
        );
        return requireSource(id, false);
    }

    @Override
    public Optional<ControlledSource> findSource(String sourceId) {
        return optionalQuery(
            """
            SELECT * FROM ai_catalog.ai_source WHERE id = ?
            """,
            SOURCE_ROW_MAPPER,
            sourceId
        );
    }

    @Override
    public Optional<ControlledSource> findProgramSource(String programId, String sourceId) {
        return optionalQuery(
            """
            SELECT * FROM ai_catalog.ai_source WHERE program_id = ? AND id = ?
            """,
            SOURCE_ROW_MAPPER,
            programId,
            sourceId
        );
    }

    @Override
    public List<ControlledSource> listGeneralSources() {
        return jdbcTemplate.query(
            """
            SELECT * FROM ai_catalog.ai_source
            WHERE program_id IS NULL ORDER BY created_at DESC, id
            """,
            SOURCE_ROW_MAPPER
        );
    }

    @Override
    public List<ControlledSource> listProgramSources(String programId) {
        return jdbcTemplate.query(
            """
            SELECT * FROM ai_catalog.ai_source
            WHERE program_id = ? ORDER BY created_at DESC, id
            """,
            SOURCE_ROW_MAPPER,
            programId
        );
    }

    @Override
    public List<ControlledSource> listSources() {
        return jdbcTemplate.query(
            """
            SELECT * FROM ai_catalog.ai_source ORDER BY created_at DESC, id
            """,
            SOURCE_ROW_MAPPER
        );
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public ControlledSource update(String sourceId, long expectedVersion, SourceDefinition definition) {
        int updated = jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source
            SET name = ?, description = ?, category = ?,
                updated_at = CURRENT_TIMESTAMP, version = version + 1
            WHERE id = ? AND version = ?
            """,
            definition.name(),
            definition.description(),
            definition.category(),
            sourceId,
            expectedVersion
        );
        requireUpdatedSource(sourceId, updated);
        return requireSource(sourceId, false);
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public ControlledSource setEnabled(String sourceId, long expectedVersion, boolean enabled) {
        requireSource(sourceId, true);
        if (enabled) {
            Integer activeReady = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM ai_catalog.ai_source_revision
                WHERE source_id = ? AND active = TRUE AND status = 'READY'
                """,
                Integer.class,
                sourceId
            );
            if (activeReady == null || activeReady != 1) {
                throw invalidState("Una fuente solo puede habilitarse con una revision READY activa");
            }
        }
        int updated = jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source
            SET enabled = ?, updated_at = CURRENT_TIMESTAMP, version = version + 1
            WHERE id = ? AND version = ?
            """,
            enabled,
            sourceId,
            expectedVersion
        );
        requireUpdatedSource(sourceId, updated);
        return requireSource(sourceId, false);
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public void delete(String sourceId, long expectedVersion) {
        int deleted = jdbcTemplate.update(
            """
            DELETE FROM ai_catalog.ai_source WHERE id = ? AND version = ?
            """,
            sourceId,
            expectedVersion
        );
        requireUpdatedSource(sourceId, deleted);
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public RevisionIngestion enqueueRevision(String sourceId, RevisionDefinition definition) {
        return enqueueRevision(sourceId, definition, false);
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public RevisionIngestion enqueueRevisionIfNewContent(String sourceId, RevisionDefinition definition) {
        return enqueueRevision(sourceId, definition, true);
    }

    private RevisionIngestion enqueueRevision(
        String sourceId,
        RevisionDefinition definition,
        boolean rejectDuplicateContent
    ) {
        requireSource(sourceId, true);
        if (rejectDuplicateContent) {
            Integer duplicates = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM ai_catalog.ai_source_revision
                WHERE source_id = ? AND checksum_sha256 = ?
                """,
                Integer.class,
                sourceId,
                definition.checksumSha256()
            );
            if (duplicates != null && duplicates > 0) {
                throw new SourceCatalogException(
                    SourceCatalogException.Reason.CONFLICT,
                    "El archivo ya fue cargado en esta fuente"
                );
            }
        }
        Integer revisionNumber = jdbcTemplate.queryForObject(
            """
            SELECT COALESCE(MAX(revision_number), 0) + 1
            FROM ai_catalog.ai_source_revision WHERE source_id = ?
            """,
            Integer.class,
            sourceId
        );
        String revisionId = UUID.randomUUID().toString();
        String jobId = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update(
                """
                INSERT INTO ai_catalog.ai_source_revision (
                    id, source_id, revision_number, checksum_sha256,
                    original_file_name, detected_mime_type, size_bytes, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING')
                """,
                revisionId,
                sourceId,
                revisionNumber,
                definition.checksumSha256(),
                definition.originalFileName(),
                definition.detectedMimeType(),
                definition.sizeBytes()
            );
            jdbcTemplate.update(
                """
                INSERT INTO ai_catalog.ai_ingestion_job (id, revision_id, status)
                VALUES (?, ?, 'PENDING')
                """,
                jobId,
                revisionId
            );
        } catch (DuplicateKeyException exception) {
            throw new SourceCatalogException(
                SourceCatalogException.Reason.CONFLICT,
                "La revision no pudo numerarse por una modificacion concurrente"
            );
        }
        return requireIngestion(revisionId);
    }

    @Override
    public Optional<SourceRevision> findRevision(String revisionId) {
        return optionalQuery(
            """
            SELECT * FROM ai_catalog.ai_source_revision WHERE id = ?
            """,
            REVISION_ROW_MAPPER,
            revisionId
        );
    }

    @Override
    public List<SourceRevision> listRevisions(String sourceId) {
        return jdbcTemplate.query(
            """
            SELECT * FROM ai_catalog.ai_source_revision
            WHERE source_id = ? ORDER BY revision_number DESC
            """,
            REVISION_ROW_MAPPER,
            sourceId
        );
    }

    @Override
    public Optional<IngestionJob> findJobByRevision(String revisionId) {
        return optionalQuery(
            """
            SELECT * FROM ai_catalog.ai_ingestion_job WHERE revision_id = ?
            """,
            JOB_ROW_MAPPER,
            revisionId
        );
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public Optional<RevisionIngestion> claimNextIngestion(
        Instant now,
        Instant leaseExpiresAt,
        int maxAttempts
    ) {
        if (now == null || leaseExpiresAt == null || !leaseExpiresAt.isAfter(now) || maxAttempts <= 0) {
            throw new IllegalArgumentException("leaseExpiresAt debe ser posterior a now");
        }
        recoverExpiredLeases(now, maxAttempts);
        List<String> revisions = jdbcTemplate.query(
            """
            SELECT job.revision_id
            FROM ai_catalog.ai_ingestion_job job
            JOIN ai_catalog.ai_source_revision revision ON revision.id = job.revision_id
            WHERE job.attempt_count < ?
              AND (
                (job.status = 'PENDING' AND revision.status = 'PENDING')
                OR (
                  job.status = 'FAILED' AND revision.status = 'FAILED'
                  AND job.next_attempt_at IS NOT NULL AND job.next_attempt_at <= ?
                )
              )
            ORDER BY job.created_at, job.id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """,
            (resultSet, rowNumber) -> resultSet.getString("revision_id"),
            maxAttempts,
            Timestamp.from(now)
        );
        if (revisions.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(beginIngestion(revisions.getFirst(), now, leaseExpiresAt));
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public RevisionIngestion beginIngestion(String revisionId, Instant startedAt) {
        if (startedAt == null) {
            throw new IllegalArgumentException("startedAt es obligatorio");
        }
        return beginIngestion(revisionId, startedAt, startedAt.plusSeconds(900));
    }

    private RevisionIngestion beginIngestion(String revisionId, Instant startedAt, Instant leaseExpiresAt) {
        if (startedAt == null || leaseExpiresAt == null || !leaseExpiresAt.isAfter(startedAt)) {
            throw new IllegalArgumentException("La lease de ingesta es invalida");
        }
        SourceRevision revision = requireRevision(revisionId, true);
        IngestionJob job = requireJob(revisionId, true);
        if (
            revision.status() != SourceRevisionStatus.PENDING &&
            revision.status() != SourceRevisionStatus.FAILED
        ) {
            throw invalidState("Solo una revision pendiente o fallida puede iniciar su ingesta");
        }
        if (job.status() != IngestionJobStatus.PENDING && job.status() != IngestionJobStatus.FAILED) {
            throw invalidState("El trabajo de ingesta no esta disponible");
        }
        if (job.nextAttemptAt() != null && job.nextAttemptAt().isAfter(startedAt)) {
            throw invalidState("El trabajo de ingesta todavia no alcanzo su proximo intento");
        }
        String claimToken = UUID.randomUUID().toString();
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source_revision
            SET status = 'PROCESSING', sanitized_error = NULL, updated_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """,
            revisionId
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_ingestion_job
            SET status = 'PROCESSING', attempt_count = attempt_count + 1,
                started_at = ?, finished_at = NULL, sanitized_error = NULL,
                lease_expires_at = ?, claim_token = ?,
                updated_at = CURRENT_TIMESTAMP
            WHERE revision_id = ?
            """,
            Timestamp.from(startedAt),
            Timestamp.from(leaseExpiresAt),
            claimToken,
            revisionId
        );
        return requireIngestion(revisionId);
    }

    @Override
    public void assertIngestionClaim(String revisionId, String claimToken) {
        IngestionJob job = requireJob(revisionId, false);
        requireCurrentClaim(job, claimToken);
        if (job.status() != IngestionJobStatus.PROCESSING) {
            throw invalidState("El trabajo de ingesta ya no esta en procesamiento");
        }
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public SourceRevision activateRevision(
        String revisionId,
        String claimToken,
        String embeddingModel,
        int embeddingDimensions
    ) {
        String normalizedModel = requireText(embeddingModel, "embeddingModel");
        if (embeddingDimensions <= 0) {
            throw new IllegalArgumentException("embeddingDimensions debe ser positivo");
        }
        SourceRevision revision = requireRevision(revisionId, true);
        requireSource(revision.sourceId(), true);
        IngestionJob job = requireJob(revisionId, true);
        requireCurrentClaim(job, claimToken);
        if (
            revision.status() != SourceRevisionStatus.PROCESSING ||
            job.status() != IngestionJobStatus.PROCESSING
        ) {
            throw invalidState("Solo una revision en procesamiento puede activarse");
        }
        SourceRevision activeRevision = activeRevision(revision.sourceId());
        if (activeRevision != null && activeRevision.revisionNumber() > revision.revisionNumber()) {
            jdbcTemplate.update(
                """
                UPDATE ai_catalog.ai_source_revision
                SET status = 'SUPERSEDED', active = FALSE, updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                revisionId
            );
            completeIngestion(revisionId);
            return requireRevision(revisionId, false);
        }
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source_revision
            SET status = 'SUPERSEDED', active = FALSE, updated_at = CURRENT_TIMESTAMP
            WHERE source_id = ? AND active = TRUE AND id <> ?
            """,
            revision.sourceId(),
            revisionId
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source_revision
            SET status = 'READY', active = TRUE, embedding_model = ?, embedding_dimensions = ?,
                sanitized_error = NULL, activated_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """,
            normalizedModel,
            embeddingDimensions,
            revisionId
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source
            SET enabled = TRUE, updated_at = CURRENT_TIMESTAMP, version = version + 1
            WHERE id = ? AND enabled = FALSE AND NOT EXISTS (
                SELECT 1 FROM ai_catalog.ai_source_revision
                WHERE source_id = ? AND id <> ? AND activated_at IS NOT NULL
            )
            """,
            revision.sourceId(),
            revision.sourceId(),
            revisionId
        );
        completeIngestion(revisionId);
        return requireRevision(revisionId, false);
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public SourceRevision failRevision(
        String revisionId,
        String claimToken,
        String sanitizedError,
        Instant nextAttemptAt
    ) {
        SourceRevision revision = requireRevision(revisionId, true);
        IngestionJob job = requireJob(revisionId, true);
        requireCurrentClaim(job, claimToken);
        if (
            revision.status() != SourceRevisionStatus.PROCESSING ||
            job.status() != IngestionJobStatus.PROCESSING
        ) {
            throw invalidState("Solo una revision en procesamiento puede marcarse como fallida");
        }
        String safeError = normalizeError(sanitizedError);
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source_revision
            SET status = 'FAILED', active = FALSE, sanitized_error = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """,
            safeError,
            revisionId
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_ingestion_job
            SET status = 'FAILED', next_attempt_at = ?, finished_at = CURRENT_TIMESTAMP,
                sanitized_error = ?, lease_expires_at = NULL, claim_token = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE revision_id = ?
            """,
            timestamp(nextAttemptAt),
            safeError,
            revisionId
        );
        return requireRevision(revisionId, false);
    }

    private ControlledSource requireSource(String sourceId, boolean forUpdate) {
        String suffix;
        if (forUpdate) {
            suffix = " FOR UPDATE";
        } else {
            suffix = "";
        }
        return optionalQuery(
            "SELECT * FROM ai_catalog.ai_source WHERE id = ?" + suffix,
            SOURCE_ROW_MAPPER,
            sourceId
        ).orElseThrow(() -> notFound("Fuente no encontrada"));
    }

    private SourceRevision requireRevision(String revisionId, boolean forUpdate) {
        String suffix;
        if (forUpdate) {
            suffix = " FOR UPDATE";
        } else {
            suffix = "";
        }
        return optionalQuery(
            "SELECT * FROM ai_catalog.ai_source_revision WHERE id = ?" + suffix,
            REVISION_ROW_MAPPER,
            revisionId
        ).orElseThrow(() -> notFound("Revision no encontrada"));
    }

    private IngestionJob requireJob(String revisionId, boolean forUpdate) {
        String suffix;
        if (forUpdate) {
            suffix = " FOR UPDATE";
        } else {
            suffix = "";
        }
        return optionalQuery(
            "SELECT * FROM ai_catalog.ai_ingestion_job WHERE revision_id = ?" + suffix,
            JOB_ROW_MAPPER,
            revisionId
        ).orElseThrow(() -> notFound("Trabajo de ingesta no encontrado"));
    }

    private RevisionIngestion requireIngestion(String revisionId) {
        return new RevisionIngestion(requireRevision(revisionId, false), requireJob(revisionId, false));
    }

    private SourceRevision activeRevision(String sourceId) {
        return optionalQuery(
            """
            SELECT * FROM ai_catalog.ai_source_revision
            WHERE source_id = ? AND active = TRUE
            FOR UPDATE
            """,
            REVISION_ROW_MAPPER,
            sourceId
        ).orElse(null);
    }

    private void completeIngestion(String revisionId) {
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_ingestion_job
            SET status = 'SUCCEEDED', next_attempt_at = NULL, finished_at = CURRENT_TIMESTAMP,
                sanitized_error = NULL, lease_expires_at = NULL, claim_token = NULL,
                updated_at = CURRENT_TIMESTAMP
            WHERE revision_id = ?
            """,
            revisionId
        );
    }

    private void recoverExpiredLeases(Instant now, int maxAttempts) {
        String exhaustedError = "La ingesta excedio el limite de intentos";
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source_revision
            SET status = 'FAILED', active = FALSE, sanitized_error = ?, updated_at = CURRENT_TIMESTAMP
            WHERE status = 'PROCESSING'
              AND id IN (
                  SELECT revision_id
                  FROM ai_catalog.ai_ingestion_job
                  WHERE status = 'PROCESSING'
                    AND lease_expires_at <= ?
                    AND attempt_count >= ?
              )
            """,
            exhaustedError,
            Timestamp.from(now),
            maxAttempts
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_ingestion_job
            SET status = 'FAILED', lease_expires_at = NULL, claim_token = NULL,
                next_attempt_at = NULL, finished_at = CURRENT_TIMESTAMP,
                sanitized_error = ?, updated_at = CURRENT_TIMESTAMP
            WHERE status = 'PROCESSING' AND lease_expires_at <= ? AND attempt_count >= ?
            """,
            exhaustedError,
            Timestamp.from(now),
            maxAttempts
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_source_revision
            SET status = 'PENDING', sanitized_error = NULL, updated_at = CURRENT_TIMESTAMP
            WHERE status = 'PROCESSING'
              AND id IN (
                  SELECT revision_id
                  FROM ai_catalog.ai_ingestion_job
                  WHERE status = 'PROCESSING'
                    AND lease_expires_at <= ?
                    AND attempt_count < ?
              )
            """,
            Timestamp.from(now),
            maxAttempts
        );
        jdbcTemplate.update(
            """
            UPDATE ai_catalog.ai_ingestion_job
            SET status = 'PENDING', lease_expires_at = NULL, claim_token = NULL, next_attempt_at = NULL,
                finished_at = NULL, sanitized_error = NULL, updated_at = CURRENT_TIMESTAMP
            WHERE status = 'PROCESSING' AND lease_expires_at <= ? AND attempt_count < ?
            """,
            Timestamp.from(now),
            maxAttempts
        );
    }

    private void requireCurrentClaim(IngestionJob job, String claimToken) {
        if (claimToken == null || !claimToken.equals(job.claimToken())) {
            throw new SourceCatalogException(
                SourceCatalogException.Reason.CONFLICT,
                "El intento de ingesta ya no posee la revision"
            );
        }
    }

    private void requireUpdatedSource(String sourceId, int updated) {
        if (updated == 1) {
            return;
        }
        if (findSource(sourceId).isEmpty()) {
            throw notFound("Fuente no encontrada");
        }
        throw new SourceCatalogException(
            SourceCatalogException.Reason.CONFLICT,
            "La fuente fue modificada por otra operacion"
        );
    }

    private <T> Optional<T> optionalQuery(String sql, RowMapper<T> rowMapper, Object... args) {
        List<T> rows = jdbcTemplate.query(sql, rowMapper, args);
        return rows.stream().findFirst();
    }

    private static ControlledSource mapSource(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ControlledSource(
            resultSet.getString("id"),
            resultSet.getString("name"),
            resultSet.getString("description"),
            resultSet.getString("category"),
            SourceOriginType.valueOf(resultSet.getString("origin_type")),
            resultSet.getBoolean("enabled"),
            resultSet.getLong("created_by_user_id"),
            instant(resultSet, "created_at"),
            instant(resultSet, "updated_at"),
            resultSet.getLong("version"),
            resultSet.getString("program_id")
        );
    }

    private static SourceRevision mapRevision(ResultSet resultSet, int rowNumber) throws SQLException {
        int dimensions = resultSet.getInt("embedding_dimensions");
        Integer nullableDimensions;
        if (resultSet.wasNull()) {
            nullableDimensions = null;
        } else {
            nullableDimensions = dimensions;
        }
        return new SourceRevision(
            resultSet.getString("id"),
            resultSet.getString("source_id"),
            resultSet.getInt("revision_number"),
            resultSet.getString("checksum_sha256"),
            resultSet.getString("original_file_name"),
            resultSet.getString("detected_mime_type"),
            resultSet.getLong("size_bytes"),
            SourceRevisionStatus.valueOf(resultSet.getString("status")),
            resultSet.getString("sanitized_error"),
            resultSet.getString("embedding_model"),
            nullableDimensions,
            resultSet.getBoolean("active"),
            instant(resultSet, "created_at"),
            instant(resultSet, "updated_at"),
            nullableInstant(resultSet, "activated_at")
        );
    }

    private static IngestionJob mapJob(ResultSet resultSet, int rowNumber) throws SQLException {
        return new IngestionJob(
            resultSet.getString("id"),
            resultSet.getString("revision_id"),
            IngestionJobStatus.valueOf(resultSet.getString("status")),
            resultSet.getInt("attempt_count"),
            nullableInstant(resultSet, "next_attempt_at"),
            nullableInstant(resultSet, "lease_expires_at"),
            resultSet.getString("claim_token"),
            nullableInstant(resultSet, "started_at"),
            nullableInstant(resultSet, "finished_at"),
            resultSet.getString("sanitized_error"),
            instant(resultSet, "created_at"),
            instant(resultSet, "updated_at")
        );
    }

    private static Instant instant(ResultSet resultSet, String column) throws SQLException {
        return resultSet.getTimestamp(column).toInstant();
    }

    private static Instant nullableInstant(ResultSet resultSet, String column) throws SQLException {
        Timestamp timestamp = resultSet.getTimestamp(column);
        if (timestamp == null) {
            return null;
        } else {
            return timestamp.toInstant();
        }
    }

    private static Timestamp timestamp(Instant instant) {
        if (instant == null) {
            return null;
        } else {
            return Timestamp.from(instant);
        }
    }

    private static String normalizeError(String error) {
        String normalized = requireText(error, "sanitizedError").replace('\r', ' ').replace('\n', ' ');
        return normalized.substring(0, Math.min(normalized.length(), 1000));
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " es obligatorio");
        }
        return value.trim();
    }

    private static SourceCatalogException notFound(String message) {
        return new SourceCatalogException(SourceCatalogException.Reason.NOT_FOUND, message);
    }

    private static SourceCatalogException invalidState(String message) {
        return new SourceCatalogException(SourceCatalogException.Reason.INVALID_STATE, message);
    }
}
