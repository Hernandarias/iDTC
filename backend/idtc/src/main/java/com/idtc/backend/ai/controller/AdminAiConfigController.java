package com.idtc.backend.ai.controller;

import com.idtc.backend.ai.config.AiEmbeddingAdministrationService;
import com.idtc.backend.ai.config.AiModelProbeService;
import com.idtc.backend.ai.config.AiSettingsService;
import com.idtc.backend.ai.config.ApiKeyPoolService;
import com.idtc.backend.ai.config.ChatRoutingService;
import com.idtc.backend.shared.api.ApiException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("admin/ai")
public class AdminAiConfigController {

    private final AiSettingsService settings;
    private final ApiKeyPoolService keys;
    private final AiModelProbeService probe;
    private final ObjectProvider<AiEmbeddingAdministrationService> embeddings;
    private final ChatRoutingService routing;

    public AdminAiConfigController(
        AiSettingsService settings,
        ApiKeyPoolService keys,
        AiModelProbeService probe,
        ObjectProvider<AiEmbeddingAdministrationService> embeddings,
        ChatRoutingService routing
    ) {
        this.settings = settings;
        this.keys = keys;
        this.probe = probe;
        this.embeddings = embeddings;
        this.routing = routing;
    }

    @GetMapping("/config")
    public Map<String, String> config() {
        return settings.current();
    }

    @PatchMapping("/config")
    public Map<String, String> update(@RequestBody Map<String, String> changes) {
        return settings.update(changes);
    }

    @GetMapping("/chat/providers")
    public List<ChatRoutingService.Provider> providers() {
        return routing.providers();
    }

    @PostMapping("/chat/providers")
    public ChatRoutingService.Provider addProvider(@RequestBody ChatRoutingService.ProviderInput input) {
        return routing.addProvider(input);
    }

    @PatchMapping("/chat/providers/{id}")
    public ChatRoutingService.Provider updateProvider(
        @PathVariable UUID id,
        @RequestBody ChatRoutingService.ProviderInput input
    ) {
        return routing.updateProvider(id, input);
    }

    @DeleteMapping("/chat/providers/{id}")
    public void deleteProvider(@PathVariable UUID id) {
        routing.deleteProvider(id);
    }

    @GetMapping("/chat/models")
    public List<ChatRoutingService.ChatModel> models() {
        return routing.models();
    }

    @PostMapping("/chat/models")
    public ChatRoutingService.ChatModel addModel(@RequestBody ModelNameRequest request) {
        return routing.addModel(request.name());
    }

    @PatchMapping("/chat/models/{id}")
    public ChatRoutingService.ChatModel renameModel(
        @PathVariable UUID id,
        @RequestBody ModelNameRequest request
    ) {
        return routing.renameModel(id, request.name());
    }

    @PostMapping("/chat/models/{id}/activate")
    public void activateModel(@PathVariable UUID id) {
        routing.activate(id);
    }

    @DeleteMapping("/chat/models/{id}")
    public void deleteModel(@PathVariable UUID id) {
        routing.deleteModel(id);
    }

    @GetMapping("/chat/models/{id}/routes")
    public List<ChatRoutingService.Route> routes(@PathVariable UUID id) {
        return routing.routes(id);
    }

    @PutMapping("/chat/models/{id}/routes")
    public List<ChatRoutingService.Route> routes(
        @PathVariable UUID id,
        @RequestBody List<ChatRoutingService.RouteInput> routes
    ) {
        return routing.replaceRoutes(id, routes);
    }

    @PostMapping("/chat/test-model")
    public AiModelProbeService.ProbeResult testModel() {
        return probe.test();
    }

    @GetMapping("/embedding")
    public AiEmbeddingAdministrationService.Status embedding() {
        AiEmbeddingAdministrationService service = embeddings.getIfAvailable();
        if (service == null) {
            return new AiEmbeddingAdministrationService.Status("none", "none", "none", 0, false, 0, 0, 0);
        }
        return service.status();
    }

    @PostMapping("/embedding/reindex")
    public AiEmbeddingAdministrationService.ReindexResult reindex() {
        AiEmbeddingAdministrationService service = embeddings.getIfAvailable();
        if (service == null) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_DISABLED",
                "La indexación de IA no está habilitada."
            );
        }
        return service.reindex();
    }

    @PostMapping("/embedding/select")
    public AiEmbeddingAdministrationService.ReindexResult selectEmbedding(
        @RequestBody EmbeddingSelection request
    ) {
        AiEmbeddingAdministrationService service = embeddings.getIfAvailable();
        if (service == null) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_DISABLED",
                "La indexación de IA no está habilitada."
            );
        }
        return service.select(request.profile());
    }

    @GetMapping("/keys")
    public List<ApiKeyPoolService.KeyInfo> keys() {
        return keys.list();
    }

    @GetMapping("/keys/usage")
    public ApiKeyPoolService.UsageHistory keyUsage(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return keys.usage(from, to);
    }

    @PostMapping("/keys")
    public ApiKeyPoolService.KeyInfo addKey(@RequestBody AddKeyRequest request) {
        return keys.add(request.label(), request.providerId(), request.apiKey());
    }

    @PostMapping("/keys/test")
    public void testKey(@RequestBody TestKeyRequest request) {
        keys.testKey(request.providerId(), request.apiKey(), request.model());
    }

    @PatchMapping("/keys/{id}")
    public void setKeyEnabled(@PathVariable UUID id, @RequestBody KeyStateRequest request) {
        keys.setEnabled(id, request.enabled());
    }

    @DeleteMapping("/keys/{id}")
    public void deleteKey(@PathVariable UUID id) {
        keys.delete(id);
    }

    public record AddKeyRequest(String label, UUID providerId, String apiKey) {}

    public record KeyStateRequest(boolean enabled) {}

    public record TestKeyRequest(UUID providerId, String apiKey, String model) {}

    public record ModelNameRequest(String name) {}

    public record EmbeddingSelection(String profile) {}
}
