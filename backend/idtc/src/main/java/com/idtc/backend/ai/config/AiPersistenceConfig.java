package com.idtc.backend.ai.config;

import com.idtc.backend.ai.catalog.jdbc.JdbcControlledSourceCatalog;
import com.idtc.backend.ai.catalog.jdbc.JdbcSourceArtifactStore;
import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import com.idtc.backend.ai.port.SemanticIndex;
import com.idtc.backend.ai.port.VectorDatabaseProbe;
import com.idtc.backend.ai.vector.PgVectorDatabaseProbe;
import com.idtc.backend.ai.vector.PgVectorSemanticIndex;
import com.idtc.backend.ai.vector.RoutingSemanticIndex;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@ConditionalOnProperty(prefix = "app.ai.vector", name = "provider", havingValue = "pgvector")
public class AiPersistenceConfig {

    @Bean(name = "aiDataSource", destroyMethod = "close")
    public HikariDataSource aiDataSource(
        @Value("${app.ai.vector.url}") String url,
        @Value("${app.ai.vector.username}") String username,
        @Value("${app.ai.vector.password}") String password,
        @Value("${app.ai.vector.connection-timeout-ms}") long connectionTimeoutMs
    ) {
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("AI_VECTOR_URL es obligatorio cuando PGvector esta habilitado");
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("idtc-ai-pgvector");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(5);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(Math.max(250, connectionTimeoutMs));
        return new HikariDataSource(config);
    }

    @Bean(name = "aiJdbcTemplate")
    public JdbcTemplate aiJdbcTemplate(@Qualifier("aiDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "aiTransactionManager")
    public PlatformTransactionManager aiTransactionManager(@Qualifier("aiDataSource") DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean(name = "aiSchemaInitialization")
    public InitializingBean aiSchemaInitialization(@Qualifier("aiDataSource") DataSource dataSource) {
        return aiLiquibase(dataSource, "ai-pgvector")::afterPropertiesSet;
    }

    public static SpringLiquibase aiLiquibase(DataSource dataSource, String context) {
        var liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setChangeLog("classpath:db/changelog/db.changelog-master.yaml");
        liquibase.setContexts(context);
        return liquibase;
    }

    @Bean(name = "onnxVectorStore")
    @DependsOn("aiSchemaInitialization")
    @ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
    public VectorStore onnxVectorStore(
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate,
        @Qualifier("onnxE5EmbeddingModel") EmbeddingModel embeddingModel,
        @Value("${app.ai.vector.schema}") String schema
    ) {
        return vectorStore(jdbcTemplate, embeddingModel, schema, EmbeddingProfile.ONNX_E5);
    }

    @Bean(name = "geminiVectorStore")
    @DependsOn("aiSchemaInitialization")
    @ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
    public VectorStore geminiVectorStore(
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate,
        @Qualifier("gemini2EmbeddingModel") EmbeddingModel embeddingModel,
        @Value("${app.ai.vector.schema}") String schema
    ) {
        return vectorStore(jdbcTemplate, embeddingModel, schema, EmbeddingProfile.GEMINI_2);
    }

    private VectorStore vectorStore(
        JdbcTemplate jdbcTemplate,
        EmbeddingModel embeddingModel,
        String schema,
        EmbeddingProfile profile
    ) {
        if (!"ai_vector".equals(schema)) {
            throw new IllegalStateException("El esquema vectorial requiere ai_vector.");
        }
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
            .schemaName(schema)
            .vectorTableName(profile.vectorTable())
            .idType(PgVectorStore.PgIdType.TEXT)
            .dimensions(profile.dimensions())
            .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
            .indexType(PgVectorStore.PgIndexType.HNSW)
            .initializeSchema(false)
            .vectorTableValidationsEnabled(true)
            .build();
    }

    @Bean(name = { "semanticIndex", "semanticIndexCleaner" })
    @ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
    public SemanticIndex semanticIndex(
        @Qualifier("onnxVectorStore") VectorStore onnx,
        @Qualifier("geminiVectorStore") VectorStore gemini,
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate,
        @Value("${app.ai.vector.schema}") String schema,
        AiEmbeddingProfileService profiles,
        ControlledSourceCatalog catalog
    ) {
        return new RoutingSemanticIndex(
            Map.of(
                EmbeddingProfile.ONNX_E5,
                new PgVectorSemanticIndex(onnx, jdbcTemplate, schema, EmbeddingProfile.ONNX_E5.vectorTable()),
                EmbeddingProfile.GEMINI_2,
                new PgVectorSemanticIndex(
                    gemini,
                    jdbcTemplate,
                    schema,
                    EmbeddingProfile.GEMINI_2.vectorTable()
                )
            ),
            profiles,
            catalog
        );
    }

    @Bean
    public VectorDatabaseProbe vectorDatabaseProbe(@Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate) {
        return new PgVectorDatabaseProbe(jdbcTemplate);
    }

    @Bean
    @DependsOn("aiSchemaInitialization")
    public ControlledSourceCatalog controlledSourceCatalog(
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {
        return new JdbcControlledSourceCatalog(jdbcTemplate);
    }

    @Bean
    @DependsOn("aiSchemaInitialization")
    public SourceArtifactStore sourceArtifactStore(
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate,
        @Value("${app.ai.catalog.max-artifact-bytes}") long maxArtifactBytes
    ) {
        return new JdbcSourceArtifactStore(jdbcTemplate, maxArtifactBytes);
    }
}
