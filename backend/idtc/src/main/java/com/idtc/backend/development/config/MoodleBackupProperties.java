package com.idtc.backend.development.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.moodle.backup")
public record MoodleBackupProperties(long maxBytes, int useLegacyReader) {
    public static final long DEFAULT_MAX_BYTES = 500L * 1024 * 1024;

    public MoodleBackupProperties {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("MOODLE_MAX_BACKUP_BYTES debe ser mayor que cero.");
        }
        if (useLegacyReader != 0 && useLegacyReader != 1) {
            throw new IllegalArgumentException("MOODLE_BACKUP_USE_LEGACY_READER debe ser 0 o 1.");
        }
    }
}
