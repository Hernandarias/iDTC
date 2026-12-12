package com.idtc.backend.ai.prompt;

import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.shared.api.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PromptVersionService {

    private final JdbcTemplate jdbc;
    private final SourceActorProvider actors;

    public PromptVersionService(JdbcTemplate jdbc, SourceActorProvider actors) {
        this.jdbc = jdbc;
        this.actors = actors;
    }

    public List<PromptVersion> list(PromptMode mode) {
        String sql = "SELECT * FROM ai_prompt_version";
        if (mode != null) {
            sql += " WHERE mode = ?";
        }
        sql += " ORDER BY mode, language, version_number DESC";
        if (mode == null) {
            return jdbc.query(sql, this::map);
        } else {
            return jdbc.query(sql, this::map, mode.name());
        }
    }

    public PromptVersion published(PromptMode mode, String language) {
        return findPublished(mode, language).orElseThrow(() ->
            new IllegalStateException("Debe existir exactamente un prompt publicado para " + mode)
        );
    }

    public Optional<PromptVersion> findPublished(PromptMode mode, String language) {
        try {
            List<PromptVersion> versions = jdbc.query(
                "SELECT * FROM ai_prompt_version WHERE mode = ? AND language = ? AND status = 'PUBLISHED'",
                this::map,
                mode.name(),
                normalizeLanguage(language)
            );
            if (versions.isEmpty() && !"es-UY".equals(normalizeLanguage(language))) {
                versions = jdbc.query(
                    "SELECT * FROM ai_prompt_version WHERE mode = ? AND language = 'es-UY'" +
                        " AND status = 'PUBLISHED'",
                    this::map,
                    mode.name()
                );
            }
            if (versions.isEmpty()) {
                return Optional.empty();
            } else {
                return Optional.of(versions.getFirst());
            }
        } catch (Exception exception) {
            return Optional.empty();
        }
    }

    @Transactional
    public PromptVersion createDraft(PromptMode mode, String language, String content) {
        String normalizedLanguage = normalizeLanguage(language);
        if (content == null || content.isBlank() || content.length() > 20000) {
            throw invalid("El prompt debe tener entre 1 y 20000 caracteres.");
        }
        lockPromptChanges();
        Integer latest = jdbc.queryForObject(
            "SELECT COALESCE(MAX(version_number), 0) FROM ai_prompt_version WHERE mode = ? AND language = ?",
            Integer.class,
            mode.name(),
            normalizedLanguage
        );
        int next;
        if (latest == null) {
            next = 1;
        } else {
            next = latest + 1;
        }
        UUID id = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO ai_prompt_version(id, mode, language, version_number, content, status, author_id)" +
                " VALUES (?, ?, ?, ?, ?, 'DRAFT', ?)",
            id,
            mode.name(),
            normalizedLanguage,
            next,
            content.trim(),
            actors.currentActor().userId()
        );
        return find(id);
    }

    @Transactional
    public PromptVersion publish(UUID id) {
        lockPromptChanges();
        PromptVersion version = find(id);
        if (!"DRAFT".equals(version.status())) {
            throw invalid("Solo se puede publicar un borrador.");
        }
        jdbc.update(
            "UPDATE ai_prompt_version SET status = 'ARCHIVED'" +
                " WHERE mode = ? AND language = ? AND status = 'PUBLISHED'",
            version.mode().name(),
            version.language()
        );
        jdbc.update(
            "UPDATE ai_prompt_version SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP WHERE id = ?",
            id
        );
        return find(id);
    }

    public PromptVersion find(UUID id) {
        List<PromptVersion> versions = jdbc.query(
            "SELECT * FROM ai_prompt_version WHERE id = ?",
            this::map,
            id
        );
        if (versions.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "AI_PROMPT_NOT_FOUND", "No se encontró el prompt.");
        }
        return versions.getFirst();
    }

    private PromptVersion map(ResultSet row, int index) throws SQLException {
        var createdAt = row.getTimestamp("created_at");
        var publishedAt = row.getTimestamp("published_at");
        Instant createdAtInstant;
        if (createdAt == null) {
            createdAtInstant = Instant.EPOCH;
        } else {
            createdAtInstant = createdAt.toInstant();
        }
        Instant publishedAtInstant;
        if (publishedAt == null) {
            publishedAtInstant = null;
        } else {
            publishedAtInstant = publishedAt.toInstant();
        }
        return new PromptVersion(
            row.getObject("id", UUID.class),
            PromptMode.valueOf(row.getString("mode")),
            row.getString("language"),
            row.getInt("version_number"),
            row.getString("content"),
            row.getString("status"),
            createdAtInstant,
            publishedAtInstant
        );
    }

    private String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return "es-UY";
        }
        if (language.equals("es")) {
            return "es-UY";
        }
        if (language.equals("en")) {
            return "en-US";
        }
        if (!language.matches("[a-z]{2}-[A-Z]{2}")) {
            throw invalid("El idioma no es válido.");
        }
        return language;
    }

    private ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "AI_PROMPT_INVALID", message);
    }

    //la asignación de versiones y la publicación se serializan entre instancias de la aplicación;
    private void lockPromptChanges() {
        jdbc.queryForObject("SELECT id FROM ai_chat_model WHERE active = true FOR UPDATE", UUID.class);
    }
}
