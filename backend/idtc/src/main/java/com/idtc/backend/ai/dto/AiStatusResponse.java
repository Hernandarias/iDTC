package com.idtc.backend.ai.dto;

public record AiStatusResponse(
    boolean enabled,
    String chatProvider,
    String chatModel,
    String embeddingProvider,
    String embeddingModel,
    String vectorProvider,
    boolean vectorReachable,
    String vectorExtensionVersion
) {}
