package com.idtc.backend.ai.config;

import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.shared.api.ApiException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiSettingsService {

    private final JdbcTemplate jdbc;
    private final SourceActorProvider actors;

    public AiSettingsService(JdbcTemplate jdbc, SourceActorProvider actors) {
        this.jdbc = jdbc;
        this.actors = actors;
    }

    public Map<String, String> current() {
        Map<String, String> result = new LinkedHashMap<>();
        jdbc.query(
            "SELECT config_key, config_value FROM ai_config ORDER BY config_key",
            (RowCallbackHandler) row -> result.put(row.getString(1), row.getString(2))
        );
        result.putIfAbsent("attachment.max-files", "3");
        result.putIfAbsent("attachment.max-total-mib", "3");
        return Map.copyOf(result);
    }

    public int summaryThreshold() {
        return Integer.parseInt(value("summary.threshold"));
    }

    public boolean summaryEnabled() {
        return Boolean.parseBoolean(value("summary.enabled"));
    }

    public int maxAttachmentFiles() {
        return Integer.parseInt(current().get("attachment.max-files"));
    }

    public long maxAttachmentBytes() {
        return Long.parseLong(current().get("attachment.max-total-mib")) * 1024 * 1024;
    }

    public AttachmentLimits attachmentLimits() {
        return new AttachmentLimits(maxAttachmentFiles(), maxAttachmentBytes());
    }

    @Transactional
    public Map<String, String> update(Map<String, String> changes) {
        if (changes == null || changes.isEmpty()) {
            throw invalid("No hay cambios para guardar.");
        }
        Set<String> allowed = Set.of(
            "summary.threshold",
            "summary.enabled",
            "attachment.max-files",
            "attachment.max-total-mib"
        );
        Map<String, String> normalized = new LinkedHashMap<>(changes);
        for (Map.Entry<String, String> entry : changes.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (!allowed.contains(key) || value == null) {
                throw invalid("La configuración solicitada no es válida.");
            }
            if (key.equals("attachment.max-files")) {
                validateRange(value, 1, 10);
            }
            if (key.equals("attachment.max-total-mib")) {
                validateRange(value, 1, 25);
            }
            if (key.equals("summary.threshold")) {
                try {
                    int threshold = Integer.parseInt(value);
                    if (threshold < 4 || threshold > 200) {
                        throw invalid("El umbral debe estar entre 4 y 200 mensajes.");
                    }
                } catch (NumberFormatException exception) {
                    throw invalid("El umbral debe ser un número entero.");
                }
            }
            if (key.equals("summary.enabled") && !Set.of("true", "false").contains(value)) {
                throw invalid("El estado del resumen no es válido.");
            }
        }
        long userId = actors.currentActor().userId();
        normalized.forEach((key, value) -> {
            if (
                jdbc.update(
                    "UPDATE ai_config SET config_value = ?, updated_at = CURRENT_TIMESTAMP," +
                        " updated_by = ? WHERE config_key = ?",
                    value,
                    userId,
                    key
                ) == 0
            ) {
                jdbc.update(
                    "INSERT INTO ai_config(config_key, config_value, updated_by) VALUES (?, ?, ?)",
                    key,
                    value,
                    userId
                );
            }
        });
        return current();
    }

    public record AttachmentLimits(int maxFiles, long maxTotalBytes) {}

    public void validateCompatibleModel(String model) {
        if (model == null || !model.matches("[@A-Za-z0-9][@A-Za-z0-9._:/+-]{0,127}")) {
            throw invalid("Ingresá un identificador de modelo válido.");
        }
    }

    public String validateCompatibleUrl(String url) {
        try {
            String normalizedUrl;
            if (url == null) {
                normalizedUrl = "";
            } else {
                normalizedUrl = url.trim();
            }
            URI uri = URI.create(normalizedUrl);
            if (
                url == null ||
                url.length() > 2048 ||
                !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) ||
                uri.getHost() == null ||
                uri.getUserInfo() != null ||
                uri.getQuery() != null ||
                uri.getFragment() != null ||
                uri.getPath().endsWith("/chat/completions")
            ) {
                throw invalid("Ingresá la URL base del proveedor, sin /chat/completions.");
            }
            return uri.toString().replaceAll("/+$", "");
        } catch (IllegalArgumentException exception) {
            throw invalid("Ingresá una URL base HTTP o HTTPS válida.");
        }
    }

    private void validateRange(String value, int minimum, int maximum) {
        try {
            int number = Integer.parseInt(value);
            if (number >= minimum && number <= maximum) {
                return;
            }
        } catch (NumberFormatException ignored) {}
        throw invalid("El límite debe estar entre " + minimum + " y " + maximum + ".");
    }

    private String value(String key) {
        List<String> found = jdbc.query(
            "SELECT config_value FROM ai_config WHERE config_key = ?",
            (row, index) -> row.getString(1),
            key
        );
        if (found.size() != 1) {
            throw new IllegalStateException("Falta la configuración de IA: " + key);
        }
        return found.getFirst();
    }

    private ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "AI_CONFIG_INVALID", message);
    }
}
