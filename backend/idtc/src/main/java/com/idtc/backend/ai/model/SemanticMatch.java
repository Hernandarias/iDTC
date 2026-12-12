package com.idtc.backend.ai.model;

import java.util.Map;

public record SemanticMatch(String id, String content, Map<String, Object> metadata, Double score) {}
