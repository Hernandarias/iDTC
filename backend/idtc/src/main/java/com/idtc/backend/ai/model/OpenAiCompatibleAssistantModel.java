package com.idtc.backend.ai.model;

import com.idtc.backend.ai.config.AiHttpClients;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.RestClient;

public class OpenAiCompatibleAssistantModel {

    private final RestClient client;

    public OpenAiCompatibleAssistantModel() {
        this(null);
    }

    public OpenAiCompatibleAssistantModel(RestClient client) {
        this.client = client;
    }

    public AssistantModelResponse generate(
        AssistantModelRequest request,
        String model,
        String key,
        String baseUrl
    ) {
        List<Map<String, Object>> content = new ArrayList<>();
        content.add(Map.of("type", "text", "text", request.userMessage()));
        for (AssistantImage image : request.images()) {
            String url =
                "data:" + image.mimeType() + ";base64," + Base64.getEncoder().encodeToString(image.bytes());
            content.add(Map.of("type", "image_url", "image_url", Map.of("url", url)));
        }
        Object userContent;
        if (request.images().isEmpty()) {
            userContent = request.userMessage();
        } else {
            userContent = content;
        }
        RestClient activeClient;
        if (client == null) {
            activeClient = AiHttpClients.create(baseUrl);
        } else {
            activeClient = client;
        }
        Completion response = activeClient
            .post()
            .uri("/chat/completions")
            .header("Authorization", "Bearer " + key)
            .body(
                Map.of(
                    "model",
                    model,
                    "messages",
                    List.of(
                        Map.of("role", "system", "content", request.systemInstruction()),
                        Map.of("role", "user", "content", userContent)
                    )
                )
            )
            .retrieve()
            .body(Completion.class);
        if (
            response == null ||
            response.choices() == null ||
            response.choices().isEmpty() ||
            response.choices().getFirst().message() == null ||
            response.choices().getFirst().message().content() == null ||
            response.choices().getFirst().message().content().isBlank()
        ) {
            throw new IllegalStateException("El proveedor devolvió una respuesta vacía.");
        }
        return new AssistantModelResponse(response.choices().getFirst().message().content(), model);
    }

    private record Completion(List<Choice> choices) {}

    private record Choice(Message message) {}

    private record Message(String content) {}
}
