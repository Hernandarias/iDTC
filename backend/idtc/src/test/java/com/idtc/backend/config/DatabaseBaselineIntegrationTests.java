package com.idtc.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DatabaseBaselineIntegrationTests {

    @Test
    void freshDatabaseAppliesSingleBaselineAndPreservesDataOnRestart() throws Exception {
        DriverManagerDataSource dataSource = inMemoryH2();
        SpringLiquibase migration = liquibase(dataSource, "dev,simple");
        migration.afterPropertiesSet();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        var history = jdbc.queryForList("SELECT * FROM DATABASECHANGELOG ORDER BY ORDEREXECUTED");
        assertThat(history).hasSize(1);
        assertThat(jdbc.queryForList("SELECT name FROM roles", String.class)).containsExactlyInAnyOrder(
            "ADMIN",
            "TEACHER",
            "STUDENT"
        );
        assertThat(jdbc.queryForList("SELECT email FROM users ORDER BY email", String.class)).containsExactly(
            "admin@idtc.edu.uy",
            "docente@idtc.edu.uy"
        );

        jdbc.update(
            "INSERT INTO ai_catalog.ai_source " +
                "(id, name, description, category, origin_type, created_by_user_id) VALUES (?, ?, ?, ?, ?, ?)",
            "baseline-source",
            "Fuente local",
            "Descripción",
            "TEST",
            "UPLOAD",
            1L
        );

        migration.afterPropertiesSet();

        assertThat(jdbc.queryForList("SELECT * FROM DATABASECHANGELOG ORDER BY ORDEREXECUTED")).isEqualTo(
            history
        );
        assertThat(
            jdbc.queryForObject("SELECT description FROM ai_catalog.ai_source", String.class)
        ).isEqualTo("Descripción");
    }

    @Test
    void initialPromptsKeepPublishedVersionsAndArchivedHistory() throws Exception {
        DriverManagerDataSource dataSource = inMemoryH2();
        liquibase(dataSource, "prod,pgvector").afterPropertiesSet();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        var published = jdbc.queryForList(
            "SELECT CONCAT(mode, '-', version_number) FROM ai_prompt_version WHERE status = 'PUBLISHED'",
            String.class
        );
        assertThat(published).containsExactlyInAnyOrder(
            "APPLICATION-1",
            "COMMON-2",
            "DEVELOPMENT-2",
            "GENERAL-2",
            "PLANNING-2",
            "PROGRAM-2"
        );
        var archived = jdbc.queryForList(
            "SELECT mode FROM ai_prompt_version WHERE status = 'ARCHIVED' AND version_number = 1",
            String.class
        );
        assertThat(archived).containsExactlyInAnyOrder(
            "COMMON",
            "DEVELOPMENT",
            "GENERAL",
            "PLANNING",
            "PROGRAM"
        );
    }

    @Test
    void previousLiquibaseHistoryIsRejectedWithoutModifyingSchema() throws Exception {
        DriverManagerDataSource dataSource = inMemoryH2();
        SpringLiquibase migration = liquibase(dataSource, "dev,simple");
        migration.afterPropertiesSet();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE DATABASECHANGELOG SET ID = CONCAT('previous-', ID)");
        var history = jdbc.queryForList("SELECT * FROM DATABASECHANGELOG ORDER BY ORDEREXECUTED");

        assertThatThrownBy(migration::afterPropertiesSet)
            .isInstanceOf(LiquibaseException.class)
            .hasStackTraceContaining("requiere una instalación nueva");
        assertThat(jdbc.queryForList("SELECT * FROM DATABASECHANGELOG ORDER BY ORDEREXECUTED")).isEqualTo(
            history
        );
    }

    private DriverManagerDataSource inMemoryH2() {
        String name = "baseline_" + UUID.randomUUID().toString().replace("-", "");
        return new DriverManagerDataSource(
            "jdbc:h2:mem:" + name + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            "sa",
            ""
        );
    }

    private SpringLiquibase liquibase(DriverManagerDataSource dataSource, String contexts) {
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(dataSource);
        migration.setChangeLog("classpath:db/changelog/db.changelog-master.yaml");
        migration.setContexts(contexts);
        return migration;
    }
}
