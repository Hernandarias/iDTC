package com.idtc.backend.ai.config;

import com.idtc.backend.ai.catalog.model.SourceRevision;

//cada espacio de embeddings conserva un índice vectorial separado;
public enum EmbeddingProfile {
    ONNX_E5("onnx", "intfloat/multilingual-e5-small", 384, "vector_store_384"),
    GEMINI_2("gemini", "gemini-embedding-2", 1536, "vector_store");

    private final String provider;
    private final String model;
    private final int dimensions;
    private final String vectorTable;

    EmbeddingProfile(String provider, String model, int dimensions, String vectorTable) {
        this.provider = provider;
        this.model = model;
        this.dimensions = dimensions;
        this.vectorTable = vectorTable;
    }

    public String provider() {
        return provider;
    }

    public String model() {
        return model;
    }

    public int dimensions() {
        return dimensions;
    }

    public String vectorTable() {
        return vectorTable;
    }

    public static EmbeddingProfile forRevision(SourceRevision revision) {
        for (EmbeddingProfile profile : values()) {
            if (
                profile.model.equals(revision.embeddingModel()) &&
                revision.embeddingDimensions() != null &&
                profile.dimensions == revision.embeddingDimensions()
            ) {
                return profile;
            }
        }
        return null;
    }
}
