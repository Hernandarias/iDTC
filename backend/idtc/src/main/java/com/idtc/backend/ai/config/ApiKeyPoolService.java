package com.idtc.backend.ai.config;

import com.idtc.backend.shared.api.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class ApiKeyPoolService {

    private static final int NONCE_LENGTH = 12;
    private static final int MAX_USAGE_DAYS = 30;
    private static final ZoneId USAGE_ZONE = ZoneId.of("America/Montevideo");
    private final JdbcTemplate jdbc;
    private final SecretKeySpec encryptionKey;
    private final String geminiEnvironmentKey;
    private final String compatibleEnvironmentKey;
    private final RestClient geminiProbeClient;
    private final AiSettingsService settings;
    private final ChatRoutingService routing;
    private final SecureRandom random = new SecureRandom();
    private final AtomicInteger counter = new AtomicInteger();

    public ApiKeyPoolService(
        JdbcTemplate jdbc,
        @Value("${app.ai.keys.encryption-key:}") String encodedKey,
        @Value("${app.ai.gemini.api-key:}") String environmentKey,
        @Value("${app.ai.gemini.native-base-url}") String baseUrl,
        @Value("${app.ai.openai-compatible.api-key:}") String compatibleKey,
        AiSettingsService settings,
        ChatRoutingService routing
    ) {
        this.jdbc = jdbc;
        this.geminiEnvironmentKey = environmentKey;
        this.compatibleEnvironmentKey = compatibleKey;
        this.geminiProbeClient = AiHttpClients.create(baseUrl);
        this.settings = settings;
        this.routing = routing;
        if (encodedKey.isBlank()) {
            this.encryptionKey = null;
        } else {
            byte[] decoded = Base64.getDecoder().decode(encodedKey);
            if (decoded.length != 32) {
                throw new IllegalArgumentException("AI_KEY_ENCRYPTION_KEY debe contener 32 bytes en Base64.");
            }
            this.encryptionKey = new SecretKeySpec(decoded, "AES");
        }
    }

    public List<KeyInfo> list() {
        return jdbc.query(
            "SELECT id, label, provider, provider_id, key_suffix, enabled, usage_count, last_used_at" +
                " FROM ai_api_key ORDER BY created_at, id",
            this::map
        );
    }

    public UsageHistory usage(LocalDate from, LocalDate to) {
        LocalDate end = to;
        if (end == null) {
            end = LocalDate.now(USAGE_ZONE);
        }
        LocalDate start = from;
        if (start == null) {
            start = end.minusDays(3);
        }
        long span = ChronoUnit.DAYS.between(start, end);
        if (span < 0 || span >= MAX_USAGE_DAYS) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_USAGE_DATE_RANGE_INVALID",
                "El rango debe incluir entre 1 y " + MAX_USAGE_DAYS + " días."
            );
        }
        List<DailyUsage> rows = jdbc.query(
            """
            SELECT u.usage_date, k.id, k.label, k.key_suffix, k.provider_id,
                   p.name AS provider_name, u.provider_model, u.usage_count
            FROM ai_api_key_daily_usage u
            JOIN ai_api_key k ON k.id = u.api_key_id
            JOIN ai_chat_provider p ON p.id = k.provider_id
            WHERE u.usage_date BETWEEN ? AND ?
            ORDER BY u.usage_date, p.name, u.provider_model, k.label, k.id
            """,
            (row, index) ->
                new DailyUsage(
                    row.getObject("usage_date", LocalDate.class),
                    row.getObject("id", UUID.class),
                    row.getString("label"),
                    "••••" + row.getString("key_suffix"),
                    row.getObject("provider_id", UUID.class),
                    row.getString("provider_name"),
                    row.getString("provider_model"),
                    row.getLong("usage_count")
                ),
            start,
            end
        );
        return new UsageHistory(start, end, rows);
    }

    public KeyInfo add(String label, UUID providerId, String key) {
        requireEncryptionKey();
        ChatRoutingService.Provider routeProvider = routing.provider(providerId);
        if (
            label == null ||
            label.isBlank() ||
            label.length() > 100 ||
            key == null ||
            key.isBlank() ||
            key.length() > 500
        ) {
            throw invalid();
        }
        UUID id = UUID.randomUUID();
        String suffix = key.substring(Math.max(0, key.length() - 4));
        String connection;
        if ("GEMINI".equals(routeProvider.connectionType())) {
            connection = "gemini";
        } else {
            connection = "openai-compatible";
        }
        jdbc.update(
            "INSERT INTO ai_api_key(id, label, provider, provider_id, api_key_enc, key_suffix, enabled)" +
                " VALUES (?, ?, ?, ?, ?, ?, true)",
            id,
            label.trim(),
            connection,
            providerId,
            encrypt(key.trim()),
            suffix
        );
        return list()
            .stream()
            .filter(item -> item.id().equals(id))
            .findFirst()
            .orElseThrow();
    }

    public void setEnabled(UUID id, boolean enabled) {
        if (jdbc.update("UPDATE ai_api_key SET enabled = ? WHERE id = ?", enabled, id) != 1) {
            throw missing();
        }
    }

    public void delete(UUID id) {
        if (jdbc.update("DELETE FROM ai_api_key WHERE id = ?", id) != 1) {
            throw missing();
        }
    }

    public boolean hasActiveKey(String provider) {
        if (!"gemini".equals(provider)) {
            return false;
        }
        Integer enabled = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_api_key" + " WHERE provider_id = ? AND enabled = true",
            Integer.class,
            ChatRoutingService.GOOGLE_PROVIDER_ID
        );
        if (enabled != null && enabled > 0) {
            return true;
        }
        Integer stored = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_api_key WHERE provider_id = ?",
            Integer.class,
            ChatRoutingService.GOOGLE_PROVIDER_ID
        );
        return (stored == null || stored == 0) && !environmentKey(provider).isBlank();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String nextKey(String provider, String providerModel) {
        if (!"gemini".equals(provider)) {
            throw invalid();
        }
        List<StoredKey> enabled = jdbc.query(
            "SELECT id, api_key_enc FROM ai_api_key" +
                " WHERE provider_id = ? AND enabled = true ORDER BY created_at, id",
            (row, index) -> new StoredKey(row.getObject(1, UUID.class), row.getString(2)),
            ChatRoutingService.GOOGLE_PROVIDER_ID
        );
        if (enabled.isEmpty()) {
            Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_api_key WHERE provider_id = ?",
                Integer.class,
                ChatRoutingService.GOOGLE_PROVIDER_ID
            );
            if ((count != null && count > 0) || environmentKey(provider).isBlank()) {
                throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI_NO_API_KEYS",
                    "No hay claves de IA habilitadas."
                );
            }
            return environmentKey(provider);
        }
        int index = Math.floorMod(counter.getAndIncrement(), enabled.size());
        StoredKey selected = enabled.get(index);
        String plaintext = decrypt(selected.encrypted());
        incrementUsage(selected.id(), providerModel);
        return plaintext;
    }

    public List<KeyCandidate> candidates(UUID providerId) {
        ChatRoutingService.Provider provider = routing.provider(providerId);
        List<StoredKey> enabled = jdbc.query(
            "SELECT id, api_key_enc FROM ai_api_key" +
                " WHERE provider_id = ? AND enabled = true ORDER BY created_at, id",
            (row, index) -> new StoredKey(row.getObject(1, UUID.class), row.getString(2)),
            providerId
        );
        if (!enabled.isEmpty()) {
            int start = Math.floorMod(counter.getAndIncrement(), enabled.size());
            ArrayList<KeyCandidate> ordered = new ArrayList<>();
            for (int offset = 0; offset < enabled.size(); offset++) {
                StoredKey selected = enabled.get((start + offset) % enabled.size());
                ordered.add(new KeyCandidate(selected.id(), decrypt(selected.encrypted())));
            }
            return List.copyOf(ordered);
        }
        Integer stored = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_api_key WHERE provider_id = ?",
            Integer.class,
            providerId
        );
        if (stored != null && stored > 0) {
            return List.of();
        }
        if (ChatRoutingService.GOOGLE_PROVIDER_ID.equals(providerId) && !geminiEnvironmentKey.isBlank()) {
            return List.of(new KeyCandidate(null, geminiEnvironmentKey));
        }
        if (
            ChatRoutingService.COMPATIBLE_PROVIDER_ID.equals(providerId) &&
            !compatibleEnvironmentKey.isBlank()
        ) {
            return List.of(new KeyCandidate(null, compatibleEnvironmentKey));
        }
        return List.of();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordUse(KeyCandidate candidate, String providerModel) {
        if (candidate.id() != null) {
            incrementUsage(candidate.id(), providerModel);
        }
    }

    private void incrementUsage(UUID keyId, String providerModel) {
        Instant now = Instant.now();
        //el bloqueo de la clave serializa las actualizaciones del contador diario.
        int updated = jdbc.update(
            "UPDATE ai_api_key SET usage_count = usage_count + 1," +
                " last_used_at = CURRENT_TIMESTAMP WHERE id = ?",
            keyId
        );
        if (updated == 0) {
            return;
        }

        LocalDate date = now.atZone(USAGE_ZONE).toLocalDate();
        int dailyUpdated = jdbc.update(
            """
            UPDATE ai_api_key_daily_usage SET usage_count = usage_count + 1
            WHERE usage_date = ? AND api_key_id = ? AND provider_model = ?
            """,
            date,
            keyId,
            providerModel
        );
        if (dailyUpdated == 0) {
            jdbc.update(
                """
                INSERT INTO ai_api_key_daily_usage(usage_date, api_key_id, provider_model, usage_count)
                VALUES (?, ?, ?, 1)
                """,
                date,
                keyId,
                providerModel
            );
        }
    }

    public void testKey(UUID providerId, String apiKey, String model) {
        if (apiKey == null || apiKey.isBlank()) {
            throw invalid();
        }
        ChatRoutingService.Provider provider = routing.provider(providerId);
        try {
            if ("GEMINI".equals(provider.connectionType())) {
                geminiProbeClient
                    .get()
                    .uri("/models")
                    .header("x-goog-api-key", apiKey.trim())
                    .retrieve()
                    .toBodilessEntity();
            } else {
                settings.validateCompatibleModel(model);
                AiHttpClients.create(provider.baseUrl())
                    .post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .body(
                        Map.of("model", model, "messages", List.of(Map.of("role", "user", "content", "OK")))
                    )
                    .retrieve()
                    .toBodilessEntity();
            }
        } catch (RestClientException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_KEY_TEST_FAILED",
                "No se pudo validar la clave con el proveedor."
            );
        }
    }

    private String environmentKey(String provider) {
        if ("gemini".equals(provider)) {
            return geminiEnvironmentKey;
        } else {
            return compatibleEnvironmentKey;
        }
    }

    private String encrypt(String plaintext) {
        try {
            byte[] nonce = new byte[NONCE_LENGTH];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(128, nonce));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return (
                "v1:" +
                Base64.getEncoder().encodeToString(nonce) +
                ":" +
                Base64.getEncoder().encodeToString(ciphertext)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("No se pudo proteger la clave de IA.", exception);
        }
    }

    private String decrypt(String value) {
        requireEncryptionKey();
        try {
            String[] parts = value.split(":", 3);
            if (parts.length != 3 || !parts[0].equals("v1")) {
                throw new IllegalStateException("Formato de clave desconocido.");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                Cipher.DECRYPT_MODE,
                encryptionKey,
                new GCMParameterSpec(128, Base64.getDecoder().decode(parts[1]))
            );
            return new String(cipher.doFinal(Base64.getDecoder().decode(parts[2])), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("No se pudo abrir la clave de IA.", exception);
        }
    }

    private void requireEncryptionKey() {
        if (encryptionKey == null) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_KEY_ENCRYPTION_UNAVAILABLE",
                "Falta configurar el cifrado de las claves de IA."
            );
        }
    }

    private KeyInfo map(ResultSet row, int index) throws SQLException {
        var lastUsed = row.getTimestamp("last_used_at");
        Instant lastUsedInstant;
        if (lastUsed == null) {
            lastUsedInstant = null;
        } else {
            lastUsedInstant = lastUsed.toInstant();
        }
        return new KeyInfo(
            row.getObject("id", UUID.class),
            row.getString("label"),
            row.getString("provider"),
            row.getObject("provider_id", UUID.class),
            "••••" + row.getString("key_suffix"),
            row.getBoolean("enabled"),
            row.getLong("usage_count"),
            lastUsedInstant
        );
    }

    private ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "AI_KEY_INVALID", "La clave de IA no es válida.");
    }

    private ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "AI_KEY_NOT_FOUND", "No se encontró la clave de IA.");
    }

    private record StoredKey(UUID id, String encrypted) {}

    public record KeyInfo(
        UUID id,
        String label,
        String provider,
        UUID providerId,
        String maskedKey,
        boolean enabled,
        long usageCount,
        Instant lastUsedAt
    ) {}

    public record KeyCandidate(UUID id, String value) {}

    public record UsageHistory(LocalDate from, LocalDate to, List<DailyUsage> rows) {}

    public record DailyUsage(
        LocalDate date,
        UUID keyId,
        String keyLabel,
        String maskedKey,
        UUID providerId,
        String providerName,
        String providerModel,
        long count
    ) {}
}
