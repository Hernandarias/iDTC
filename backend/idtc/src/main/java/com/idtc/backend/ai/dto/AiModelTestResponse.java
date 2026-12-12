package com.idtc.backend.ai.dto;

public record AiModelTestResponse(String status, String model, long latencyMs) {}
