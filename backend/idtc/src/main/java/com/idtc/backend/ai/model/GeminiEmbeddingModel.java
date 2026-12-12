package com.idtc.backend.ai.model;

import com.idtc.backend.ai.config.AiHttpClients;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;
import org.springframework.web.client.RestClient;

public class GeminiEmbeddingModel implements EmbeddingModel {

    private static final int MAX_BATCH_SIZE = 100;
    private final RestClient client;
    private final String model;
    private final int dimensions;
    private final Supplier<String> apiKey;

    public GeminiEmbeddingModel(String baseUrl, String apiKey, String model, int dimensions) {
        this(baseUrl, () -> apiKey, model, dimensions);
    }

    public GeminiEmbeddingModel(String baseUrl, Supplier<String> apiKey, String model, int dimensions) {
        this(AiHttpClients.create(baseUrl), apiKey, model, dimensions);
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("La URL de Gemini es obligatoria.");
        }
    }

    public GeminiEmbeddingModel(RestClient client, Supplier<String> apiKey, String model, int dimensions) {
        if (client == null || apiKey == null || model == null || model.isBlank() || dimensions <= 0) {
            throw new IllegalArgumentException("La configuración de embeddings Gemini es inválida.");
        }
        this.client = client;
        this.apiKey = apiKey;
        this.model = model.trim();
        this.dimensions = dimensions;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<String> texts = request.getInstructions().stream().map(this::queryText).toList();
        List<float[]> vectors = embedTexts(texts);
        List<Embedding> result = new ArrayList<>(vectors.size());
        for (int index = 0; index < vectors.size(); index++) {
            result.add(new Embedding(vectors.get(index), index));
        }
        return new EmbeddingResponse(result, new EmbeddingResponseMetadata(model, null));
    }

    @Override
    public float[] embed(Document document) {
        return embedTexts(List.of(documentText(document))).getFirst();
    }

    @Override
    public List<float[]> embed(
        List<Document> documents,
        EmbeddingOptions options,
        BatchingStrategy batchingStrategy
    ) {
        List<float[]> result = new ArrayList<>(documents.size());
        for (List<Document> batch : batchingStrategy.batch(documents)) {
            result.addAll(embedTexts(batch.stream().map(this::documentText).toList()));
        }
        return result;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    private List<float[]> embedTexts(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int offset = 0; offset < texts.size(); offset += MAX_BATCH_SIZE) {
            List<String> batch = texts.subList(offset, Math.min(offset + MAX_BATCH_SIZE, texts.size()));
            List<Map<String, Object>> requests = batch
                .stream()
                .map(text ->
                    Map.<String, Object>of(
                        "model",
                        "models/" + model,
                        "content",
                        Map.of("parts", List.of(Map.of("text", text))),
                        "outputDimensionality",
                        dimensions
                    )
                )
                .toList();
            BatchResponse response = client
                .post()
                .uri("/models/{model}:batchEmbedContents", model)
                .header("x-goog-api-key", apiKey.get())
                .body(Map.of("requests", requests))
                .retrieve()
                .body(BatchResponse.class);
            if (
                response == null ||
                response.embeddings() == null ||
                response.embeddings().size() != batch.size()
            ) {
                throw new IllegalStateException("Gemini devolvió una cantidad inesperada de embeddings.");
            }
            for (ContentEmbedding item : response.embeddings()) {
                if (item.values() == null || item.values().length != dimensions) {
                    throw new IllegalStateException("Gemini devolvió dimensiones de embedding inválidas.");
                }
                vectors.add(item.values());
            }
        }
        return vectors;
    }

    private String queryText(String text) {
        if (model.equals("gemini-embedding-2")) {
            return "task: search result | query: " + text;
        }
        return text;
    }

    private String documentText(Document document) {
        String text = getEmbeddingContent(document);
        if (!model.equals("gemini-embedding-2")) {
            return text;
        }
        Object title = document.getMetadata().get("sourceName");
        String label;
        if (title instanceof String value && !value.isBlank()) {
            label = value;
        } else {
            label = "none";
        }
        return "title: " + label + " | text: " + text;
    }

    private record BatchResponse(List<ContentEmbedding> embeddings) {}

    private record ContentEmbedding(float[] values) {}
}
