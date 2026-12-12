package com.idtc.backend.ai.vector;

import com.idtc.backend.ai.model.SemanticIndexStatus;
import com.idtc.backend.ai.port.VectorDatabaseProbe;
import org.springframework.jdbc.core.JdbcTemplate;

public class PgVectorDatabaseProbe implements VectorDatabaseProbe {

    private final JdbcTemplate jdbcTemplate;

    public PgVectorDatabaseProbe(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public SemanticIndexStatus status() {
        try {
            String version = jdbcTemplate.queryForObject(
                "select extversion from pg_extension where extname = 'vector'",
                String.class
            );
            return new SemanticIndexStatus(version != null, version);
        } catch (RuntimeException exception) {
            return SemanticIndexStatus.unavailable();
        }
    }
}
