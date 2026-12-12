package com.idtc.backend.ai.config;

import com.idtc.backend.ai.port.AssistantModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
public class AiModelConfig {

    @Bean
    public AssistantModel assistantModel(ChatRoutingService routing, ApiKeyPoolService keys) {
        return new RoutedAssistantModel(routing, keys);
    }
}
