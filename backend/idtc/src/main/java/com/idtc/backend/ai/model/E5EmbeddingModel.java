package com.idtc.backend.ai.model;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

//E5 requiere prefijos distintos para indexar documentos y para consultar;
public class E5EmbeddingModel implements EmbeddingModel {

    private final EmbeddingModel delegate;

    public E5EmbeddingModel(EmbeddingModel delegate) {
        this.delegate = delegate;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<String> prefixed = request
            .getInstructions()
            .stream()
            .map(text -> "query: " + text)
            .toList();
        return delegate.call(new EmbeddingRequest(prefixed, request.getOptions()));
    }

    @Override
    public float[] embed(Document document) {
        return delegate.embed("passage: " + getEmbeddingContent(document));
    }

    @Override
    public List<float[]> embed(
        List<Document> documents,
        EmbeddingOptions options,
        BatchingStrategy batchingStrategy
    ) {
        List<float[]> vectors = new ArrayList<>(documents.size());
        for (List<Document> batch : batchingStrategy.batch(documents)) {
            List<String> contents = batch
                .stream()
                .map(document -> "passage: " + getEmbeddingContent(document))
                .toList();
            delegate
                .call(new EmbeddingRequest(contents, options))
                .getResults()
                .forEach(result -> vectors.add(result.getOutput()));
        }
        return vectors;
    }

    @Override
    public int dimensions() {
        return 384;
    }
}
