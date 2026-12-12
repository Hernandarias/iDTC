package com.idtc.backend.ai.config;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class AiHttpClients {

    private AiHttpClients() {}

    public static RestClient create(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Falta la URL del proveedor de IA.");
        }
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(90));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
