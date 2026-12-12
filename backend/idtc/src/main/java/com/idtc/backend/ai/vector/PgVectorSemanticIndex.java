package com.idtc.backend.ai.vector;

import com.idtc.backend.ai.model.SemanticDocument;
import com.idtc.backend.ai.model.SemanticMatch;
import com.idtc.backend.ai.model.SemanticQuery;
import com.idtc.backend.ai.port.SemanticIndex;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.jdbc.core.JdbcTemplate;

public class PgVectorSemanticIndex implements SemanticIndex {

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    private final String qualifiedTable;

    public PgVectorSemanticIndex(
        VectorStore vectorStore,
        JdbcTemplate jdbcTemplate,
        String schema,
        String table
    ) {
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
        this.qualifiedTable = identifier(schema) + "." + identifier(table);
    }

    @Override
    public void upsert(List<SemanticDocument> documents) {
        vectorStore.add(
            documents
                .stream()
                .map(document -> new Document(document.id(), document.content(), document.metadata()))
                .toList()
        );
    }

    @Override
    public List<SemanticMatch> search(SemanticQuery query) {
        SearchRequest.Builder request = SearchRequest.builder()
            .query(query.text())
            .topK(query.topK())
            .similarityThreshold(query.similarityThreshold());
        if (!query.allowedRevisionIds().isEmpty()) {
            var filter = new FilterExpressionBuilder()
                .in(
                    "revisionId",
                    query
                        .allowedRevisionIds()
                        .stream()
                        .map(value -> (Object) value)
                        .toList()
                )
                .build();
            request.filterExpression(filter);
        }
        return vectorStore
            .similaritySearch(request.build())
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
            "SELECT COUNT(*) FROM " +
                qualifiedTable +
                " WHERE metadata ->> 'revisionId' = ? AND metadata ->> 'revisionChecksum' = ?",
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
        var expression = new FilterExpressionBuilder().eq("sourceId", sourceId).build();
        vectorStore.delete(expression);
    }

    @Override
    public void deleteByRevision(String revisionId) {
        var expression = new FilterExpressionBuilder().eq("revisionId", revisionId).build();
        vectorStore.delete(expression);
    }

    private static String identifier(String value) {
        if (value == null || !value.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalArgumentException("Identificador SQL invalido");
        }
        return value;
    }
}
