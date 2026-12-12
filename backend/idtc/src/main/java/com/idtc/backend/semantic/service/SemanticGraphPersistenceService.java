package com.idtc.backend.semantic.service;

import static com.idtc.formmaker.form.service.FormNodeSemanticSettings.childNodes;
import static com.idtc.formmaker.form.service.FormNodeSemanticSettings.directNodes;

import com.idtc.backend.semantic.model.ExtensibleSemanticResource;
import com.idtc.backend.semantic.model.SemanticEditableResource;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormNodeLayout;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.service.DefaultExpressionValueService;
import com.idtc.formmaker.form.service.FormNodeSemanticSettings;
import com.idtc.formmaker.form.service.SystemManagedValueService;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import cz.cvut.kbss.ontodriver.model.Literal;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class SemanticGraphPersistenceService {

    private static final String INTERNAL_RELATION_ORDER = Vocabulary.APP + "ordenRelacion";
    private static final DateTimeFormatter XSD_DATE_TIME = new DateTimeFormatterBuilder()
        .append(DateTimeFormatter.ISO_LOCAL_DATE)
        .appendLiteral('T')
        .appendValue(ChronoField.HOUR_OF_DAY, 2)
        .appendLiteral(':')
        .appendValue(ChronoField.MINUTE_OF_HOUR, 2)
        .appendLiteral(':')
        .appendValue(ChronoField.SECOND_OF_MINUTE, 2)
        .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
        .appendOffsetId()
        .toFormatter();

    private final AcademicGraphRepository repository;
    private final SemanticModelRegistry semanticModel;
    private final SystemManagedValueService managedValues;
    private final DefaultExpressionValueService defaultValues;
    private final SemanticMappedPropertyAccessor mappedProperties = new SemanticMappedPropertyAccessor();

    public SemanticGraphPersistenceService(
        AcademicGraphRepository repository,
        SemanticModelRegistry semanticModel,
        SystemManagedValueService managedValues,
        DefaultExpressionValueService defaultValues
    ) {
        this.repository = repository;
        this.semanticModel = semanticModel;
        this.managedValues = managedValues;
        this.defaultValues = defaultValues;
    }

    public GraphChanges apply(
        ExtensibleSemanticResource target,
        String contextClassIri,
        SemanticResourceSubmission submission,
        List<FormNodeDto> formNodes,
        URI aggregateRoot
    ) {
        GraphChanges changes = new GraphChanges();
        SemanticResourceSubmission normalized = normalizeOwnedIdentifiers(
            submission,
            contextClassIri,
            formNodes,
            aggregateRoot
        );
        applyResource(target, contextClassIri, normalized, formNodes, aggregateRoot, changes);
        if (!changes.removals.isEmpty()) {
            Map<URI, SemanticEditableResource> pending = new LinkedHashMap<>();
            for (SemanticEditableResource resource : changes.resources) {
                pending.put(resource.getId(), resource);
            }
            retainLiveOwnedResources(
                target,
                contextClassIri,
                formNodes,
                aggregateRoot,
                changes,
                pending,
                new HashSet<>()
            );
        }
        return changes;
    }

    public GraphChanges applyFull(
        ExtensibleSemanticResource target,
        String contextClassIri,
        SemanticResourceSubmission submission,
        URI aggregateRoot
    ) {
        return apply(
            target,
            contextClassIri,
            submission,
            syntheticNodes(submission, contextClassIri),
            aggregateRoot
        );
    }

    public SemanticResourceSubmission readForForm(
        ExtensibleSemanticResource resource,
        String classIri,
        List<FormNodeDto> formNodes,
        URI aggregateRoot
    ) {
        return readResource(resource, classIri, classIri, formNodes, aggregateRoot, false, new HashSet<>());
    }

    public SemanticResourceSubmission readFull(
        ExtensibleSemanticResource resource,
        String classIri,
        URI aggregateRoot
    ) {
        return readResource(resource, classIri, classIri, List.of(), aggregateRoot, true, new HashSet<>());
    }

    public SemanticResourceSubmission projectToClass(
        SemanticResourceSubmission source,
        String targetClassIri
    ) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>();
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : source.properties().entrySet()) {
            if (semanticModel.property(targetClassIri, entry.getKey(), "es").isPresent()) {
                properties.put(entry.getKey(), entry.getValue());
            }
        }
        return new SemanticResourceSubmission(null, targetClassIri, properties);
    }

    public SemanticResourceSubmission projectForForm(
        SemanticResourceSubmission source,
        String targetClassIri,
        List<FormNodeDto> formNodes
    ) {
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>();
        for (Map.Entry<String, FormNodeDto> entry : nodes.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue().managedBySystem())) {
                continue;
            }
            List<SemanticValueSubmission> sourceValues = source.properties().get(entry.getKey());
            if (sourceValues == null) {
                continue;
            }
            List<SemanticValueSubmission> projected = new ArrayList<>();
            for (SemanticValueSubmission value : sourceValues) {
                if (
                    value != null &&
                    value.kind() == SemanticValueKind.EMBEDDED_RESOURCE &&
                    value.resource() != null
                ) {
                    SemanticResourceSubmission child = projectForForm(
                        value.resource(),
                        value.resource().classIri(),
                        childNodes(entry.getValue())
                    );
                    projected.add(SemanticValueSubmission.ofResource(child));
                } else if (value != null) {
                    projected.add(value);
                }
            }
            properties.put(entry.getKey(), List.copyOf(projected));
        }
        return new SemanticResourceSubmission(source.id(), targetClassIri, properties, source.sourceId());
    }

    private SemanticResourceSubmission normalizeOwnedIdentifiers(
        SemanticResourceSubmission source,
        String contextClassIri,
        List<FormNodeDto> formNodes,
        URI aggregateRoot
    ) {
        Map<SemanticResourceSubmission, String> normalizedIds = new IdentityHashMap<>();
        Map<String, String> referenceRemapping = new LinkedHashMap<>();
        normalizedIds.put(source, aggregateRoot.toString());
        if (source.id() != null) {
            referenceRemapping.put(source.id(), aggregateRoot.toString());
        }
        indexOwnedIdentifiers(
            source,
            contextClassIri,
            formNodes,
            aggregateRoot,
            normalizedIds,
            referenceRemapping
        );
        return normalizeResource(source, normalizedIds, referenceRemapping);
    }

    private void indexOwnedIdentifiers(
        SemanticResourceSubmission source,
        String contextClassIri,
        List<FormNodeDto> formNodes,
        URI aggregateRoot,
        Map<SemanticResourceSubmission, String> normalizedIds,
        Map<String, String> referenceRemapping
    ) {
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        for (Map.Entry<String, FormNodeDto> entry : nodes.entrySet()) {
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(source.classIri(), entry.getKey(), "es")
                .or(() -> semanticModel.property(contextClassIri, entry.getKey(), "es"))
                .or(() -> semanticModel.property(null, entry.getKey(), "es"))
                .orElse(null);
            if (
                descriptor == null ||
                FormNodeSemanticSettings.ownership(entry.getValue(), descriptor) != SemanticOwnership.OWNED
            ) {
                continue;
            }
            for (SemanticValueSubmission value : source
                .properties()
                .getOrDefault(entry.getKey(), List.of())) {
                if (
                    value == null ||
                    value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                    value.resource() == null
                ) {
                    continue;
                }
                SemanticResourceSubmission child = value.resource();
                if (normalizedIds.containsKey(child)) {
                    continue;
                }
                String normalizedId = ownedId(aggregateRoot, entry.getKey(), child.id()).toString();
                normalizedIds.put(child, normalizedId);
                if (child.id() != null) {
                    referenceRemapping.put(child.id(), normalizedId);
                }
                String childContextClass;
                if (child.classIri() != null && semanticModel.isKnownClass(child.classIri())) {
                    childContextClass = child.classIri();
                } else {
                    childContextClass = descriptor.rangeClassIri();
                }
                indexOwnedIdentifiers(
                    child,
                    childContextClass,
                    childNodes(entry.getValue()),
                    aggregateRoot,
                    normalizedIds,
                    referenceRemapping
                );
            }
        }
    }

    private SemanticResourceSubmission normalizeResource(
        SemanticResourceSubmission source,
        Map<SemanticResourceSubmission, String> normalizedIds,
        Map<String, String> referenceRemapping
    ) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>();
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : source.properties().entrySet()) {
            List<SemanticValueSubmission> values = new ArrayList<>();
            for (SemanticValueSubmission value : entry.getValue()) {
                if (value == null || value.kind() == null) {
                    continue;
                }
                if (value.kind() == SemanticValueKind.LITERAL) {
                    values.add(SemanticValueSubmission.ofLiteral(value.literal()));
                    continue;
                }
                if (value.kind() == SemanticValueKind.REFERENCE) {
                    String reference = referenceRemapping.get(value.referenceIri());
                    if (reference == null) {
                        reference = value.referenceIri();
                    }
                    values.add(SemanticValueSubmission.ofReference(reference));
                    continue;
                }
                if (value.resource() != null) {
                    values.add(
                        SemanticValueSubmission.ofResource(
                            normalizeResource(value.resource(), normalizedIds, referenceRemapping)
                        )
                    );
                }
            }
            properties.put(entry.getKey(), List.copyOf(values));
        }
        String normalizedId = normalizedIds.get(source);
        if (normalizedId == null) {
            normalizedId = source.id();
        }
        return new SemanticResourceSubmission(normalizedId, source.classIri(), properties, source.sourceId());
    }

    private void applyResource(
        ExtensibleSemanticResource target,
        String contextClassIri,
        SemanticResourceSubmission submission,
        List<FormNodeDto> formNodes,
        URI aggregateRoot,
        GraphChanges changes
    ) {
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        for (Map.Entry<String, FormNodeDto> entry : nodes.entrySet()) {
            String propertyIri = entry.getKey();
            FormNodeDto node = entry.getValue();
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(submission.classIri(), propertyIri, "es")
                .or(() -> semanticModel.property(contextClassIri, propertyIri, "es"))
                .or(() -> semanticModel.property(null, propertyIri, "es"))
                .orElse(null);
            if (descriptor == null) {
                continue;
            }
            if (Boolean.TRUE.equals(node.managedBySystem())) {
                applyManagedValue(target, contextClassIri, node, descriptor, aggregateRoot, changes);
                continue;
            }
            boolean submitted = submission.properties().containsKey(propertyIri);
            if (Boolean.TRUE.equals(node.readOnly())) {
                if (defaultValues.isReactive(node.defaultExpression())) {
                    replaceLiterals(
                        target,
                        propertyIri,
                        descriptor,
                        defaultValues.resolveReactive(contextClassIri, node, submission, formNodes)
                    );
                    continue;
                }
                if (node.defaultValue() != null) {
                    replaceLiterals(
                        target,
                        propertyIri,
                        descriptor,
                        List.of(SemanticValueSubmission.ofLiteral(node.defaultValue()))
                    );
                    continue;
                }
                if (!submitted) {
                    continue;
                }
                List<SemanticValueSubmission> submittedValues = submission.properties().get(propertyIri);
                if (submittedValues == null) {
                    submittedValues = List.of();
                }
                List<SemanticValueSubmission> currentValues = readPropertyValues(
                    target,
                    contextClassIri,
                    propertyIri,
                    node,
                    descriptor,
                    aggregateRoot,
                    new HashSet<>()
                );
                if (!sameValues(currentValues, submittedValues)) {
                    throw new ReadOnlyFieldException(propertyIri);
                }
                continue;
            }
            List<SemanticValueSubmission> submittedValues = submission.properties().get(propertyIri);
            if (submittedValues == null) {
                submittedValues = List.of();
            }
            if (descriptor.kind() == SemanticPropertyKind.DATATYPE) {
                replaceLiterals(target, propertyIri, descriptor, submittedValues);
                continue;
            }
            replaceRelation(
                target,
                contextClassIri,
                descriptor,
                node,
                submittedValues,
                aggregateRoot,
                changes
            );
        }
    }

    private void applyManagedValue(
        ExtensibleSemanticResource target,
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor descriptor,
        URI aggregateRoot,
        GraphChanges changes
    ) {
        String resourceId = null;
        if (target.getId() != null) {
            resourceId = target.getId().toString();
        }
        List<SemanticValueSubmission> values = managedValues
            .resolve(contextClassIri, node, descriptor, resourceId, Map.of())
            .orElse(null);
        if (values == null) {
            return;
        }
        if (descriptor.kind() == SemanticPropertyKind.DATATYPE) {
            replaceLiterals(target, descriptor.iri(), descriptor, values);
            return;
        }
        replaceRelation(target, contextClassIri, descriptor, node, values, aggregateRoot, changes);
    }

    private void replaceLiterals(
        ExtensibleSemanticResource target,
        String propertyIri,
        SemanticPropertyDescriptor descriptor,
        List<SemanticValueSubmission> submittedValues
    ) {
        List<Object> values = new ArrayList<>();
        for (SemanticValueSubmission value : submittedValues) {
            if (value == null || value.kind() != SemanticValueKind.LITERAL || value.literal() == null) {
                continue;
            }
            values.add(convertLiteral(value.literal(), descriptor.datatype()));
        }
        if (mappedProperties.writeLiteral(target, propertyIri, values)) {
            return;
        }
        target.getProperties().remove(propertyIri);
        if (!values.isEmpty()) {
            target.getProperties().put(propertyIri, new LinkedHashSet<>(values));
        }
    }

    private void replaceRelation(
        ExtensibleSemanticResource target,
        String contextClassIri,
        SemanticPropertyDescriptor descriptor,
        FormNodeDto node,
        List<SemanticValueSubmission> submittedValues,
        URI aggregateRoot,
        GraphChanges changes
    ) {
        if (mappedProperties.writeReference(target, descriptor.iri(), submittedValues)) {
            return;
        }
        SemanticOwnership ownership = FormNodeSemanticSettings.ownership(node, descriptor);
        Set<Object> previous = target.getProperties().get(descriptor.iri());
        if (previous == null) {
            previous = Set.of();
        }
        LinkedHashSet<Object> stored = new LinkedHashSet<>();
        if (ownership == SemanticOwnership.REFERENCE) {
            for (SemanticValueSubmission value : submittedValues) {
                if (
                    value == null ||
                    value.kind() != SemanticValueKind.REFERENCE ||
                    value.referenceIri() == null
                ) {
                    continue;
                }
                stored.add(URI.create(value.referenceIri()));
            }
        } else if (ownership == SemanticOwnership.OWNED) {
            int order = 0;
            for (SemanticValueSubmission value : submittedValues) {
                if (
                    value == null ||
                    value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                    value.resource() == null
                ) {
                    continue;
                }
                SemanticResourceSubmission childSubmission = value.resource();
                URI childId = ownedId(aggregateRoot, descriptor.iri(), childSubmission.id());
                SemanticEditableResource child = repository.findSemanticResource(childId).orElse(null);
                if (child == null) {
                    child = new SemanticEditableResource();
                    child.setId(childId);
                }
                setConcreteType(child, childSubmission.classIri(), descriptor.rangeClassIri());
                String childContextClass;
                if (
                    childSubmission.classIri() != null &&
                    semanticModel.isKnownClass(childSubmission.classIri())
                ) {
                    childContextClass = childSubmission.classIri();
                } else {
                    childContextClass = descriptor.rangeClassIri();
                }
                applyResource(
                    child,
                    childContextClass,
                    childSubmission,
                    childNodes(node),
                    aggregateRoot,
                    changes
                );
                addTypesImpliedByProperties(child, childSubmission, descriptor.rangeClassIri());
                setRelationOrder(child, order);
                order++;
                changes.addResource(child);
                stored.add(childId);
            }
            for (Object previousValue : previous) {
                if (!(previousValue instanceof URI previousId)) {
                    continue;
                }
                if (
                    !stored.contains(previousId) &&
                    isOwnedByRelation(previousId, aggregateRoot, descriptor.iri())
                ) {
                    collectOwnedRemoval(
                        previousId,
                        descriptor.rangeClassIri(),
                        childNodes(node),
                        aggregateRoot,
                        changes,
                        new HashSet<>()
                    );
                }
            }
        }
        target.getProperties().remove(descriptor.iri());
        if (!stored.isEmpty()) {
            target.getProperties().put(descriptor.iri(), stored);
        }
    }

    private SemanticResourceSubmission readResource(
        ExtensibleSemanticResource resource,
        String classIri,
        String semanticContextClassIri,
        List<FormNodeDto> formNodes,
        URI aggregateRoot,
        boolean includeUnmanaged,
        Set<URI> visited
    ) {
        if (resource == null || resource.getId() == null) {
            return null;
        }
        if (!visited.add(resource.getId())) {
            return new SemanticResourceSubmission(resource.getId().toString(), classIri, Map.of());
        }
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        Map<String, List<SemanticValueSubmission>> values = new LinkedHashMap<>();
        addMappedValues(resource, classIri, values, nodes, includeUnmanaged);
        for (Map.Entry<String, Set<Object>> entry : resource.getProperties().entrySet()) {
            String propertyIri = entry.getKey();
            if (INTERNAL_RELATION_ORDER.equals(propertyIri)) {
                continue;
            }
            FormNodeDto node = nodes.get(propertyIri);
            if (!includeUnmanaged && node == null) {
                continue;
            }
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(classIri, propertyIri, "es")
                .or(() -> semanticModel.property(semanticContextClassIri, propertyIri, "es"))
                .or(() -> semanticModel.property(null, propertyIri, "es"))
                .orElse(null);
            if (descriptor == null) {
                if (includeUnmanaged) {
                    values.put(propertyIri, literalValues(entry.getValue()));
                }
                continue;
            }
            values.put(
                propertyIri,
                storedValues(entry.getValue(), descriptor, node, aggregateRoot, includeUnmanaged, visited)
            );
        }
        values.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        return new SemanticResourceSubmission(resource.getId().toString(), classIri, values);
    }

    private List<SemanticValueSubmission> storedValues(
        Set<Object> stored,
        SemanticPropertyDescriptor descriptor,
        FormNodeDto node,
        URI aggregateRoot,
        boolean includeUnmanaged,
        Set<URI> visited
    ) {
        List<Object> ordered = new ArrayList<>(stored);
        if (descriptor.kind() == SemanticPropertyKind.OBJECT) {
            ordered.sort(Comparator.comparingInt(this::storedOrder));
        }
        List<SemanticValueSubmission> values = new ArrayList<>();
        for (Object item : ordered) {
            if (item instanceof Literal literal) {
                values.add(SemanticValueSubmission.ofLiteral(literal.getLexicalForm()));
                continue;
            }
            if (!(item instanceof URI iri)) {
                values.add(SemanticValueSubmission.ofLiteral(item));
                continue;
            }
            boolean owned = false;
            if (node != null) {
                SemanticOwnership configured = FormNodeSemanticSettings.ownership(node, descriptor);
                owned = configured == SemanticOwnership.OWNED;
            } else if (descriptor.ownership() == SemanticOwnership.OWNED) {
                owned =
                    isOwnedByRelation(iri, aggregateRoot, descriptor.iri()) &&
                    repository.findSemanticResource(iri).isPresent();
            } else if (
                includeUnmanaged &&
                descriptor.ownership() != SemanticOwnership.REFERENCE &&
                isOwnedByRelation(iri, aggregateRoot, descriptor.iri())
            ) {
                owned = repository.findSemanticResource(iri).isPresent();
            }
            if (!owned) {
                values.add(SemanticValueSubmission.ofReference(iri.toString()));
                continue;
            }
            SemanticEditableResource child = repository.findSemanticResource(iri).orElse(null);
            if (child == null) {
                continue;
            }
            String childClass = concreteClass(child, descriptor.rangeClassIri());
            SemanticResourceSubmission childSubmission = readResource(
                child,
                childClass,
                childClass,
                childNodes(node),
                aggregateRoot,
                includeUnmanaged,
                visited
            );
            if (childSubmission != null) {
                values.add(SemanticValueSubmission.ofResource(childSubmission));
            }
        }
        return List.copyOf(values);
    }

    private void addTypesImpliedByProperties(
        SemanticEditableResource target,
        SemanticResourceSubmission submission,
        String expectedClass
    ) {
        if (expectedClass == null) {
            return;
        }
        LinkedHashSet<String> impliedTypes = new LinkedHashSet<>();
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : submission.properties().entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(expectedClass, entry.getKey(), "es")
                .orElse(null);
            if (descriptor == null || descriptor.applicableClassIris() == null) {
                continue;
            }
            List<String> implied = descriptor
                .applicableClassIris()
                .stream()
                .filter(type -> !type.equals(expectedClass))
                .filter(type -> semanticModel.isSubclassOrSame(type, expectedClass))
                .distinct()
                .toList();
            if (implied.size() == 1) {
                impliedTypes.add(implied.getFirst());
            }
        }
        if (impliedTypes.size() == 1) {
            String singleType = impliedTypes.iterator().next();
            target
                .getTypes()
                .removeIf(
                    type ->
                        semanticModel.isKnownClass(type) &&
                        semanticModel.isSubclassOrSame(type, expectedClass) &&
                        !type.equals(singleType) &&
                        !semanticModel.isSubclassOrSame(type, singleType) &&
                        !semanticModel.isSubclassOrSame(singleType, type)
                );
            target.getTypes().add(singleType);
        } else {
            target.getTypes().addAll(impliedTypes);
        }
    }

    private List<SemanticValueSubmission> readPropertyValues(
        ExtensibleSemanticResource resource,
        String classIri,
        String propertyIri,
        FormNodeDto node,
        SemanticPropertyDescriptor descriptor,
        URI aggregateRoot,
        Set<URI> visited
    ) {
        List<SemanticValueSubmission> mapped = mappedProperties.read(resource, propertyIri);
        if (mapped != null) {
            return mapped;
        }
        Set<Object> stored = resource.getProperties().get(propertyIri);
        if (stored == null) {
            return List.of();
        }
        return storedValues(stored, descriptor, node, aggregateRoot, false, visited);
    }

    private void addMappedValues(
        ExtensibleSemanticResource resource,
        String classIri,
        Map<String, List<SemanticValueSubmission>> target,
        Map<String, FormNodeDto> nodes,
        boolean includeUnmanaged
    ) {
        for (String propertyIri : mappedProperties.properties(resource)) {
            if (!includeUnmanaged && !nodes.containsKey(propertyIri)) {
                continue;
            }
            List<SemanticValueSubmission> value = mappedProperties.read(resource, propertyIri);
            if (value != null && !value.isEmpty()) {
                target.put(propertyIri, value);
            }
        }
    }

    private void collectOwnedRemoval(
        URI id,
        String expectedClass,
        List<FormNodeDto> formNodes,
        URI aggregateRoot,
        GraphChanges changes,
        Set<URI> visited
    ) {
        if (!visited.add(id)) {
            return;
        }
        SemanticEditableResource resource = repository.findSemanticResource(id).orElse(null);
        if (resource != null) {
            String concreteClass = concreteClass(resource, expectedClass);
            Map<String, FormNodeDto> nodes = directNodes(formNodes);
            for (Map.Entry<String, Set<Object>> entry : resource.getProperties().entrySet()) {
                SemanticPropertyDescriptor descriptor = semanticModel
                    .property(concreteClass, entry.getKey(), "es")
                    .or(() -> semanticModel.property(expectedClass, entry.getKey(), "es"))
                    .or(() -> semanticModel.property(null, entry.getKey(), "es"))
                    .orElse(null);
                FormNodeDto node = nodes.get(entry.getKey());
                if (
                    descriptor == null ||
                    descriptor.kind() != SemanticPropertyKind.OBJECT ||
                    FormNodeSemanticSettings.ownership(node, descriptor) != SemanticOwnership.OWNED
                ) {
                    continue;
                }
                for (Object value : entry.getValue()) {
                    if (
                        value instanceof URI childId &&
                        isOwnedByRelation(childId, aggregateRoot, entry.getKey())
                    ) {
                        collectOwnedRemoval(
                            childId,
                            descriptor.rangeClassIri(),
                            childNodes(node),
                            aggregateRoot,
                            changes,
                            visited
                        );
                    }
                }
            }
        }
        changes.mark(SemanticEditableResource.class, id);
    }

    private void retainLiveOwnedResources(
        ExtensibleSemanticResource resource,
        String contextClass,
        List<FormNodeDto> formNodes,
        URI aggregateRoot,
        GraphChanges changes,
        Map<URI, SemanticEditableResource> pending,
        Set<URI> visited
    ) {
        if (!visited.add(resource.getId())) {
            return;
        }
        changes.removals.remove(resource.getId());
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        for (Map.Entry<String, Set<Object>> entry : resource.getProperties().entrySet()) {
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(contextClass, entry.getKey(), "es")
                .or(() -> semanticModel.property(null, entry.getKey(), "es"))
                .orElse(null);
            FormNodeDto node = nodes.get(entry.getKey());
            if (
                descriptor == null ||
                descriptor.kind() != SemanticPropertyKind.OBJECT ||
                FormNodeSemanticSettings.ownership(node, descriptor) != SemanticOwnership.OWNED
            ) {
                continue;
            }
            for (Object value : entry.getValue()) {
                if (
                    !(value instanceof URI childId) ||
                    !isOwnedByRelation(childId, aggregateRoot, entry.getKey())
                ) {
                    continue;
                }
                SemanticEditableResource child = pending.get(childId);
                if (child == null) {
                    child = repository.findSemanticResource(childId).orElse(null);
                }
                if (child != null) {
                    retainLiveOwnedResources(
                        child,
                        concreteClass(child, descriptor.rangeClassIri()),
                        childNodes(node),
                        aggregateRoot,
                        changes,
                        pending,
                        visited
                    );
                }
            }
        }
    }

    private List<FormNodeDto> syntheticNodes(SemanticResourceSubmission resource, String contextClassIri) {
        List<FormNodeDto> nodes = new ArrayList<>();
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : resource.properties().entrySet()) {
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(resource.classIri(), entry.getKey(), "es")
                .or(() -> semanticModel.property(contextClassIri, entry.getKey(), "es"))
                .or(() -> semanticModel.property(null, entry.getKey(), "es"))
                .orElse(null);
            if (descriptor == null) {
                continue;
            }
            if (descriptor.kind() == SemanticPropertyKind.OBJECT) {
                Map<String, FormNodeDto> mergedChildren = mergeEmbeddedChildren(
                    entry.getValue(),
                    descriptor.rangeClassIri()
                );
                SemanticOwnership ownership = SemanticOwnership.REFERENCE;
                List<FormNodeDto> children = List.of();
                if (!mergedChildren.isEmpty() || hasEmbeddedResource(entry.getValue())) {
                    ownership = SemanticOwnership.OWNED;
                    children = List.copyOf(mergedChildren.values());
                }
                nodes.add(syntheticFormNode(entry.getKey(), FormNodeType.RELATION, ownership, children));
            } else {
                nodes.add(syntheticFormNode(entry.getKey(), FormNodeType.PROPERTY, null, List.of()));
            }
        }
        return List.copyOf(nodes);
    }

    private boolean hasEmbeddedResource(List<SemanticValueSubmission> values) {
        for (SemanticValueSubmission value : values) {
            if (
                value != null &&
                value.kind() == SemanticValueKind.EMBEDDED_RESOURCE &&
                value.resource() != null
            ) {
                return true;
            }
        }
        return false;
    }

    private Map<String, FormNodeDto> mergeEmbeddedChildren(
        List<SemanticValueSubmission> values,
        String rangeClassIri
    ) {
        Map<String, FormNodeDto> mergedChildren = new LinkedHashMap<>();
        for (SemanticValueSubmission value : values) {
            if (
                value == null ||
                value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                value.resource() == null
            ) {
                continue;
            }
            List<FormNodeDto> resourceChildren = syntheticNodes(value.resource(), rangeClassIri);
            for (FormNodeDto child : resourceChildren) {
                String childKey = child.key();
                if (child.propertyIri() != null) {
                    childKey = child.propertyIri();
                }
                if (!mergedChildren.containsKey(childKey)) {
                    mergedChildren.put(childKey, child);
                } else {
                    FormNodeDto existing = mergedChildren.get(childKey);
                    if (existing.type() == FormNodeType.RELATION && child.type() == FormNodeType.RELATION) {
                        mergedChildren.put(childKey, mergeSyntheticNodes(existing, child));
                    }
                }
            }
        }
        return mergedChildren;
    }

    private FormNodeDto syntheticFormNode(
        String propertyIri,
        FormNodeType type,
        SemanticOwnership ownership,
        List<FormNodeDto> children
    ) {
        return new FormNodeDto(
            "full-" + localName(propertyIri),
            type,
            propertyIri,
            null,
            null,
            Map.of(),
            Map.of(),
            null,
            FormNodeLayout.fullWidth(),
            null,
            false,
            false,
            false,
            false,
            true,
            true,
            null,
            null,
            null,
            null,
            ownership,
            null,
            false,
            null,
            null,
            Map.of(),
            children
        );
    }

    private FormNodeDto mergeSyntheticNodes(FormNodeDto existing, FormNodeDto additional) {
        if (existing.children().isEmpty()) {
            return existing.withChildren(additional.children());
        }
        if (additional.children().isEmpty()) {
            return existing;
        }
        Map<String, FormNodeDto> merged = new LinkedHashMap<>();
        for (FormNodeDto child : existing.children()) {
            String childKey;
            if (child.propertyIri() != null) {
                childKey = child.propertyIri();
            } else {
                childKey = child.key();
            }
            merged.put(childKey, child);
        }
        for (FormNodeDto child : additional.children()) {
            String childKey;
            if (child.propertyIri() != null) {
                childKey = child.propertyIri();
            } else {
                childKey = child.key();
            }
            if (!merged.containsKey(childKey)) {
                merged.put(childKey, child);
            } else {
                FormNodeDto existingChild = merged.get(childKey);
                if (existingChild.type() == FormNodeType.RELATION && child.type() == FormNodeType.RELATION) {
                    merged.put(childKey, mergeSyntheticNodes(existingChild, child));
                }
            }
        }
        return existing.withChildren(List.copyOf(merged.values()));
    }

    private String concreteClass(SemanticEditableResource resource, String expectedClass) {
        if (expectedClass == null) {
            return null;
        }
        LinkedHashSet<String> propertyImpliedTypes = new LinkedHashSet<>();
        for (Map.Entry<String, Set<Object>> entry : resource.getProperties().entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(expectedClass, entry.getKey(), "es")
                .orElse(null);
            if (descriptor == null || descriptor.applicableClassIris() == null) {
                continue;
            }
            List<String> implied = descriptor
                .applicableClassIris()
                .stream()
                .filter(type -> !type.equals(expectedClass))
                .filter(type -> semanticModel.isSubclassOrSame(type, expectedClass))
                .distinct()
                .toList();
            if (implied.size() == 1) {
                propertyImpliedTypes.add(implied.getFirst());
            }
        }
        LinkedHashSet<String> compatibleTypes = resource
            .getTypes()
            .stream()
            .filter(semanticModel::isKnownClass)
            .filter(type -> semanticModel.isSubclassOrSame(type, expectedClass))
            .collect(Collectors.toCollection(LinkedHashSet::new));
        compatibleTypes.addAll(propertyImpliedTypes);

        List<String> compatible = compatibleTypes.stream().sorted().toList();
        List<String> concrete = compatible
            .stream()
            .filter(type -> !type.equals(expectedClass))
            .toList();
        if (concrete.isEmpty()) {
            return expectedClass;
        }
        for (String candidate : concrete) {
            boolean mostSpecific = concrete
                .stream()
                .allMatch(
                    other -> candidate.equals(other) || semanticModel.isSubclassOrSame(candidate, other)
                );
            if (mostSpecific) {
                return candidate;
            }
        }
        if (propertyImpliedTypes.size() == 1) {
            String propertyType = propertyImpliedTypes.iterator().next();
            if (concrete.contains(propertyType)) {
                return propertyType;
            }
        }
        //un recurso puede tener varios tipos inferidos que no heredan entre sí;
        //la clase base conserva las propiedades válidas de todos esos perfiles;
        return expectedClass;
    }

    private void setConcreteType(
        SemanticEditableResource resource,
        String submittedClass,
        String expectedClass
    ) {
        resource
            .getTypes()
            .removeIf(
                type ->
                    semanticModel.isKnownClass(type) &&
                    expectedClass != null &&
                    semanticModel.isSubclassOrSame(type, expectedClass)
            );
        String selected = expectedClass;
        if (
            submittedClass != null &&
            semanticModel.isKnownClass(submittedClass) &&
            semanticModel.isSubclassOrSame(submittedClass, expectedClass)
        ) {
            selected = submittedClass;
        }
        if (selected != null) {
            resource.getTypes().add(selected);
        }
    }

    private URI ownedId(URI aggregateRoot, String propertyIri, String submittedId) {
        if (submittedId != null) {
            try {
                URI parsed = URI.create(submittedId);
                if (isOwnedByRelation(parsed, aggregateRoot, propertyIri)) {
                    return parsed;
                }
            } catch (IllegalArgumentException ignored) {}
        }
        return URI.create(aggregateRoot + "/owned/" + localName(propertyIri) + "/" + UUID.randomUUID());
    }

    private boolean isOwnedByRelation(URI id, URI aggregateRoot, String propertyIri) {
        if (id == null || aggregateRoot == null || propertyIri == null) {
            return false;
        }
        String genericOwnedPrefix = aggregateRoot + "/owned/";
        if (!id.toString().startsWith(genericOwnedPrefix)) {
            return false;
        }
        String propertyPrefix = genericOwnedPrefix + localName(propertyIri) + "/";
        if (id.toString().startsWith(propertyPrefix)) {
            return true;
        }
        SemanticPropertyDescriptor descriptor = semanticModel.property(null, propertyIri, "es").orElse(null);
        if (
            descriptor != null &&
            descriptor.rangeClassIri() != null &&
            semanticModel.isKnownClass(descriptor.rangeClassIri())
        ) {
            String classPrefix = genericOwnedPrefix + localName(descriptor.rangeClassIri()) + "/";
            if (id.toString().startsWith(classPrefix)) {
                return true;
            }
            for (String allowedClass : semanticModel.supportedClassIris(descriptor.rangeClassIri())) {
                String subClassPrefix = genericOwnedPrefix + localName(allowedClass) + "/";
                if (id.toString().startsWith(subClassPrefix)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String localName(String iri) {
        int split = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        if (split < 0) {
            return iri;
        }
        return iri.substring(split + 1);
    }

    private void setRelationOrder(SemanticEditableResource resource, int order) {
        resource.getProperties().put(INTERNAL_RELATION_ORDER, new LinkedHashSet<>(List.of(order)));
    }

    private int storedOrder(Object value) {
        if (!(value instanceof URI iri)) {
            return Integer.MAX_VALUE;
        }
        SemanticEditableResource resource = repository.findSemanticResource(iri).orElse(null);
        if (resource == null) {
            return Integer.MAX_VALUE;
        }
        Set<Object> values = resource.getProperties().get(INTERNAL_RELATION_ORDER);
        if (values == null || values.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        Object order = values.iterator().next();
        return integer(order);
    }

    private List<SemanticValueSubmission> literalValues(Set<Object> stored) {
        List<SemanticValueSubmission> values = new ArrayList<>();
        for (Object item : stored) {
            if (item instanceof Literal literal) {
                values.add(SemanticValueSubmission.ofLiteral(literal.getLexicalForm()));
            } else if (item instanceof URI iri) {
                values.add(SemanticValueSubmission.ofReference(iri.toString()));
            } else {
                values.add(SemanticValueSubmission.ofLiteral(item));
            }
        }
        return List.copyOf(values);
    }

    private Object convertLiteral(Object value, String datatype) {
        if (datatype == null) {
            return value;
        }
        String lexical = String.valueOf(value);
        if (datatype.endsWith("boolean")) {
            return Boolean.valueOf(lexical);
        }
        if (datatype.endsWith("int")) {
            return Integer.valueOf(lexical);
        }
        if (datatype.endsWith("long")) {
            return Long.valueOf(lexical);
        }
        if (
            datatype.endsWith("integer") ||
            datatype.endsWith("positiveInteger") ||
            datatype.endsWith("nonNegativeInteger")
        ) {
            return new BigInteger(lexical);
        }
        if (datatype.endsWith("decimal") || datatype.endsWith("double") || datatype.endsWith("float")) {
            return new BigDecimal(lexical);
        }
        if (datatype.endsWith("dateTimeStamp") || datatype.endsWith("dateTime")) {
            return Literal.from(XSD_DATE_TIME.format(OffsetDateTime.parse(lexical)), datatype);
        }
        if (datatype.endsWith("date")) {
            return LocalDate.parse(lexical);
        }
        return lexical;
    }

    private boolean sameValues(
        List<SemanticValueSubmission> current,
        List<SemanticValueSubmission> submitted
    ) {
        if (current.size() != submitted.size()) {
            return false;
        }
        for (int index = 0; index < current.size(); index++) {
            if (!sameValue(current.get(index), submitted.get(index))) {
                return false;
            }
        }
        return true;
    }

    private boolean sameValue(SemanticValueSubmission left, SemanticValueSubmission right) {
        if (left == null || right == null || left.kind() != right.kind()) {
            return left == right;
        }
        if (left.kind() == SemanticValueKind.LITERAL) {
            return String.valueOf(left.literal()).equals(String.valueOf(right.literal()));
        }
        if (left.kind() == SemanticValueKind.REFERENCE) {
            return Objects.equals(left.referenceIri(), right.referenceIri());
        }
        return sameResource(left.resource(), right.resource());
    }

    private boolean sameResource(SemanticResourceSubmission left, SemanticResourceSubmission right) {
        if (left == null || right == null) {
            return left == right;
        }
        if (!Objects.equals(left.classIri(), right.classIri())) {
            return false;
        }
        if (!Objects.equals(left.id(), right.id())) {
            return false;
        }
        if (!left.properties().keySet().equals(right.properties().keySet())) {
            return false;
        }
        for (String property : left.properties().keySet()) {
            if (!sameValues(left.properties().get(property), right.properties().get(property))) {
                return false;
            }
        }
        return true;
    }

    private Integer integer(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.valueOf(String.valueOf(value));
    }

    public static final class ReadOnlyFieldException extends RuntimeException {

        private final String propertyIri;

        public ReadOnlyFieldException(String propertyIri) {
            super("Read-only semantic property cannot be changed: " + propertyIri);
            this.propertyIri = propertyIri;
        }

        public String propertyIri() {
            return propertyIri;
        }
    }

    public static final class GraphChanges {

        private final List<SemanticEditableResource> resources = new ArrayList<>();
        private final Map<URI, Class<?>> removals = new LinkedHashMap<>();

        public List<SemanticEditableResource> resources() {
            return List.copyOf(resources);
        }

        public List<AcademicGraphRepository.OwnedResourceRemoval> removedOwnedResources() {
            List<AcademicGraphRepository.OwnedResourceRemoval> result = new ArrayList<>();
            for (Map.Entry<URI, Class<?>> entry : removals.entrySet()) {
                if (resources.stream().anyMatch(resource -> entry.getKey().equals(resource.getId()))) {
                    continue;
                }
                result.add(
                    new AcademicGraphRepository.OwnedResourceRemoval(entry.getValue(), entry.getKey())
                );
            }
            return List.copyOf(result);
        }

        public GraphChanges absorb(GraphChanges other) {
            if (other == null || other == this) {
                return this;
            }
            for (SemanticEditableResource resource : other.resources) {
                addResource(resource);
            }
            removals.putAll(other.removals);
            return this;
        }

        private void addResource(SemanticEditableResource resource) {
            resources.removeIf(existing -> existing.getId().equals(resource.getId()));
            resources.add(resource);
            removals.remove(resource.getId());
        }

        private void mark(Class<?> type, URI id) {
            removals.put(id, type);
        }
    }
}
