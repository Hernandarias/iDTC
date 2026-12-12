package com.idtc.backend.ai.config;

import com.idtc.backend.ai.model.GeminiEmbeddingModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnExpression("${app.ai.enabled:false} && '${app.ai.vector.provider:none}' != 'none'")
public class GeminiEmbeddingConfig {

    @Bean(name = "gemini2EmbeddingModel")
    public EmbeddingModel geminiEmbeddingModel(
        @Value("${app.ai.gemini.native-base-url}") String baseUrl,
        ApiKeyPoolService keys
    ) {
        EmbeddingProfile profile = EmbeddingProfile.GEMINI_2;
        return new GeminiEmbeddingModel(
            baseUrl,
            () -> keys.nextKey("gemini", profile.model()),
            profile.model(),
            profile.dimensions()
        );
    }
}
