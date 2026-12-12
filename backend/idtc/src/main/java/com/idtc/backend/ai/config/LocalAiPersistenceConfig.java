package com.idtc.backend.ai.config;

import com.idtc.backend.ai.catalog.jdbc.JdbcControlledSourceCatalog;
import com.idtc.backend.ai.catalog.jdbc.JdbcSourceArtifactStore;
import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import com.idtc.backend.ai.model.SemanticIndexStatus;
import com.idtc.backend.ai.port.SemanticIndex;
import com.idtc.backend.ai.port.VectorDatabaseProbe;
import com.idtc.backend.ai.vector.FileBackedSimpleVectorStore;
import com.idtc.backend.ai.vector.RoutingSemanticIndex;
import com.idtc.backend.ai.vector.SimpleVectorSemanticIndex;
import java.nio.file.Path;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@ConditionalOnProperty(prefix = "app.ai.vector", name = "provider", havingValue = "simple")
public class LocalAiPersistenceConfig {

    @Bean(name = "aiJdbcTemplate")
    public JdbcTemplate aiJdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "aiTransactionManager")
    public PlatformTransactionManager aiTransactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean(name = "onnxVectorStore")
    @ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
    public FileBackedSimpleVectorStore onnxVectorStore(
        @Qualifier("onnxE5EmbeddingModel") EmbeddingModel embeddingModel,
        @Value("${app.ai.vector.index-path}") String indexPath
    ) {
        return new FileBackedSimpleVectorStore(embeddingModel, Path.of(indexPath));
    }

    @Bean(name = "geminiVectorStore")
    @ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
    public FileBackedSimpleVectorStore geminiVectorStore(
        @Qualifier("gemini2EmbeddingModel") EmbeddingModel embeddingModel,
        @Value("${app.ai.vector.index-path}") String indexPath
    ) {
        return new FileBackedSimpleVectorStore(embeddingModel, Path.of(indexPath + ".gemini"));
    }

    @Bean(name = { "semanticIndex", "semanticIndexCleaner" })
    @ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
    public SemanticIndex localSemanticIndex(
        @Qualifier("onnxVectorStore") FileBackedSimpleVectorStore onnx,
        @Qualifier("geminiVectorStore") FileBackedSimpleVectorStore gemini,
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate,
        AiEmbeddingProfileService profiles,
        ControlledSourceCatalog catalog
    ) {
        return new RoutingSemanticIndex(
            Map.of(
                EmbeddingProfile.ONNX_E5,
                new SimpleVectorSemanticIndex(onnx, jdbcTemplate),
                EmbeddingProfile.GEMINI_2,
                new SimpleVectorSemanticIndex(gemini, jdbcTemplate)
            ),
            profiles,
            catalog
        );
    }

    @Bean
    public VectorDatabaseProbe vectorDatabaseProbe() {
        return () -> new SemanticIndexStatus(true, "archivo local");
    }

    @Bean
    @DependsOnDatabaseInitialization
    public ControlledSourceCatalog controlledSourceCatalog(
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate
    ) {
        return new JdbcControlledSourceCatalog(jdbcTemplate);
    }

    @Bean
    @DependsOnDatabaseInitialization
    public SourceArtifactStore sourceArtifactStore(
        @Qualifier("aiJdbcTemplate") JdbcTemplate jdbcTemplate,
        @Value("${app.ai.catalog.max-artifact-bytes}") long maxArtifactBytes
    ) {
        return new JdbcSourceArtifactStore(jdbcTemplate, maxArtifactBytes);
    }
}
