package com.idtc.formmaker.form.service;

import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormSystemExpression;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.spi.FormActorProvider;
import com.idtc.formmaker.spi.SystemManagedFieldContext;
import com.idtc.formmaker.spi.SystemManagedFieldProvider;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Year;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class SystemManagedValueService {

    private static final Set<String> BUILT_IN_EXPRESSIONS = Set.of(
        "CURRENT_DATETIME",
        "CURRENT_DATE",
        "CURRENT_YEAR",
        "UUID",
        "CURRENT_USER"
    );

    private final SemanticModelRegistry semanticModel;
    private final FormActorProvider actorProvider;
    private final List<SystemManagedFieldProvider> providers;
    private final Clock clock;

    public SystemManagedValueService(
        SemanticModelRegistry semanticModel,
        FormActorProvider actorProvider,
        List<SystemManagedFieldProvider> providers,
        Clock clock
    ) {
        this.semanticModel = semanticModel;
        this.actorProvider = actorProvider;
        this.providers = List.copyOf(providers);
        this.clock = clock;
    }

    public boolean supports(String contextClassIri, FormNodeDto node, SemanticPropertyDescriptor property) {
        String expression = expressionKind(node.systemExpression());
        if (expression != null) {
            return supportsBuiltIn(expression, node, property);
        }
        SystemManagedFieldContext context = context(contextClassIri, node, property, null, Map.of());
        return providers.stream().anyMatch(provider -> provider.supports(context));
    }

    public Optional<List<SemanticValueSubmission>> resolve(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor property,
        String resourceId,
        Map<String, Object> attributes
    ) {
        String expression = expressionKind(node.systemExpression());
        if (expression != null) {
            if (!supportsBuiltIn(expression, node, property)) {
                return Optional.empty();
            }
            return builtIn(expression);
        }
        SystemManagedFieldContext context = context(contextClassIri, node, property, resourceId, attributes);
        for (SystemManagedFieldProvider provider : providers) {
            if (!provider.supports(context)) {
                continue;
            }
            Optional<List<SemanticValueSubmission>> resolved = provider.resolve(context);
            if (resolved.isPresent()) {
                return resolved.map(List::copyOf);
            }
        }
        return Optional.empty();
    }

    public SemanticResourceSubmission apply(
        SemanticResourceSubmission root,
        String contextClassIri,
        List<FormNodeDto> nodes
    ) {
        return applyResource(root, contextClassIri, nodes, Map.of());
    }

    public SemanticResourceSubmission apply(
        SemanticResourceSubmission root,
        String contextClassIri,
        List<FormNodeDto> nodes,
        Map<String, Object> attributes
    ) {
        return applyResource(root, contextClassIri, nodes, attributes);
    }

    private SemanticResourceSubmission applyResource(
        SemanticResourceSubmission resource,
        String contextClassIri,
        List<FormNodeDto> scope,
        Map<String, Object> attributes
    ) {
        Map<String, FormNodeDto> fields = directFields(scope);
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(resource.properties());
        for (FormNodeDto node : fields.values()) {
            if (node.propertyIri() == null) {
                continue;
            }
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(contextClassIri, node.propertyIri(), "en")
                .orElse(null);
            if (descriptor == null) {
                continue;
            }
            if (Boolean.TRUE.equals(node.managedBySystem())) {
                resolve(contextClassIri, node, descriptor, resource.id(), attributes).ifPresent(values ->
                    properties.put(node.propertyIri(), values)
                );
                continue;
            }
            if (node.type() != FormNodeType.RELATION) {
                continue;
            }
            List<SemanticValueSubmission> values = properties.get(node.propertyIri());
            if (values == null || values.isEmpty()) {
                continue;
            }
            List<SemanticValueSubmission> updated = new ArrayList<>();
            for (SemanticValueSubmission value : values) {
                if (
                    value == null ||
                    value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                    value.resource() == null
                ) {
                    if (value != null) {
                        updated.add(value);
                    }
                    continue;
                }
                SemanticResourceSubmission child = value.resource();
                updated.add(
                    SemanticValueSubmission.ofResource(
                        applyResource(child, descriptor.rangeClassIri(), node.children(), attributes)
                    )
                );
            }
            properties.put(node.propertyIri(), List.copyOf(updated));
        }
        return new SemanticResourceSubmission(
            resource.id(),
            resource.classIri(),
            properties,
            resource.sourceId()
        );
    }

    private Optional<List<SemanticValueSubmission>> builtIn(String expression) {
        Object value;
        switch (expression) {
            case "CURRENT_DATETIME" -> value = OffsetDateTime.now(clock).toString();
            case "CURRENT_DATE" -> value = LocalDate.now(clock).toString();
            case "CURRENT_YEAR" -> value = Year.now(clock).getValue();
            case "UUID" -> value = UUID.randomUUID().toString();
            case "CURRENT_USER" -> value = currentActor();
            default -> {
                return Optional.empty();
            }
        }
        return Optional.of(List.of(SemanticValueSubmission.ofLiteral(value)));
    }

    private boolean supportsBuiltIn(
        String expression,
        FormNodeDto node,
        SemanticPropertyDescriptor property
    ) {
        if (
            !BUILT_IN_EXPRESSIONS.contains(expression) ||
            node.type() != FormNodeType.PROPERTY ||
            property.kind() != SemanticPropertyKind.DATATYPE
        ) {
            return false;
        }
        String datatype = datatype(property.datatype());
        boolean text =
            datatype.isEmpty() || Set.of("string", "normalizedstring", "token", "anyuri").contains(datatype);
        return switch (expression) {
            case "CURRENT_DATETIME" -> text || Set.of("datetime", "datetimestamp").contains(datatype);
            case "CURRENT_DATE" -> text || "date".equals(datatype);
            case "CURRENT_YEAR" -> text ||
                Set.of("gyear", "integer", "int", "long", "nonnegativeinteger", "positiveinteger").contains(
                    datatype
                );
            case "UUID", "CURRENT_USER" -> text;
            default -> false;
        };
    }

    private String datatype(String iri) {
        if (iri == null || iri.isBlank()) {
            return "";
        }
        int separator = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return iri.substring(separator + 1).toLowerCase(Locale.ROOT);
    }

    private String currentActor() {
        String actor = actorProvider.currentActor();
        if (actor == null || actor.isBlank()) {
            return "system";
        }
        return actor;
    }

    private String expressionKind(FormSystemExpression expression) {
        if (expression == null || expression.kind() == null || expression.kind().isBlank()) {
            return null;
        }
        return expression.kind().trim().toUpperCase(Locale.ROOT);
    }

    private SystemManagedFieldContext context(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor property,
        String resourceId,
        Map<String, Object> attributes
    ) {
        return new SystemManagedFieldContext(contextClassIri, property, node, resourceId, attributes);
    }

    private Map<String, FormNodeDto> directFields(List<FormNodeDto> nodes) {
        Map<String, FormNodeDto> result = new LinkedHashMap<>();
        collectDirectFields(nodes, result);
        return result;
    }

    private void collectDirectFields(List<FormNodeDto> nodes, Map<String, FormNodeDto> result) {
        if (nodes == null) {
            return;
        }
        for (FormNodeDto node : nodes) {
            if (node == null) {
                continue;
            }
            if (
                (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) &&
                node.propertyIri() != null
            ) {
                result.putIfAbsent(node.propertyIri(), node);
                continue;
            }
            collectDirectFields(node.children(), result);
        }
    }
}
