package com.idtc.backend.ai.config;

import com.idtc.backend.ai.model.AssistantModelRequest;
import com.idtc.backend.ai.port.AssistantModel;
import com.idtc.backend.shared.api.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class AiModelProbeService {

    private final ObjectProvider<AssistantModel> model;

    public AiModelProbeService(ObjectProvider<AssistantModel> model) {
        this.model = model;
    }

    public ProbeResult test() {
        AssistantModel available = model.getIfAvailable();
        if (available == null) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_DISABLED",
                "La asistencia inteligente no está habilitada."
            );
        }
        try {
            var response = available.generate(
                new AssistantModelRequest("Respondé brevemente.", "Respondé solo OK.")
            );
            return new ProbeResult(response.model(), "OK");
        } catch (RuntimeException exception) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_MODEL_TEST_FAILED",
                "No se pudo probar el modelo activo."
            );
        }
    }

    public record ProbeResult(String model, String status) {}
}
