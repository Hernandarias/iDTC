package com.idtc.backend.ai.config;

import com.idtc.backend.ai.model.E5EmbeddingModel;
import java.util.Map;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnExpression("${app.ai.enabled:false} && '${app.ai.vector.provider:none}' != 'none'")
public class OnnxEmbeddingConfig {

    @Bean(name = "onnxE5EmbeddingModel")
    public EmbeddingModel onnxEmbeddingModel(
        @Value("${app.ai.embedding.onnx.model-uri}") String modelUri,
        @Value("${app.ai.embedding.onnx.tokenizer-uri}") String tokenizerUri,
        @Value("${app.ai.embedding.onnx.cache-directory:./data/onnx-cache}") String cacheDirectory
    ) throws Exception {
        TransformersEmbeddingModel model = new TransformersEmbeddingModel();
        model.setModelResource(modelUri);
        model.setTokenizerResource(tokenizerUri);
        model.setResourceCacheDirectory(cacheDirectory);
        model.setTokenizerOptions(Map.of("padding", "true"));
        model.afterPropertiesSet();
        return new E5EmbeddingModel(model);
    }
}
