package com.idtc.backend.form.service;

import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.service.FormDefinitionService;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
@Order(0)
public class DefaultFormSeeder implements ApplicationRunner {

    private static final String SEED_PATTERN = "classpath*:form-seeds/*.json";

    private final FormDefinitionService forms;
    private final ObjectMapper objectMapper;

    public DefaultFormSeeder(FormDefinitionService forms, ObjectMapper objectMapper) {
        this.forms = forms;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources(SEED_PATTERN);
        List<SeedDefinition> seeds = Arrays.stream(resources)
            .sorted(Comparator.comparing(Resource::getFilename, Comparator.nullsLast(String::compareTo)))
            .map(this::read)
            .toList();
        Map<String, SeedDefinition> byKey = new LinkedHashMap<>();
        seeds.forEach(seed -> byKey.put(seed.formKey(), seed));
        seeds
            .stream()
            .map(seed -> resolve(seed, byKey))
            .forEach(seed ->
                forms.createSeedDefinition(
                    seed.formKey(),
                    seed.name(),
                    seed.targetClassIri(),
                    seed.operation(),
                    seed.nodes()
                )
            );
    }

    private SeedDefinition resolve(SeedDefinition seed, Map<String, SeedDefinition> byKey) {
        if (seed.copyOf() == null || seed.copyOf().isBlank()) {
            return seed;
        }
        SeedDefinition source = byKey.get(seed.copyOf());
        if (source == null || source.nodes() == null) {
            throw new IllegalStateException("Unknown default form seed template " + seed.copyOf());
        }
        List<FormNodeDto> nodes = source.nodes();
        Set<String> readOnlyProperties = Set.of();
        if (seed.readOnlyProperties() != null) {
            readOnlyProperties = Set.copyOf(seed.readOnlyProperties());
        }
        Set<String> readOnlyNodeKeys = Set.of();
        if (seed.readOnlyNodeKeys() != null) {
            readOnlyNodeKeys = Set.copyOf(seed.readOnlyNodeKeys());
        }
        if (
            Boolean.TRUE.equals(seed.readOnly()) ||
            !readOnlyProperties.isEmpty() ||
            !readOnlyNodeKeys.isEmpty()
        ) {
            nodes = applyReadOnly(
                nodes,
                Boolean.TRUE.equals(seed.readOnly()),
                readOnlyProperties,
                readOnlyNodeKeys
            );
        }
        return new SeedDefinition(
            seed.formKey(),
            seed.name(),
            seed.targetClassIri(),
            seed.operation(),
            nodes,
            null,
            null,
            null,
            null
        );
    }

    private List<FormNodeDto> applyReadOnly(
        List<FormNodeDto> nodes,
        boolean allFields,
        Set<String> readOnlyProperties,
        Set<String> readOnlyNodeKeys
    ) {
        if (nodes == null) {
            return List.of();
        }
        return nodes
            .stream()
            .map(node -> {
                List<FormNodeDto> children = applyReadOnly(
                    node.children(),
                    allFields,
                    readOnlyProperties,
                    readOnlyNodeKeys
                );
                boolean readOnly = Boolean.TRUE.equals(node.readOnly());
                if (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) {
                    readOnly =
                        readOnly ||
                        allFields ||
                        readOnlyProperties.contains(node.propertyIri()) ||
                        readOnlyNodeKeys.contains(node.key());
                }
                return node.withReadOnly(readOnly, children);
            })
            .toList();
    }

    private SeedDefinition read(Resource resource) {
        try (var input = resource.getInputStream()) {
            return objectMapper.readValue(input, SeedDefinition.class);
        } catch (IOException | JacksonException exception) {
            throw new IllegalStateException(
                "Cannot read default form seed " + resource.getFilename(),
                exception
            );
        }
    }

    private record SeedDefinition(
        String formKey,
        String name,
        String targetClassIri,
        FormOperation operation,
        List<FormNodeDto> nodes,
        String copyOf,
        Boolean readOnly,
        List<String> readOnlyProperties,
        List<String> readOnlyNodeKeys
    ) {}
}
