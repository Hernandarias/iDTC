package com.idtc.backend.ai.vector;

import com.idtc.backend.ai.model.SemanticDocument;
import com.idtc.backend.ai.model.SemanticMatch;
import com.idtc.backend.ai.model.SemanticQuery;
import com.idtc.backend.ai.port.SemanticIndex;
import com.idtc.backend.ai.port.SemanticIndexCleaner;
import java.util.List;
import java.util.Map;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.jdbc.core.JdbcTemplate;

public class SimpleVectorSemanticIndex implements SemanticIndex, SemanticIndexCleaner {

    private final FileBackedSimpleVectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;

    public SimpleVectorSemanticIndex(FileBackedSimpleVectorStore vectorStore, JdbcTemplate jdbcTemplate) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void upsert(List<SemanticDocument> documents) {
        vectorStore.add(
            documents
                .stream()
                .map(document -> new Document(document.id(), document.content(), document.metadata()))
                .toList()
        );
        for (SemanticDocument document : documents) {
            Map<String, Object> metadata = document.metadata();
            jdbcTemplate.update("DELETE FROM ai_catalog.ai_vector_chunk WHERE id = ?", document.id());
            jdbcTemplate.update(
                """
                INSERT INTO ai_catalog.ai_vector_chunk
                    (id, source_id, revision_id, revision_checksum) VALUES (?, ?, ?, ?)
                """,
                document.id(),
                metadataValue(metadata, "sourceId"),
                metadataValue(metadata, "revisionId"),
                metadataValue(metadata, "revisionChecksum")
            );
        }
    }

    @Override
    public List<SemanticMatch> search(SemanticQuery query) {
        SearchRequest.Builder request = SearchRequest.builder()
            .query(query.text())
            .topK(query.topK())
            .similarityThreshold(query.similarityThreshold());
        if (!query.allowedRevisionIds().isEmpty()) {
            request.filterExpression(
                new FilterExpressionBuilder()
                    .in(
                        "revisionId",
                        query
                            .allowedRevisionIds()
                            .stream()
                            .map(value -> (Object) value)
                            .toList()
                    )
                    .build()
            );
        }
        return vectorStore
            .search(request.build())
            .stream()
            .map(document ->
                new SemanticMatch(
                    document.getId(),
                    document.getText(),
                    document.getMetadata(),
                    document.getScore()
                )
            )
            .toList();
    }

    @Override
    public long countByRevision(String revisionId, String revisionChecksum) {
        Long count = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*) FROM ai_catalog.ai_vector_chunk
            WHERE revision_id = ? AND revision_checksum = ?
            """,
            Long.class,
            revisionId,
            revisionChecksum
        );
        if (count == null) {
            return 0;
        } else {
            return count;
        }
    }

    @Override
    public void deleteBySource(String sourceId) {
        vectorStore.delete(new FilterExpressionBuilder().eq("sourceId", sourceId).build());
        jdbcTemplate.update("DELETE FROM ai_catalog.ai_vector_chunk WHERE source_id = ?", sourceId);
    }

    @Override
    public void deleteByRevision(String revisionId) {
        vectorStore.delete(new FilterExpressionBuilder().eq("revisionId", revisionId).build());
        jdbcTemplate.update("DELETE FROM ai_catalog.ai_vector_chunk WHERE revision_id = ?", revisionId);
    }

    private String metadataValue(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("Falta metadata vectorial: " + key);
        }
        return text;
    }
}
