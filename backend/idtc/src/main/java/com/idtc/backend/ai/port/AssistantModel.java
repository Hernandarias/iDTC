package com.idtc.backend.ai.port;

import com.idtc.backend.ai.model.AssistantModelRequest;
import com.idtc.backend.ai.model.AssistantModelResponse;

public interface AssistantModel {
    AssistantModelResponse generate(AssistantModelRequest request);
}
