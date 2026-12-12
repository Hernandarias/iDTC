package com.idtc.backend.ai.catalog.jdbc;

import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceCatalogException;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

public class JdbcSourceArtifactStore implements SourceArtifactStore {

    private final JdbcTemplate jdbcTemplate;
    private final long maxArtifactBytes;

    public JdbcSourceArtifactStore(JdbcTemplate jdbcTemplate, long maxArtifactBytes) {
        if (maxArtifactBytes <= 0) {
            throw new IllegalArgumentException("maxArtifactBytes debe ser positivo");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.maxArtifactBytes = maxArtifactBytes;
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public void store(SourceArtifact artifact) {
        byte[] content = artifact.content();
        if (content.length > maxArtifactBytes) {
            throw invalidState("El artefacto supera el limite configurado");
        }
        List<ArtifactExpectation> expectations = jdbcTemplate.query(
            """
            SELECT size_bytes, checksum_sha256
            FROM ai_catalog.ai_source_revision WHERE id = ? FOR UPDATE
            """,
            (resultSet, rowNumber) ->
                new ArtifactExpectation(
                    resultSet.getLong("size_bytes"),
                    resultSet.getString("checksum_sha256")
                ),
            artifact.revisionId()
        );
        ArtifactExpectation expectation = expectations
            .stream()
            .findFirst()
            .orElseThrow(() ->
                new SourceCatalogException(SourceCatalogException.Reason.NOT_FOUND, "Revision no encontrada")
            );
        if (expectation.sizeBytes() != content.length || !expectation.checksum().equals(sha256(content))) {
            throw invalidState("El artefacto no coincide con el tamanio y checksum de la revision");
        }
        try {
            jdbcTemplate.update(
                """
                INSERT INTO ai_catalog.ai_source_artifact (revision_id, content) VALUES (?, ?)
                """,
                artifact.revisionId(),
                content
            );
        } catch (DuplicateKeyException exception) {
            throw new SourceCatalogException(
                SourceCatalogException.Reason.CONFLICT,
                "La revision ya tiene un artefacto almacenado"
            );
        }
    }

    @Override
    public Optional<SourceArtifact> find(String revisionId) {
        return jdbcTemplate
            .query(
                """
                SELECT content FROM ai_catalog.ai_source_artifact WHERE revision_id = ?
                """,
                (resultSet, rowNumber) -> new SourceArtifact(revisionId, resultSet.getBytes("content")),
                revisionId
            )
            .stream()
            .findFirst();
    }

    @Override
    @Transactional(transactionManager = "aiTransactionManager")
    public void delete(String revisionId) {
        jdbcTemplate.update(
            """
            DELETE FROM ai_catalog.ai_source_artifact WHERE revision_id = ?
            """,
            revisionId
        );
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no esta disponible", exception);
        }
    }

    private static SourceCatalogException invalidState(String message) {
        return new SourceCatalogException(SourceCatalogException.Reason.INVALID_STATE, message);
    }

    private record ArtifactExpectation(long sizeBytes, String checksum) {}
}
