package com.idtc.backend.ai.config;

import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.catalog.port.SourceArtifactStore;
import com.idtc.backend.ai.ingestion.port.SourceTextExtractor;
import com.idtc.backend.ai.ingestion.service.SourceIngestionPoller;
import com.idtc.backend.ai.ingestion.service.SourceIngestionService;
import com.idtc.backend.ai.port.SemanticIndex;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableScheduling
@ConditionalOnExpression(
    "${app.ai.enabled:false} && ('${app.ai.vector.provider:none}' == 'pgvector'" +
        " || '${app.ai.vector.provider:none}' == 'simple')" +
        " && '${app.ai.embedding.provider:none}' != 'none'"
)
public class AiIngestionConfig {

    @Bean(name = "aiIngestionExecutor")
    public ThreadPoolTaskExecutor aiIngestionExecutor(
        @Value("${app.ai.ingestion.concurrency}") int concurrency
    ) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("idtc-ai-ingestion-");
        executor.setCorePoolSize(concurrency);
        executor.setMaxPoolSize(concurrency);
        executor.setQueueCapacity(0);
        executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }

    @Bean
    public SourceIngestionService sourceIngestionService(
        ControlledSourceCatalog catalog,
        SourceArtifactStore artifactStore,
        SourceTextExtractor textExtractor,
        SemanticIndex semanticIndex,
        AiEmbeddingProfileService profiles,
        @Value("${app.ai.ingestion.chunk-size}") int chunkSize,
        @Value("${app.ai.ingestion.min-chunk-size-chars}") int minChunkSizeChars,
        @Value("${app.ai.ingestion.min-chunk-length-to-embed}") int minChunkLengthToEmbed,
        @Value("${app.ai.ingestion.max-chunks}") int maxChunks,
        @Value("${app.ai.ingestion.max-attempts}") int maxAttempts,
        @Value("${app.ai.ingestion.retry-delay-seconds}") long retryDelaySeconds
    ) {
        return new SourceIngestionService(
            catalog,
            artifactStore,
            textExtractor,
            semanticIndex,
            () -> {
                EmbeddingProfile profile = profiles.current();
                return new SourceIngestionService.EmbeddingSpec(profile.model(), profile.dimensions());
            },
            chunkSize,
            minChunkSizeChars,
            minChunkLengthToEmbed,
            maxChunks,
            maxAttempts,
            retryDelaySeconds
        );
    }

    @Bean
    public SourceIngestionPoller sourceIngestionPoller(
        ControlledSourceCatalog catalog,
        SourceIngestionService sourceIngestionService,
        ThreadPoolTaskExecutor aiIngestionExecutor,
        @Value("${app.ai.ingestion.concurrency}") int concurrency,
        @Value("${app.ai.ingestion.lease-seconds}") long leaseSeconds,
        @Value("${app.ai.ingestion.max-attempts}") int maxAttempts
    ) {
        return new SourceIngestionPoller(
            catalog,
            sourceIngestionService,
            aiIngestionExecutor,
            concurrency,
            leaseSeconds,
            maxAttempts
        );
    }
}
