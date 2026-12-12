package com.idtc.backend.ai.prompt;

import java.time.Instant;
import java.util.UUID;

public record PromptVersion(
    UUID id,
    PromptMode mode,
    String language,
    int versionNumber,
    String content,
    String status,
    Instant createdAt,
    Instant publishedAt
) {}
