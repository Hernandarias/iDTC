package com.idtc.backend.ai.config;

import com.idtc.backend.ai.model.AssistantModelRequest;
import com.idtc.backend.ai.model.AssistantModelResponse;
import com.idtc.backend.ai.model.GeminiAssistantModel;
import com.idtc.backend.ai.model.OpenAiCompatibleAssistantModel;
import com.idtc.backend.ai.port.AssistantModel;
import com.idtc.backend.shared.api.ApiException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

public class RoutedAssistantModel implements AssistantModel {

    private static final Logger log = LoggerFactory.getLogger(RoutedAssistantModel.class);
    private final ChatRoutingService routing;
    private final ApiKeyPoolService keys;
    private final Map<UUID, Instant> keyCooldowns = new ConcurrentHashMap<>();

    public RoutedAssistantModel(ChatRoutingService routing, ApiKeyPoolService keys) {
        this.routing = routing;
        this.keys = keys;
    }

    @Override
    public AssistantModelResponse generate(AssistantModelRequest request) {
        ChatRoutingService.ChatModel active = routing.activeModel();
        List<ChatRoutingService.Route> routes = routing.routes(active.id());
        RuntimeException lastFailure = null;
        boolean quotaCooldown = false;
        for (ChatRoutingService.Route route : routes) {
            List<ApiKeyPoolService.KeyCandidate> candidates = keys.candidates(route.providerId());
            if (candidates.isEmpty()) {
                continue;
            }
            for (ApiKeyPoolService.KeyCandidate candidate : candidates) {
                if (
                    candidate.id() != null &&
                    keyCooldowns.getOrDefault(candidate.id(), Instant.EPOCH).isAfter(Instant.now())
                ) {
                    quotaCooldown = true;
                    continue;
                }
                try {
                    keys.recordUse(candidate, route.providerModel());
                    if ("GEMINI".equals(route.connectionType())) {
                        return new GeminiAssistantModel(
                            routing.endpoint(routing.provider(route.providerId()))
                        ).generate(request, route.providerModel(), candidate.value());
                    }
                    return new OpenAiCompatibleAssistantModel().generate(
                        request,
                        route.providerModel(),
                        candidate.value(),
                        route.baseUrl()
                    );
                } catch (RestClientResponseException exception) {
                    lastFailure = exception;
                    int status = exception.getStatusCode().value();
                    log.warn("La ruta de chat {} respondió HTTP {}", route.providerName(), status);
                    if (status == 401 || status == 403) {
                        continue;
                    }
                    if (status == 429) {
                        if (candidate.id() != null) {
                            keyCooldowns.put(candidate.id(), Instant.now().plusSeconds(60));
                        }
                        continue;
                    }
                    if (status == 408 || status >= 500) {
                        continue;
                    }
                    throw exception;
                } catch (ResourceAccessException exception) {
                    lastFailure = exception;
                    log.warn("La ruta de chat {} no respondió a tiempo", route.providerName());
                    continue;
                } catch (RestClientException | IllegalStateException exception) {
                    lastFailure = exception;
                    log.warn("La ruta de chat {} no devolvió una respuesta utilizable", route.providerName());
                    continue;
                }
            }
        }
        if (lastFailure != null) {
            throw lastFailure;
        }
        if (quotaCooldown) {
            throw new ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "AI_PROVIDER_QUOTA",
                "Se alcanzó el límite del proveedor. Intentá más tarde."
            );
        }
        throw new ApiException(
            HttpStatus.SERVICE_UNAVAILABLE,
            "AI_NO_API_KEYS",
            "No hay rutas de chat disponibles con claves habilitadas."
        );
    }
}
