package com.idtc.backend.development.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MoodleBackupProperties.class)
public class MoodleBackupConfiguration {

    private static final long MULTIPART_OVERHEAD_BYTES = 1024L * 1024;

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(prefix = "spring.servlet.multipart", name = "enabled", matchIfMissing = true)
    MultipartConfigElement multipartConfigElement(
        MultipartProperties multipart,
        MoodleBackupProperties backup
    ) {
        MultipartConfigElement defaults = multipart.createMultipartConfig();
        long fileLimit = atLeast(defaults.getMaxFileSize(), backup.maxBytes());
        long requestLimit = atLeast(
            defaults.getMaxRequestSize(),
            Math.addExact(backup.maxBytes(), MULTIPART_OVERHEAD_BYTES)
        );
        return new MultipartConfigElement(
            defaults.getLocation(),
            fileLimit,
            requestLimit,
            defaults.getFileSizeThreshold()
        );
    }

    private long atLeast(long current, long required) {
        if (current < 0) {
            return current;
        }
        return Math.max(current, required);
    }
}
