package com.idtc.formmaker.submission.service;

import com.idtc.formmaker.error.FormMakerException;
import com.idtc.formmaker.form.dto.FormIssue;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormRecommendation;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.service.DefaultExpressionValueService;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.form.service.FormNodeSemanticSettings;
import com.idtc.formmaker.semantic.dto.OntologyRecommendationRequest;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import com.idtc.formmaker.semantic.service.OntologyRecommendationService;
import com.idtc.formmaker.semantic.service.SemanticCatalogService;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class SemanticSubmissionValidationService {

    private static final int MAX_DEPTH = 8;

    private final FormDefinitionService forms;
    private final SemanticModelRegistry semanticModel;
    private final SemanticCatalogService catalogs;
    private final DefaultExpressionValueService defaultExpressions;
    private final OntologyRecommendationService recommendationService;

    public SemanticSubmissionValidationService(
        FormDefinitionService forms,
        SemanticModelRegistry semanticModel,
        SemanticCatalogService catalogs,
        DefaultExpressionValueService defaultExpressions,
        OntologyRecommendationService recommendationService
    ) {
        this.forms = forms;
        this.semanticModel = semanticModel;
        this.catalogs = catalogs;
        this.defaultExpressions = defaultExpressions;
        this.recommendationService = recommendationService;
    }

    public ValidatedSubmission validate(
        Long formVersionId,
        SemanticResourceSubmission root,
        String expectedRootClass,
        FormOperation operation
    ) {
        FormDefinitionService.PublishedForm form = forms.requirePublishedForm(
            formVersionId,
            expectedRootClass,
            operation
        );
        List<FormIssue> issues = new ArrayList<>();
        if (root == null) {
            issues.add(issue("SUBMISSION_ROOT_REQUIRED", "Falta el recurso raíz.", null, null, List.of()));
        } else if (!expectedRootClass.equals(root.classIri())) {
            issues.add(
                issue(
                    "SUBMISSION_ROOT_CLASS_INVALID",
                    "La clase del recurso raíz no corresponde al formulario.",
                    null,
                    null,
                    List.of("classIri")
                )
            );
        } else {
            AggregateIndex aggregate = aggregateIndex(root, form.nodes(), issues);
            validateResource(root, expectedRootClass, form.nodes(), aggregate, 0, List.of("root"), issues);
        }
        if (!issues.isEmpty()) {
            throw invalid(issues);
        }
        return new ValidatedSubmission(form, root);
    }

    private void validateResource(
        SemanticResourceSubmission resource,
        String contextClassIri,
        List<FormNodeDto> scope,
        AggregateIndex aggregate,
        int depth,
        List<Object> path,
        List<FormIssue> issues
    ) {
        if (depth > MAX_DEPTH) {
            issues.add(
                issue(
                    "SUBMISSION_DEPTH_EXCEEDED",
                    "La información anidada supera el nivel permitido.",
                    null,
                    null,
                    path
                )
            );
            return;
        }
        if (
            !semanticModel.isKnownClass(resource.classIri()) ||
            !semanticModel.isSubclassOrSame(resource.classIri(), contextClassIri)
        ) {
            issues.add(
                issue(
                    "SUBMISSION_RESOURCE_CLASS_INVALID",
                    "El tipo de elemento seleccionado no es válido para este campo.",
                    null,
                    null,
                    append(path, "classIri")
                )
            );
            return;
        }
        validateIdentifier(resource.id(), append(path, "id"), issues);
        Map<String, FormNodeDto> allowed = directPropertyNodes(scope);
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : resource.properties().entrySet()) {
            String propertyIri = entry.getKey();
            FormNodeDto node = allowed.get(propertyIri);
            List<Object> propertyPath = append(path, propertyIri);
            if (node == null) {
                issues.add(
                    issue(
                        "SUBMISSION_PROPERTY_NOT_IN_FORM",
                        "La propiedad no está incluida en la versión publicada del formulario.",
                        null,
                        propertyIri,
                        propertyPath
                    )
                );
                continue;
            }
            if (
                Boolean.TRUE.equals(node.readOnly()) &&
                defaultExpressions.isReactive(node.defaultExpression())
            ) {
                continue;
            }
            SemanticPropertyDescriptor contextualDescriptor = semanticModel
                .property(contextClassIri, propertyIri, "es")
                .orElse(null);
            if (
                contextualDescriptor == null ||
                (!resource.classIri().equals(contextClassIri) &&
                    !contextualDescriptor.appliesTo(resource.classIri()))
            ) {
                issues.add(
                    issue(
                        "SUBMISSION_PROPERTY_CONTEXT_INVALID",
                        "Este dato no está disponible en esta sección.",
                        node.key(),
                        propertyIri,
                        propertyPath
                    )
                );
                continue;
            }
            SemanticPropertyDescriptor descriptor = semanticModel
                .concreteProperty(resource.classIri(), propertyIri, "es")
                .orElse(contextualDescriptor);
            List<SemanticValueSubmission> values = List.of();
            if (entry.getValue() != null) {
                values = entry.getValue();
            }
            if (descriptor.maxCount() != null && values.size() > descriptor.maxCount()) {
                issues.add(
                    issue(
                        "SUBMISSION_MAX_COUNT_EXCEEDED",
                        "Se ingresaron más valores de los permitidos para este campo.",
                        node.key(),
                        propertyIri,
                        propertyPath
                    )
                );
            }
            for (int index = 0; index < values.size(); index++) {
                SemanticValueSubmission value = values.get(index);
                List<Object> valuePath = append(propertyPath, index);
                if (descriptor.kind() == SemanticPropertyKind.DATATYPE) {
                    validateLiteral(node, descriptor, value, valuePath, issues);
                } else {
                    validateRelation(node, descriptor, value, aggregate, depth, valuePath, issues);
                }
            }
        }
    }

    private void validateLiteral(
        FormNodeDto node,
        SemanticPropertyDescriptor property,
        SemanticValueSubmission value,
        List<Object> path,
        List<FormIssue> issues
    ) {
        if (value == null || value.kind() != SemanticValueKind.LITERAL) {
            issues.add(
                issue(
                    "SUBMISSION_LITERAL_REQUIRED",
                    "El valor ingresado no es válido para este campo.",
                    node.key(),
                    property.iri(),
                    path
                )
            );
            return;
        }
        if (!validLiteral(value.literal(), property.datatype())) {
            issues.add(
                issue(
                    "SUBMISSION_LITERAL_DATATYPE_INVALID",
                    invalidDatatypeMessage(property.datatype()),
                    node.key(),
                    property.iri(),
                    path
                )
            );
            return;
        }
        BigDecimal numericValue = decimal(value.literal());
        if (
            numericValue != null &&
            property.minInclusive() != null &&
            numericValue.compareTo(property.minInclusive()) < 0
        ) {
            issues.add(
                issue(
                    "SUBMISSION_LITERAL_BELOW_MINIMUM",
                    "El valor debe ser mayor o igual a " + property.minInclusive().toPlainString() + ".",
                    node.key(),
                    property.iri(),
                    path
                )
            );
            return;
        }
        if (
            numericValue != null &&
            property.maxInclusive() != null &&
            numericValue.compareTo(property.maxInclusive()) > 0
        ) {
            issues.add(
                issue(
                    "SUBMISSION_LITERAL_ABOVE_MAXIMUM",
                    "El valor debe ser menor o igual a " + property.maxInclusive().toPlainString() + ".",
                    node.key(),
                    property.iri(),
                    path
                )
            );
            return;
        }
        if (!catalogs.contains(property, String.valueOf(value.literal()))) {
            issues.add(
                issue(
                    "SUBMISSION_LITERAL_OPTION_INVALID",
                    "Seleccioná una de las opciones disponibles.",
                    node.key(),
                    property.iri(),
                    path
                )
            );
        }
    }

    private void validateRelation(
        FormNodeDto node,
        SemanticPropertyDescriptor relation,
        SemanticValueSubmission value,
        AggregateIndex aggregate,
        int depth,
        List<Object> path,
        List<FormIssue> issues
    ) {
        SemanticOwnership ownership = FormNodeSemanticSettings.ownership(node, relation);
        String catalogSource = FormNodeSemanticSettings.catalogSource(node, relation);
        if (ownership == SemanticOwnership.REFERENCE) {
            if (
                value == null ||
                value.kind() != SemanticValueKind.REFERENCE ||
                !validIri(value.referenceIri())
            ) {
                issues.add(
                    issue(
                        "SUBMISSION_REFERENCE_REQUIRED",
                        "Seleccioná una opción válida.",
                        node.key(),
                        relation.iri(),
                        path
                    )
                );
                return;
            }
            if (Boolean.TRUE.equals(node.managedBySystem())) {
                return;
            }
            if ("AGGREGATE".equalsIgnoreCase(catalogSource)) {
                AggregateResource target = aggregate.resources().get(value.referenceIri());
                boolean availableReference = aggregate.referenceCompatible(
                    value.referenceIri(),
                    relation.rangeClassIri(),
                    semanticModel
                );
                if (target == null && !availableReference) {
                    issues.add(
                        issue(
                            "SUBMISSION_AGGREGATE_REFERENCE_NOT_FOUND",
                            "El elemento seleccionado ya no está disponible.",
                            node.key(),
                            relation.iri(),
                            path
                        )
                    );
                } else if (
                    target != null &&
                    relation.rangeClassIri() != null &&
                    !semanticModel.isSubclassOrSame(target.classIri(), relation.rangeClassIri())
                ) {
                    issues.add(
                        issue(
                            "SUBMISSION_AGGREGATE_REFERENCE_CLASS_INVALID",
                            "El elemento seleccionado no corresponde a este campo.",
                            node.key(),
                            relation.iri(),
                            path
                        )
                    );
                }
            } else if (!catalogs.contains(relation, value.referenceIri())) {
                issues.add(
                    issue(
                        "SUBMISSION_REFERENCE_OPTION_INVALID",
                        "Seleccioná una de las opciones disponibles.",
                        node.key(),
                        relation.iri(),
                        path
                    )
                );
            }
            return;
        }
        if (ownership != SemanticOwnership.OWNED) {
            issues.add(
                issue(
                    "SUBMISSION_RELATION_OWNERSHIP_UNDEFINED",
                    "La relación no declara una política de ownership.",
                    node.key(),
                    relation.iri(),
                    path
                )
            );
            return;
        }
        if (
            value == null || value.kind() != SemanticValueKind.EMBEDDED_RESOURCE || value.resource() == null
        ) {
            issues.add(
                issue(
                    "SUBMISSION_EMBEDDED_RESOURCE_REQUIRED",
                    "La relación owned requiere un recurso embebido.",
                    node.key(),
                    relation.iri(),
                    path
                )
            );
            return;
        }
        SemanticResourceSubmission child = value.resource();
        if (
            !child.classIri().equals(relation.rangeClassIri()) &&
            !relation.allowedClasses().isEmpty() &&
            relation
                .allowedClasses()
                .stream()
                .noneMatch(option -> option.iri().equals(child.classIri()))
        ) {
            issues.add(
                issue(
                    "SUBMISSION_RESOURCE_CLASS_INVALID",
                    "La clase del recurso no está admitida para esta relación.",
                    node.key(),
                    relation.iri(),
                    append(path, "resource")
                )
            );
            return;
        }
        List<FormNodeDto> childNodes = List.of();
        if (node.children() != null) {
            childNodes = node.children();
        }
        int issueCount = issues.size();
        validateResource(
            child,
            relation.rangeClassIri(),
            childNodes,
            aggregate,
            depth + 1,
            append(path, "resource"),
            issues
        );
        if (issues.size() == issueCount) {
            validateRecommendedClass(node, relation, child, path, issues);
        }
    }

    private void validateRecommendedClass(
        FormNodeDto node,
        SemanticPropertyDescriptor relation,
        SemanticResourceSubmission child,
        List<Object> path,
        List<FormIssue> issues
    ) {
        FormRecommendation recommendation = node.recommendation();
        if (
            recommendation == null ||
            !"REASONER".equalsIgnoreCase(recommendation.strategy()) ||
            Boolean.TRUE.equals(recommendation.allowManualOverride())
        ) {
            return;
        }
        String targetClassIri = recommendation.targetClassIri();
        if (targetClassIri == null || targetClassIri.isBlank()) {
            targetClassIri = relation.rangeClassIri();
        }
        if (targetClassIri == null) {
            return;
        }
        String resolvedTargetClassIri = targetClassIri;
        var candidates = recommendationService
            .recommend(new OntologyRecommendationRequest(null, null, targetClassIri, child, "es"))
            .recommendations();
        if (resolvedTargetClassIri.equals(child.classIri())) {
            boolean concreteInferencePending =
                Boolean.TRUE.equals(recommendation.autoApply()) &&
                candidates
                    .stream()
                    .anyMatch(
                        candidate ->
                            candidate.inferredByReasoner() && !resolvedTargetClassIri.equals(candidate.iri())
                    );
            if (!concreteInferencePending) {
                return;
            }
        }
        boolean exactSelection = candidates
            .stream()
            .anyMatch(
                candidate -> candidate.inferredByReasoner() && child.classIri().equals(candidate.iri())
            );
        if (!exactSelection) {
            issues.add(
                issue(
                    "SUBMISSION_RECOMMENDATION_CLASS_MISMATCH",
                    "La clasificación seleccionada no coincide con los criterios ingresados.",
                    node.key(),
                    relation.iri(),
                    append(append(path, "resource"), "classIri")
                )
            );
        }
    }

    private AggregateIndex aggregateIndex(
        SemanticResourceSubmission root,
        List<FormNodeDto> formNodes,
        List<FormIssue> issues
    ) {
        Map<String, AggregateResource> resources = new LinkedHashMap<>();
        Map<String, Set<String>> references = new LinkedHashMap<>();
        Set<SemanticResourceSubmission> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        indexResource(root, formNodes, List.of("root"), 0, resources, references, visited, issues);
        Map<String, Set<String>> immutableReferences = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : references.entrySet()) {
            immutableReferences.put(entry.getKey(), Set.copyOf(entry.getValue()));
        }
        return new AggregateIndex(Map.copyOf(resources), Map.copyOf(immutableReferences));
    }

    private void indexResource(
        SemanticResourceSubmission resource,
        List<FormNodeDto> scope,
        List<Object> path,
        int depth,
        Map<String, AggregateResource> resources,
        Map<String, Set<String>> references,
        Set<SemanticResourceSubmission> visited,
        List<FormIssue> issues
    ) {
        if (resource == null || depth > MAX_DEPTH || !visited.add(resource)) {
            return;
        }
        if (resource.id() != null) {
            AggregateResource previous = resources.putIfAbsent(
                resource.id(),
                new AggregateResource(resource.classIri(), path)
            );
            if (previous != null) {
                issues.add(
                    issue(
                        "SUBMISSION_RESOURCE_ID_DUPLICATED",
                        "Dos recursos del envío usan el mismo identificador.",
                        null,
                        null,
                        append(path, "id")
                    )
                );
            }
        }
        Map<String, FormNodeDto> nodes = directPropertyNodes(scope);
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : resource.properties().entrySet()) {
            FormNodeDto node = nodes.get(entry.getKey());
            SemanticPropertyDescriptor descriptor = semanticModel
                .concreteProperty(resource.classIri(), entry.getKey(), "es")
                .orElse(null);
            List<SemanticValueSubmission> values = List.of();
            if (entry.getValue() != null) {
                values = entry.getValue();
            }
            for (int index = 0; index < values.size(); index++) {
                SemanticValueSubmission value = values.get(index);
                if (value == null) {
                    continue;
                }
                if (
                    value.kind() == SemanticValueKind.REFERENCE &&
                    value.referenceIri() != null &&
                    node != null &&
                    descriptor != null &&
                    FormNodeSemanticSettings.ownership(node, descriptor) == SemanticOwnership.REFERENCE &&
                    !"AGGREGATE".equalsIgnoreCase(FormNodeSemanticSettings.catalogSource(node, descriptor)) &&
                    descriptor.rangeClassIri() != null
                ) {
                    references
                        .computeIfAbsent(value.referenceIri(), ignored -> new LinkedHashSet<>())
                        .add(descriptor.rangeClassIri());
                }
                if (value.kind() == SemanticValueKind.EMBEDDED_RESOURCE && value.resource() != null) {
                    List<FormNodeDto> childScope = List.of();
                    if (node != null && node.children() != null) {
                        childScope = node.children();
                    }
                    indexResource(
                        value.resource(),
                        childScope,
                        append(append(append(path, entry.getKey()), index), "resource"),
                        depth + 1,
                        resources,
                        references,
                        visited,
                        issues
                    );
                }
            }
        }
    }

    private Map<String, FormNodeDto> directPropertyNodes(List<FormNodeDto> nodes) {
        Map<String, FormNodeDto> result = new LinkedHashMap<>();
        List<FormNodeDto> safeNodes = List.of();
        if (nodes != null) {
            safeNodes = nodes;
        }
        collectPropertyNodes(safeNodes, result);
        return result;
    }

    private void collectPropertyNodes(List<FormNodeDto> nodes, Map<String, FormNodeDto> target) {
        for (FormNodeDto node : nodes) {
            if (node == null || node.type() == null) {
                continue;
            }
            if (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) {
                if (node.propertyIri() != null) {
                    target.putIfAbsent(node.propertyIri(), node);
                }
            } else {
                List<FormNodeDto> children = List.of();
                if (node.children() != null) {
                    children = node.children();
                }
                collectPropertyNodes(children, target);
            }
        }
    }

    private String invalidDatatypeMessage(String datatype) {
        if (datatype == null) {
            return "El valor no coincide con el tipo de dato esperado.";
        }
        if (datatype.endsWith("#positiveInteger")) {
            return "Ingresá un número entero mayor que 0.";
        }
        if (datatype.endsWith("#nonNegativeInteger")) {
            return "Ingresá un número entero mayor o igual a 0.";
        }
        if (datatype.endsWith("#anyURI")) {
            return "Ingresá una URI absoluta válida, por ejemplo https://ejemplo.org.";
        }
        if (datatype.endsWith("#integer") || datatype.endsWith("#int") || datatype.endsWith("#long")) {
            return "Ingresá un número entero válido.";
        }
        return "El valor no coincide con el tipo de dato esperado.";
    }

    private boolean validLiteral(Object value, String datatype) {
        if (value == null) {
            return false;
        }
        if (
            datatype == null ||
            datatype.endsWith("#string") ||
            datatype.endsWith("#normalizedString") ||
            datatype.endsWith("#token")
        ) {
            return value instanceof String;
        }
        if (datatype.endsWith("#boolean")) {
            return value instanceof Boolean;
        }
        if (
            datatype.endsWith("#integer") ||
            datatype.endsWith("#int") ||
            datatype.endsWith("#long") ||
            datatype.endsWith("#nonNegativeInteger") ||
            datatype.endsWith("#positiveInteger")
        ) {
            BigDecimal number = decimal(value);
            if (number == null || number.stripTrailingZeros().scale() > 0) {
                return false;
            }
            if (datatype.endsWith("#positiveInteger")) {
                return number.signum() > 0;
            }
            if (datatype.endsWith("#nonNegativeInteger")) {
                return number.signum() >= 0;
            }
            return true;
        }
        if (datatype.endsWith("#decimal") || datatype.endsWith("#double") || datatype.endsWith("#float")) {
            return decimal(value) != null;
        }
        if (datatype.endsWith("#anyURI")) {
            return value instanceof String text && validIri(text);
        }
        if (datatype.endsWith("#date")) {
            try {
                LocalDate.parse(String.valueOf(value));
                return true;
            } catch (DateTimeParseException exception) {
                return false;
            }
        }
        if (datatype.endsWith("#dateTime") || datatype.endsWith("#dateTimeStamp")) {
            try {
                OffsetDateTime.parse(String.valueOf(value));
                return true;
            } catch (DateTimeParseException exception) {
                return false;
            }
        }
        return value instanceof String || value instanceof Number || value instanceof Boolean;
    }

    private BigDecimal decimal(Object value) {
        if (!(value instanceof Number)) {
            return null;
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private void validateIdentifier(String value, List<Object> path, List<FormIssue> issues) {
        if (value != null && (!validIri(value) || value.length() > 1000)) {
            issues.add(
                issue(
                    "SUBMISSION_RESOURCE_ID_INVALID",
                    "No se pudo identificar correctamente el elemento.",
                    null,
                    null,
                    path
                )
            );
        }
    }

    private boolean validIri(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            URI iri = URI.create(value);
            return iri.isAbsolute() && !"javascript".equalsIgnoreCase(iri.getScheme());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private List<Object> append(List<Object> source, Object value) {
        List<Object> result = new ArrayList<>(source);
        result.add(value);
        return List.copyOf(result);
    }

    private FormIssue issue(
        String code,
        String message,
        String nodeKey,
        String propertyIri,
        List<Object> path
    ) {
        return new FormIssue(code, "VIOLATION", message, nodeKey, path, propertyIri);
    }

    private FormMakerException invalid(List<FormIssue> issues) {
        String message = "Revisá los datos ingresados antes de continuar.";
        return new FormMakerException(
            FormMakerException.Category.UNPROCESSABLE_ENTITY,
            "SEMANTIC_SUBMISSION_INVALID",
            message,
            issues
        );
    }

    public record ValidatedSubmission(
        FormDefinitionService.PublishedForm form,
        SemanticResourceSubmission root
    ) {}

    private record AggregateIndex(
        Map<String, AggregateResource> resources,
        Map<String, Set<String>> references
    ) {
        private boolean referenceCompatible(
            String iri,
            String targetClassIri,
            SemanticModelRegistry semanticModel
        ) {
            Set<String> classes = references.getOrDefault(iri, Set.of());
            if (targetClassIri == null) {
                return !classes.isEmpty();
            }
            for (String classIri : classes) {
                if (semanticModel.isSubclassOrSame(classIri, targetClassIri)) {
                    return true;
                }
            }
            return false;
        }
    }

    private record AggregateResource(String classIri, List<Object> dataPath) {}
}
