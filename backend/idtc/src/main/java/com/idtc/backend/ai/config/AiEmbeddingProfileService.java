package com.idtc.backend.ai.config;

import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.shared.api.ApiException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AiEmbeddingProfileService {

    private final JdbcTemplate jdbc;
    private final SourceActorProvider actors;
    private final EmbeddingProfile initial;

    public AiEmbeddingProfileService(
        JdbcTemplate jdbc,
        SourceActorProvider actors,
        @Value("${app.ai.embedding.provider:onnx}") String initialProvider
    ) {
        this.jdbc = jdbc;
        this.actors = actors;
        if ("gemini".equals(initialProvider)) {
            this.initial = EmbeddingProfile.GEMINI_2;
        } else {
            this.initial = EmbeddingProfile.ONNX_E5;
        }
    }

    public EmbeddingProfile current() {
        List<String> values = jdbc.query(
            "SELECT config_value FROM ai_config" + " WHERE config_key = 'embedding.profile'",
            (row, index) -> row.getString(1)
        );
        if (values.isEmpty()) {
            return initial;
        }
        try {
            return EmbeddingProfile.valueOf(values.getFirst());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                "El perfil de embeddings guardado no está habilitado.",
                exception
            );
        }
    }

    public void select(EmbeddingProfile profile) {
        if (profile == null) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "AI_CONFIG_INVALID",
                "Seleccioná un modelo de embeddings válido."
            );
        }
        long userId = actors.currentActor().userId();
        if (
            jdbc.update(
                "UPDATE ai_config SET config_value = ?, updated_at = CURRENT_TIMESTAMP," +
                    " updated_by = ? WHERE config_key = 'embedding.profile'",
                profile.name(),
                userId
            ) == 0
        ) {
            jdbc.update(
                "INSERT INTO ai_config(config_key, config_value, updated_by) VALUES (?, ?, ?)",
                "embedding.profile",
                profile.name(),
                userId
            );
        }
    }
}
