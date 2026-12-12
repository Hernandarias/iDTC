package com.idtc.backend.ai.model;

import com.idtc.backend.ai.config.AiHttpClients;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.RestClient;

public class GeminiAssistantModel {

    private final RestClient client;

    public GeminiAssistantModel(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Falta la URL de Gemini.");
        }
        this.client = AiHttpClients.create(baseUrl);
    }

    public GeminiAssistantModel(RestClient client) {
        this.client = client;
    }

    public AssistantModelResponse generate(AssistantModelRequest request, String model, String key) {
        List<Map<String, Object>> parts = new ArrayList<>();
        for (AssistantImage image : request.images()) {
            parts.add(
                Map.of(
                    "inlineData",
                    Map.of(
                        "mimeType",
                        image.mimeType(),
                        "data",
                        Base64.getEncoder().encodeToString(image.bytes())
                    )
                )
            );
        }
        parts.add(Map.of("text", request.userMessage()));
        GenerateContentResponse response = client
            .post()
            .uri("/models/{model}:generateContent", model)
            .header("x-goog-api-key", key)
            .body(
                Map.of(
                    "systemInstruction",
                    Map.of("parts", List.of(Map.of("text", request.systemInstruction()))),
                    "contents",
                    List.of(Map.of("role", "user", "parts", parts))
                )
            )
            .retrieve()
            .body(GenerateContentResponse.class);
        if (
            response == null ||
            response.candidates() == null ||
            response.candidates().isEmpty() ||
            response.candidates().getFirst().content() == null ||
            response.candidates().getFirst().content().parts() == null
        ) {
            throw new IllegalStateException("Gemini devolvió una respuesta vacía.");
        }
        String answer = response
            .candidates()
            .getFirst()
            .content()
            .parts()
            .stream()
            .filter(part -> !Boolean.TRUE.equals(part.thought()))
            .map(Part::text)
            .filter(text -> text != null && !text.isBlank())
            .reduce((first, second) -> first + "\n" + second)
            .orElse("");
        if (answer.isBlank()) {
            throw new IllegalStateException("Gemini devolvió una respuesta sin texto.");
        }
        return new AssistantModelResponse(answer, model);
    }

    private record GenerateContentResponse(List<Candidate> candidates) {}

    private record Candidate(Content content) {}

    private record Content(List<Part> parts) {}

    private record Part(String text, Boolean thought) {}
}
