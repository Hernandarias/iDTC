package com.idtc.backend.ai.service;

import com.idtc.backend.ai.config.AiEmbeddingProfileService;
import com.idtc.backend.ai.config.ChatRoutingService;
import com.idtc.backend.ai.dto.AiModelTestResponse;
import com.idtc.backend.ai.dto.AiStatusResponse;
import com.idtc.backend.ai.model.AssistantModelRequest;
import com.idtc.backend.ai.model.AssistantModelResponse;
import com.idtc.backend.ai.model.SemanticIndexStatus;
import com.idtc.backend.ai.port.AssistantModel;
import com.idtc.backend.ai.port.VectorDatabaseProbe;
import com.idtc.backend.shared.api.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class AiDiagnosticsService {

    private static final String TEST_SYSTEM_INSTRUCTION =
        "You are a connectivity check. Follow the user instruction exactly and add nothing else.";
    private static final String PROMPT_SYSTEM_INSTRUCTION = "Follow the user instructions.";
    private static final String TEST_USER_MESSAGE = "Reply with exactly: OK";

    private final boolean enabled;
    private final ChatRoutingService routing;
    private final AiEmbeddingProfileService embeddings;
    private final String vectorProvider;
    private final ObjectProvider<AssistantModel> assistantModelProvider;
    private final ObjectProvider<VectorDatabaseProbe> vectorDatabaseProbeProvider;

    public AiDiagnosticsService(
        @Value("${app.ai.enabled}") boolean enabled,
        @Value("${app.ai.vector.provider}") String vectorProvider,
        ChatRoutingService routing,
        AiEmbeddingProfileService embeddings,
        ObjectProvider<AssistantModel> assistantModelProvider,
        ObjectProvider<VectorDatabaseProbe> vectorDatabaseProbeProvider
    ) {
        this.enabled = enabled;
        this.routing = routing;
        this.embeddings = embeddings;
        this.vectorProvider = vectorProvider;
        this.assistantModelProvider = assistantModelProvider;
        this.vectorDatabaseProbeProvider = vectorDatabaseProbeProvider;
    }

    public AiStatusResponse status() {
        VectorDatabaseProbe vectorDatabaseProbe = vectorDatabaseProbeProvider.getIfAvailable();
        SemanticIndexStatus vectorStatus;
        if (vectorDatabaseProbe == null) {
            vectorStatus = SemanticIndexStatus.unavailable();
        } else {
            vectorStatus = vectorDatabaseProbe.status();
        }
        return new AiStatusResponse(
            enabled,
            routing.routes(routing.activeModel().id()).getFirst().connectionType(),
            routing.activeModel().name(),
            embeddings.current().provider(),
            embeddings.current().model(),
            vectorProvider,
            vectorStatus.reachable(),
            vectorStatus.extensionVersion()
        );
    }

    public AiModelTestResponse testModel() {
        if (!enabled) {
            throw unavailable("AI_DISABLED", "La asistencia inteligente esta deshabilitada");
        }
        AssistantModel assistantModel = assistantModelProvider.getIfAvailable();
        if (assistantModel == null) {
            throw unavailable("AI_MODEL_UNAVAILABLE", "El proveedor de IA no esta configurado");
        }

        long startedAt = System.nanoTime();
        try {
            AssistantModelResponse response = assistantModel.generate(
                new AssistantModelRequest(TEST_SYSTEM_INSTRUCTION, TEST_USER_MESSAGE)
            );
            long latencyMs = (System.nanoTime() - startedAt) / 1_000_000;
            String status;
            if ("OK".equalsIgnoreCase(response.content().trim())) {
                status = "OK";
            } else {
                status = "UNEXPECTED_RESPONSE";
            }
            return new AiModelTestResponse(status, response.model(), latencyMs);
        } catch (RuntimeException exception) {
            throw unavailable("AI_MODEL_REQUEST_FAILED", "No se pudo completar la prueba del modelo");
        }
    }

    private ApiException unavailable(String code, String message) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, code, message);
    }

    public AiModelTestResponse promptModel(String prompt) {
        if (!enabled) {
            throw unavailable("AI_DISABLED", "La asistencia inteligente esta deshabilitada");
        }
        AssistantModel assistantModel = assistantModelProvider.getIfAvailable();
        if (assistantModel == null) {
            throw unavailable("AI_MODEL_UNAVAILABLE", "El proveedor de IA no esta configurado");
        }

        long startedAt = System.nanoTime();
        try {
            AssistantModelResponse response = assistantModel.generate(
                new AssistantModelRequest(PROMPT_SYSTEM_INSTRUCTION, prompt)
            );
            long latencyMs = (System.nanoTime() - startedAt) / 1_000_000;
            return new AiModelTestResponse(response.content(), response.model(), latencyMs);
        } catch (RuntimeException exception) {
            throw unavailable("AI_MODEL_REQUEST_FAILED", "No se pudo completar la prueba del modelo");
        }
    }
}
