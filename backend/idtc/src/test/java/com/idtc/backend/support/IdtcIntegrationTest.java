package com.idtc.backend.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
    properties = {
        "app.ai.enabled=false",
        "spring.jpa.show-sql=false",
        "logging.level.liquibase=ERROR",
        "app.semantic.repository=target/test-rdf/repositories/idtc-tests",
        "app.semantic.server.enabled=false",
        "app.semantic.volatile-storage=true",
        "app.relational.primary.url=",
        "app.relational.fallback.url=jdbc:h2:mem:backend_application_tests;DB_CLOSE_DELAY=-1",
    }
)
public @interface IdtcIntegrationTest {}
