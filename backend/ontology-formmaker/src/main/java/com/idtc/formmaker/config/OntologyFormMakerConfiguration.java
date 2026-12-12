package com.idtc.formmaker.config;

import com.idtc.formmaker.spi.FormActorProvider;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ComponentScan("com.idtc.formmaker")
@EnableConfigurationProperties(OntologyFormMakerProperties.class)
public class OntologyFormMakerConfiguration {

    @Bean
    @ConditionalOnMissingBean
    FormActorProvider defaultFormActorProvider() {
        return () -> "system";
    }

    @Bean
    @ConditionalOnMissingBean
    Clock ontologyFormMakerClock() {
        return Clock.systemUTC();
    }
}
