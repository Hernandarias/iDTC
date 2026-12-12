package com.idtc.backend.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class RelationalPersistenceConfig {

    private static final Logger LOG = LoggerFactory.getLogger(RelationalPersistenceConfig.class);

    @Bean
    @Primary
    public DataSource dataSource(
        @Value("${app.relational.primary.url:}") String primaryUrl,
        @Value("${app.relational.primary.username:}") String primaryUsername,
        @Value("${app.relational.primary.password:}") String primaryPassword,
        @Value("${app.relational.fallback.url}") String fallbackUrl,
        @Value("${app.relational.fallback.username:sa}") String fallbackUsername,
        @Value("${app.relational.fallback.password:}") String fallbackPassword,
        @Value("${app.relational.connection-timeout-ms:2000}") long connectionTimeoutMs,
        @Value("${app.relational.fallback-enabled:true}") boolean fallbackEnabled
    ) {
        if (primaryUrl != null && !primaryUrl.isBlank()) {
            HikariDataSource primary = null;
            try {
                primary = createDataSource(
                    "idtc-postgresql",
                    primaryUrl,
                    primaryUsername,
                    primaryPassword,
                    connectionTimeoutMs
                );
                try (Connection ignored = primary.getConnection()) {
                    LOG.info("Conectado a PostgreSQL en {}.", primaryUrl);
                }
                return primary;
            } catch (SQLException | RuntimeException exception) {
                if (primary != null) {
                    primary.close();
                }
                if (!fallbackEnabled) {
                    throw new IllegalStateException(
                        "No se pudo conectar a PostgreSQL y el fallback esta deshabilitado",
                        exception
                    );
                }
                LOG.warn("No se pudo usar PostgreSQL; se usa H2. Motivo: {}", exception.getMessage());
            }
        }
        if (!fallbackEnabled) {
            throw new IllegalStateException(
                "PostgreSQL es obligatorio cuando el fallback esta deshabilitado"
            );
        }
        prepareH2Directory(fallbackUrl);
        HikariDataSource fallback = createDataSource(
            "idtc-h2",
            fallbackUrl,
            fallbackUsername,
            fallbackPassword,
            connectionTimeoutMs
        );
        try (Connection ignored = fallback.getConnection()) {
            LOG.info("Almacenamiento relacional H2 disponible en {}.", fallbackUrl);
            return fallback;
        } catch (SQLException | RuntimeException exception) {
            fallback.close();
            throw new IllegalStateException(
                "No se pudo abrir el almacenamiento relacional H2 configurado",
                exception
            );
        }
    }

    @Bean(name = "transactionManager")
    @Primary
    public PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean
    @Primary
    public JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    private HikariDataSource createDataSource(
        String poolName,
        String url,
        String username,
        String password,
        long connectionTimeoutMs
    ) {
        HikariConfig config = new HikariConfig();
        config.setPoolName(poolName);
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setConnectionTimeout(Math.max(250, connectionTimeoutMs));
        config.setInitializationFailTimeout(-1);
        return new HikariDataSource(config);
    }

    private void prepareH2Directory(String url) {
        String prefix = "jdbc:h2:file:";
        if (url == null || !url.startsWith(prefix)) {
            return;
        }
        String databasePath = url.substring(prefix.length()).split(";", 2)[0];
        Path parent = Path.of(databasePath).toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new IllegalStateException("La ruta de H2 no tiene un directorio válido");
        }
        try {
            Files.createDirectories(parent);
        } catch (IOException exception) {
            throw new IllegalStateException("No se pudo crear el directorio de H2: " + parent, exception);
        }
    }
}
