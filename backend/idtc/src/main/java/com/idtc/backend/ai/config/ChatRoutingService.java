package com.idtc.backend.ai.config;

import com.idtc.backend.shared.api.ApiException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatRoutingService {

    public static final UUID GOOGLE_PROVIDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000201");
    public static final UUID COMPATIBLE_PROVIDER_ID = UUID.fromString("00000000-0000-0000-0000-000000000202");
    private final JdbcTemplate jdbc;
    private final AiSettingsService settings;
    private final String nativeGeminiUrl;

    public ChatRoutingService(
        JdbcTemplate jdbc,
        AiSettingsService settings,
        @Value("${app.ai.gemini.native-base-url}") String nativeGeminiUrl
    ) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.nativeGeminiUrl = nativeGeminiUrl;
    }

    public List<Provider> providers() {
        return jdbc.query(
            "SELECT id, name, connection_type, base_url FROM ai_chat_provider ORDER BY name",
            (row, index) ->
                new Provider(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getString(3),
                    row.getString(4)
                )
        );
    }

    public Provider provider(UUID id) {
        return providers()
            .stream()
            .filter(item -> item.id().equals(id))
            .findFirst()
            .orElseThrow(() -> invalid(HttpStatus.NOT_FOUND, "No se encontró el proveedor."));
    }

    public Provider addProvider(ProviderInput input) {
        ProviderInput valid = validate(input);
        UUID id = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO ai_chat_provider(id, name, connection_type, base_url) VALUES (?, ?, ?, ?)",
            id,
            valid.name(),
            valid.connectionType(),
            valid.baseUrl()
        );
        return provider(id);
    }

    public Provider updateProvider(UUID id, ProviderInput input) {
        Provider previous = provider(id);
        ProviderInput valid = validate(input);
        if (GOOGLE_PROVIDER_ID.equals(id) && !"GEMINI".equals(valid.connectionType())) {
            throw invalid(
                HttpStatus.BAD_REQUEST,
                "La conexión de Google usada por embeddings debe seguir siendo nativa."
            );
        }
        if (
            !previous.connectionType().equals(valid.connectionType()) ||
            !Objects.equals(previous.baseUrl(), valid.baseUrl())
        ) {
            Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_api_key WHERE provider_id = ?",
                Integer.class,
                id
            );
            if (count != null && count > 0) {
                throw invalid(HttpStatus.CONFLICT, "Quitá las claves antes de cambiar la conexión o la URL.");
            }
        }
        jdbc.update(
            "UPDATE ai_chat_provider SET name = ?, connection_type = ?, base_url = ? WHERE id = ?",
            valid.name(),
            valid.connectionType(),
            valid.baseUrl(),
            id
        );
        return provider(id);
    }

    @Transactional
    public void deleteProvider(UUID id) {
        provider(id);
        Integer routes = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_chat_model_route WHERE provider_id = ?",
            Integer.class,
            id
        );
        Integer keys = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_api_key WHERE provider_id = ?",
            Integer.class,
            id
        );
        if ((routes != null && routes > 0) || (keys != null && keys > 0) || GOOGLE_PROVIDER_ID.equals(id)) {
            throw invalid(HttpStatus.CONFLICT, "Quitá sus rutas y claves antes de eliminar el proveedor.");
        }
        jdbc.update("DELETE FROM ai_chat_provider WHERE id = ?", id);
    }

    public List<ChatModel> models() {
        return jdbc.query(
            "SELECT id, name, active FROM ai_chat_model ORDER BY active DESC, name",
            (row, index) -> new ChatModel(row.getObject(1, UUID.class), row.getString(2), row.getBoolean(3))
        );
    }

    public ChatModel activeModel() {
        return models()
            .stream()
            .filter(ChatModel::active)
            .findFirst()
            .orElseThrow(() -> invalid(HttpStatus.SERVICE_UNAVAILABLE, "No hay un modelo de chat activo."));
    }

    public ChatModel addModel(String name) {
        String valid = validateName(name);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO ai_chat_model(id, name, active) VALUES (?, ?, false)", id, valid);
        return model(id);
    }

    public ChatModel renameModel(UUID id, String name) {
        model(id);
        jdbc.update("UPDATE ai_chat_model SET name = ? WHERE id = ?", validateName(name), id);
        return model(id);
    }

    @Transactional
    public void activate(UUID id) {
        model(id);
        if (routes(id).isEmpty()) {
            throw invalid(HttpStatus.BAD_REQUEST, "Agregá una ruta antes de activar el modelo.");
        }
        jdbc.query("SELECT id FROM ai_chat_model ORDER BY id FOR UPDATE", row -> {});
        jdbc.update("UPDATE ai_chat_model SET active = false WHERE active = true");
        jdbc.update("UPDATE ai_chat_model SET active = true WHERE id = ?", id);
    }

    @Transactional
    public void deleteModel(UUID id) {
        if (model(id).active()) {
            throw invalid(HttpStatus.CONFLICT, "Activá otro modelo antes de eliminar este.");
        }
        jdbc.update("DELETE FROM ai_chat_model_route WHERE model_id = ?", id);
        jdbc.update("DELETE FROM ai_chat_model WHERE id = ?", id);
    }

    public List<Route> routes(UUID modelId) {
        model(modelId);
        return jdbc.query(
            "SELECT r.id, r.model_id, r.provider_id, r.provider_model, r.priority," +
                " p.name, p.connection_type, p.base_url FROM ai_chat_model_route r" +
                " JOIN ai_chat_provider p ON p.id = r.provider_id" +
                " WHERE r.model_id = ? ORDER BY r.priority",
            (row, index) ->
                new Route(
                    row.getObject(1, UUID.class),
                    row.getObject(2, UUID.class),
                    row.getObject(3, UUID.class),
                    row.getString(4),
                    row.getInt(5),
                    row.getString(6),
                    row.getString(7),
                    row.getString(8)
                ),
            modelId
        );
    }

    @Transactional
    public List<Route> replaceRoutes(UUID modelId, List<RouteInput> input) {
        model(modelId);
        if (input == null || input.isEmpty() || input.size() > 20) {
            throw invalid(HttpStatus.BAD_REQUEST, "El modelo necesita entre 1 y 20 rutas.");
        }
        Set<UUID> seen = new HashSet<>();
        for (RouteInput route : input) {
            if (route == null || route.providerId() == null || !seen.add(route.providerId())) {
                throw invalid(HttpStatus.BAD_REQUEST, "Cada proveedor puede aparecer una sola vez.");
            }
            provider(route.providerId());
            validateModelId(route.providerModel());
        }
        jdbc.update("DELETE FROM ai_chat_model_route WHERE model_id = ?", modelId);
        int priority = 1;
        for (RouteInput route : input) {
            jdbc.update(
                "INSERT INTO ai_chat_model_route(id, model_id, provider_id, provider_model, priority)" +
                    " VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(),
                modelId,
                route.providerId(),
                route.providerModel().trim(),
                priority++
            );
        }
        return routes(modelId);
    }

    public String endpoint(Provider provider) {
        if ("GEMINI".equals(provider.connectionType())) {
            return nativeGeminiUrl;
        } else {
            return provider.baseUrl();
        }
    }

    private ChatModel model(UUID id) {
        return models()
            .stream()
            .filter(item -> item.id().equals(id))
            .findFirst()
            .orElseThrow(() -> invalid(HttpStatus.NOT_FOUND, "No se encontró el modelo."));
    }

    private ProviderInput validate(ProviderInput input) {
        if (input == null || !Set.of("GEMINI", "OPENAI_COMPATIBLE").contains(input.connectionType())) {
            throw invalid(HttpStatus.BAD_REQUEST, "Elegí un tipo de conexión válido.");
        }
        String name = validateName(input.name());
        String url;
        if ("GEMINI".equals(input.connectionType())) {
            url = null;
        } else {
            url = settings.validateCompatibleUrl(input.baseUrl());
        }
        return new ProviderInput(name, input.connectionType(), url);
    }

    private String validateName(String name) {
        if (name == null || name.isBlank() || name.trim().length() > 100) {
            throw invalid(HttpStatus.BAD_REQUEST, "Ingresá un nombre de hasta 100 caracteres.");
        }
        return name.trim();
    }

    private void validateModelId(String model) {
        if (model == null || !model.matches("[@A-Za-z0-9][@A-Za-z0-9._:/+-]{0,127}")) {
            throw invalid(HttpStatus.BAD_REQUEST, "Ingresá el identificador del modelo en el proveedor.");
        }
    }

    private ApiException invalid(HttpStatus status, String message) {
        return new ApiException(status, "AI_CHAT_ROUTING_INVALID", message);
    }

    public record Provider(UUID id, String name, String connectionType, String baseUrl) {}

    public record ProviderInput(String name, String connectionType, String baseUrl) {}

    public record ChatModel(UUID id, String name, boolean active) {}

    public record Route(
        UUID id,
        UUID modelId,
        UUID providerId,
        String providerModel,
        int priority,
        String providerName,
        String connectionType,
        String baseUrl
    ) {}

    public record RouteInput(UUID providerId, String providerModel) {}
}
