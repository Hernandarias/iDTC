package com.idtc.formmaker.semantic.service;

import com.idtc.formmaker.config.OntologyFormMakerProperties;
import com.idtc.formmaker.error.FormMakerException;
import com.idtc.formmaker.semantic.model.SemanticClassDescriptor;
import com.idtc.formmaker.semantic.model.SemanticClassOption;
import com.idtc.formmaker.semantic.model.SemanticOption;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFList;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class SemanticModelRegistry {

    public static final String SH = "http://www.w3.org/ns/shacl#";
    private static final String SH_IRI = SH + "IRI";
    private static final String SH_BLANK_NODE = SH + "BlankNode";
    private static final Set<String> DISPLAY_NAME_HINTS = Set.of(
        "name",
        "label",
        "title",
        "displayname",
        "displaylabel",
        "nombre",
        "titulo",
        "etiqueta",
        "identifier",
        "code",
        "key"
    );

    private final ResourceLoader resourceLoader;
    private final SemanticLabelResolver labels;
    private final String ontologyLocation;
    private final String shapesLocation;
    private final String configuredDefaultDisplayPropertyIri;
    private final Map<String, String> configuredDisplayPropertyIris;
    private final Set<String> configuredRootClassIris;
    private final Set<String> ownedPropertyIris;
    private final Set<String> referencePropertyIris;
    private final Set<String> aggregatePropertyIris;
    private final Set<String> systemManagedPropertyIris;

    private Model ontology;
    private Model shapes;
    private Model union;
    private String checksum;
    private Set<String> namedClasses = Set.of();
    private Map<String, Set<String>> directSuperclasses = Map.of();
    private Set<String> formRootIris = Set.of();
    private Map<String, String> displayPropertyIris = Map.of();

    @Autowired
    public SemanticModelRegistry(
        ResourceLoader resourceLoader,
        SemanticLabelResolver labels,
        OntologyFormMakerProperties properties
    ) {
        this.resourceLoader = resourceLoader;
        this.labels = labels;
        OntologyFormMakerProperties.Semantic semantic = properties.getSemantic();
        this.ontologyLocation = semantic.getOntology();
        this.shapesLocation = semantic.getShapes();
        this.configuredDefaultDisplayPropertyIri = clean(semantic.getDefaultDisplayPropertyIri());
        this.configuredDisplayPropertyIris = cleanMap(semantic.getDisplayPropertyIrisByClass());
        this.configuredRootClassIris = cleanSet(semantic.getRootClassIris());
        this.ownedPropertyIris = cleanSet(semantic.getOwnedPropertyIris());
        this.aggregatePropertyIris = cleanSet(semantic.getAggregatePropertyIris());
        LinkedHashSet<String> references = new LinkedHashSet<>(cleanSet(semantic.getReferencePropertyIris()));
        references.addAll(aggregatePropertyIris);
        this.referencePropertyIris = Set.copyOf(references);
        this.systemManagedPropertyIris = cleanSet(semantic.getSystemManagedPropertyIris());
        verifyOwnershipConfiguration();
    }

    public SemanticModelRegistry(
        ResourceLoader resourceLoader,
        SemanticLabelResolver labels,
        String ontologyLocation,
        String shapesLocation
    ) {
        this(resourceLoader, labels, properties(ontologyLocation, shapesLocation));
    }

    @PostConstruct
    public void load() {
        try {
            String ontologyResource = requiredLocation(ontologyLocation, "ontology");
            String shapesResource = requiredLocation(shapesLocation, "shapes");
            byte[] ontologyBytes = readBytes(ontologyResource);
            byte[] shapeBytes = readBytes(shapesResource);
            ontology = readModel(ontologyBytes, ontologyResource);
            shapes = readModel(shapeBytes, shapesResource);
            union = ModelFactory.createDefaultModel().add(ontology).add(shapes);
            checksum = checksum(ontologyBytes, shapeBytes);
            namedClasses = loadNamedClasses();
            directSuperclasses = loadSuperclasses();
            verifySemanticPolicy();
            formRootIris = resolveFormRoots();
            displayPropertyIris = resolveDisplayProperties();
        } catch (RuntimeException | IOException exception) {
            if (exception instanceof FormMakerException formMakerException) {
                throw formMakerException;
            }
            throw failure(
                "SEMANTIC_MODEL_LOAD_FAILED",
                "The configured ontology or SHACL model could not be loaded.",
                exception
            );
        }
    }

    public String checksum() {
        return checksum;
    }

    public Set<String> rootWhitelist() {
        return formRootIris;
    }

    public List<SemanticClassDescriptor> formRoots(String language) {
        return formRootIris
            .stream()
            .sorted()
            .map(iri -> classDescriptor(iri, language))
            .toList();
    }

    public SemanticClassDescriptor classDescriptor(String classIri, String language) {
        requireKnownClass(classIri);
        Resource type = union.getResource(classIri);
        return new SemanticClassDescriptor(
            classIri,
            labels.label(type, language),
            labels.description(type, language),
            formRootIris.contains(classIri),
            propertiesForClass(classIri, language)
        );
    }

    public List<SemanticPropertyDescriptor> propertiesForClass(String classIri, String language) {
        requireKnownClass(classIri);
        Map<String, PropertyAggregation> aggregated = new LinkedHashMap<>();
        LinkedHashSet<String> propertyContexts = new LinkedHashSet<>();
        propertyContexts.add(classIri);
        propertyContexts.addAll(supportedClassIris(classIri));
        for (String applicableClassIri : propertyContexts) {
            for (SemanticPropertyDescriptor property : propertiesForConcreteClass(
                applicableClassIri,
                language
            )) {
                aggregated
                    .computeIfAbsent(property.iri(), ignored -> new PropertyAggregation())
                    .add(applicableClassIri, property);
            }
        }
        return aggregated
            .values()
            .stream()
            .map(this::withApplicableClasses)
            .sorted(
                Comparator.comparing(SemanticPropertyDescriptor::label).thenComparing(
                    SemanticPropertyDescriptor::iri
                )
            )
            .toList();
    }

    public List<SemanticPropertyDescriptor> propertiesForConcreteClass(String classIri, String language) {
        requireKnownClass(classIri);
        Map<String, PropertyFacts> facts = new LinkedHashMap<>();
        Set<String> contexts = ancestorsIncludingSelf(classIri);

        declaredProperties().forEach(property -> {
            if (domainAppliesTo(property, contexts)) {
                facts(facts, property.getURI()).declaration = property;
            }
        });

        for (String context : contexts) {
            Resource classResource = union.getResource(context);
            classResource
                .listProperties(RDFS.subClassOf)
                .forEachRemaining(statement ->
                    collectOwlRestrictions(statement.getObject(), false, facts, new HashSet<>())
                );
            classResource
                .listProperties(OWL.equivalentClass)
                .forEachRemaining(statement ->
                    collectOwlRestrictions(statement.getObject(), false, facts, new HashSet<>())
                );
            collectTargetShapes(classResource, facts);
        }

        return facts
            .values()
            .stream()
            .map(fact -> descriptor(classIri, fact, language))
            .filter(Objects::nonNull)
            .sorted(
                Comparator.comparing(SemanticPropertyDescriptor::label).thenComparing(
                    SemanticPropertyDescriptor::iri
                )
            )
            .toList();
    }

    public List<String> supportedClassIris(String classIri) {
        requireKnownClass(classIri);
        return allowedClassIris(classIri);
    }

    public Optional<SemanticPropertyDescriptor> property(
        String contextClassIri,
        String propertyIri,
        String language
    ) {
        if (contextClassIri == null) {
            for (String namedClass : namedClasses) {
                Optional<SemanticPropertyDescriptor> candidate = propertiesForClass(namedClass, language)
                    .stream()
                    .filter(property -> property.iri().equals(propertyIri))
                    .findFirst();
                if (candidate.isPresent()) {
                    return candidate;
                }
            }
            return Optional.empty();
        }
        return propertiesForClass(contextClassIri, language)
            .stream()
            .filter(candidate -> candidate.iri().equals(propertyIri))
            .findFirst();
    }

    public Optional<SemanticPropertyDescriptor> concreteProperty(
        String classIri,
        String propertyIri,
        String language
    ) {
        return propertiesForConcreteClass(classIri, language)
            .stream()
            .filter(candidate -> candidate.iri().equals(propertyIri))
            .findFirst();
    }

    public SemanticPropertyDescriptor requireProperty(
        String contextClassIri,
        String propertyIri,
        String language
    ) {
        return property(contextClassIri, propertyIri, language).orElseThrow(() ->
            new IllegalArgumentException(
                "Property " + propertyIri + " is not valid in context " + contextClassIri
            )
        );
    }

    public boolean isKnownClass(String classIri) {
        return classIri != null && namedClasses.contains(classIri);
    }

    public boolean isSubclassOrSame(String candidate, String expected) {
        return (
            candidate != null &&
            expected != null &&
            (candidate.equals(expected) || ancestorsIncludingSelf(candidate).contains(expected))
        );
    }

    public Model ontologyModel() {
        return ModelFactory.createDefaultModel().add(ontology);
    }

    public Model shapesModel() {
        return ModelFactory.createDefaultModel().add(shapes);
    }

    private SemanticPropertyDescriptor descriptor(
        String contextClassIri,
        PropertyFacts fact,
        String language
    ) {
        Resource property = union.getResource(fact.iri);
        Resource shape = fact.preferredShape();

        SemanticPropertyKind kind = resolveKind(property, fact);
        if (kind == null) {
            return null;
        }
        String datatype = null;
        if (kind == SemanticPropertyKind.DATATYPE) {
            datatype = firstUri(shape, SH + "datatype")
                .or(() -> Optional.ofNullable(fact.datatype))
                .or(() -> rangeUri(property))
                .orElse(XSDDatatype.XSDstring.getURI());
        }
        String range = null;
        if (kind == SemanticPropertyKind.OBJECT) {
            range = firstUri(shape, SH + "class")
                .or(() -> Optional.ofNullable(fact.rangeClass))
                .or(() -> rangeUri(property))
                .orElse(null);
        }

        Integer shapeMin = integer(shape, SH + "minCount");
        Integer shapeMax = integer(shape, SH + "maxCount");
        int minCount = 0;
        if (fact.minCount != null) {
            minCount = fact.minCount;
        }
        if (shapeMin != null) {
            minCount = shapeMin;
        }
        Integer maxCount = fact.maxCount;
        if (shapeMax != null) {
            maxCount = shapeMax;
        }

        String label = literal(shape, SH + "name", language)
            .or(() -> literal(property, RDFS.label.getURI(), language))
            .orElse(labels.humanize(localName(fact.iri)));
        String description = literal(shape, SH + "description", language)
            .or(() -> literal(property, RDFS.comment.getURI(), language))
            .orElse("");

        boolean systemManaged = systemManagedPropertyIris.contains(fact.iri);
        boolean editable = !systemManaged;
        Boolean editableOnCreate;
        if (systemManaged) {
            editableOnCreate = Boolean.FALSE;
        } else {
            editableOnCreate = null;
        }
        String widget = inferWidget(kind, datatype, maxCount, fact.iri);
        List<SemanticOption> options = options(shape, property, range, language);
        SemanticOwnership ownership = ownership(fact.iri, kind, options, shape);
        String catalogSource = catalogSource(fact.iri, ownership);
        List<String> renderModes = List.of();
        if (kind == SemanticPropertyKind.OBJECT) {
            if (maxCount == null || maxCount > 1) {
                renderModes = List.of("Cards", "Table", "Accordion");
            } else {
                renderModes = List.of("Inline", "Cards", "Modal");
            }
        }

        return new SemanticPropertyDescriptor(
            fact.iri,
            label,
            description,
            kind,
            datatype,
            range,
            minCount,
            maxCount,
            minCount > 0,
            maxCount == null || maxCount > 1,
            systemManaged,
            editable,
            editableOnCreate,
            ownership,
            widget,
            options,
            renderModes,
            allowedClasses(range, language),
            List.of(contextClassIri),
            catalogSource,
            defaultDisplayProperty(range),
            lexical(shape, SH + "pattern"),
            decimal(shape, SH + "minInclusive"),
            decimal(shape, SH + "maxInclusive"),
            integer(shape, SH + "minLength"),
            integer(shape, SH + "maxLength")
        );
    }

    private void collectTargetShapes(Resource targetClass, Map<String, PropertyFacts> facts) {
        Property targetClassProperty = shapes.createProperty(SH, "targetClass");
        Property propertyProperty = shapes.createProperty(SH, "property");
        shapes.listResourcesWithProperty(targetClassProperty, targetClass).forEachRemaining(nodeShape -> {
            nodeShape
                .listProperties(propertyProperty)
                .forEachRemaining(statement -> addShape(statement.getObject(), facts));
            if (nodeShape.hasProperty(RDF.type, shapes.createResource(SH + "PropertyShape"))) {
                addShape(nodeShape, facts);
            }
        });
    }

    private void addShape(RDFNode node, Map<String, PropertyFacts> facts) {
        if (node == null || !node.isResource()) {
            return;
        }
        Resource shape = node.asResource();
        Resource path = shape.getPropertyResourceValue(shapes.createProperty(SH, "path"));
        if (path == null || !path.isURIResource()) {
            return;
        }
        PropertyFacts fact = facts(facts, path.getURI());
        fact.shapes.add(shape);
        String datatype = firstUri(shape, SH + "datatype").orElse(null);
        String range = firstUri(shape, SH + "class").orElse(null);
        if (datatype != null) {
            fact.datatype = datatype;
        }
        if (range != null) {
            fact.rangeClass = range;
        }
        mergeCardinalities(fact, integer(shape, SH + "minCount"), integer(shape, SH + "maxCount"));
    }

    private void collectOwlRestrictions(
        RDFNode expression,
        boolean conditional,
        Map<String, PropertyFacts> facts,
        Set<RDFNode> visited
    ) {
        if (expression == null || !expression.isResource() || !visited.add(expression)) {
            return;
        }
        Resource resource = expression.asResource();
        Resource onProperty = resource.getPropertyResourceValue(OWL.onProperty);
        if (onProperty != null && onProperty.isURIResource()) {
            PropertyFacts fact = facts(facts, onProperty.getURI());
            if (!conditional) {
                Integer exact = integer(resource, OWL.cardinality.getURI());
                if (exact == null) {
                    exact = integer(resource, OWL.qualifiedCardinality.getURI());
                }
                Integer min = integer(resource, OWL.minCardinality.getURI());
                if (min == null) {
                    min = integer(resource, OWL.minQualifiedCardinality.getURI());
                }
                Integer max = integer(resource, OWL.maxCardinality.getURI());
                if (max == null) {
                    max = integer(resource, OWL.maxQualifiedCardinality.getURI());
                }
                if (exact != null) {
                    min = exact;
                    max = exact;
                }
                if (resource.hasProperty(OWL.someValuesFrom)) {
                    int resolvedMin = 0;
                    if (min != null) {
                        resolvedMin = min;
                    }
                    min = Math.max(resolvedMin, 1);
                }
                mergeCardinalities(fact, min, max);
            }
            Resource onClass = resource.getPropertyResourceValue(OWL.onClass);
            Resource onDataRange = resource.getPropertyResourceValue(OWL.onDataRange);
            Resource someValues = resource.getPropertyResourceValue(OWL.someValuesFrom);
            if (onClass != null && onClass.isURIResource()) {
                fact.rangeClass = onClass.getURI();
            }
            if (onDataRange != null && onDataRange.isURIResource()) {
                fact.datatype = onDataRange.getURI();
            }
            if (someValues != null && someValues.isURIResource()) {
                if (isDatatype(someValues.getURI())) {
                    fact.datatype = someValues.getURI();
                } else {
                    fact.rangeClass = someValues.getURI();
                }
            }
        }

        for (String listProperty : List.of(
            OWL.intersectionOf.getURI(),
            OWL.unionOf.getURI(),
            SH + "and",
            SH + "or"
        )) {
            Statement listStatement = resource.getProperty(union.createProperty(listProperty));
            if (listStatement == null || !listStatement.getObject().isResource()) {
                continue;
            }
            Resource head = listStatement.getResource();
            if (!head.canAs(RDFList.class)) {
                continue;
            }
            boolean nestedConditional =
                conditional || listProperty.equals(OWL.unionOf.getURI()) || listProperty.equals(SH + "or");
            for (RDFNode member : head.as(RDFList.class).asJavaList()) {
                collectOwlRestrictions(member, nestedConditional, facts, visited);
            }
        }
        resource.listProperties().forEachRemaining(statement -> {
            String predicate = statement.getPredicate().getURI();
            if (
                predicate.equals(OWL.onProperty.getURI()) ||
                predicate.equals(OWL.intersectionOf.getURI()) ||
                predicate.equals(OWL.unionOf.getURI()) ||
                predicate.equals(RDF.first.getURI()) ||
                predicate.equals(RDF.rest.getURI())
            ) {
                return;
            }
            if (statement.getObject().isAnon()) {
                collectOwlRestrictions(statement.getObject(), conditional, facts, visited);
            }
        });
    }

    private List<Resource> declaredProperties() {
        LinkedHashSet<Resource> result = new LinkedHashSet<>();
        ontology.listResourcesWithProperty(RDF.type, OWL.DatatypeProperty).forEachRemaining(result::add);
        ontology.listResourcesWithProperty(RDF.type, OWL.ObjectProperty).forEachRemaining(result::add);
        return result.stream().filter(Resource::isURIResource).toList();
    }

    private SemanticPropertyKind resolveKind(Resource property, PropertyFacts fact) {
        if (property.hasProperty(RDF.type, OWL.DatatypeProperty) || fact.datatype != null) {
            return SemanticPropertyKind.DATATYPE;
        }
        if (property.hasProperty(RDF.type, OWL.ObjectProperty) || fact.rangeClass != null) {
            return SemanticPropertyKind.OBJECT;
        }
        Optional<String> range = rangeUri(property);
        if (range.isPresent()) {
            if (isDatatype(range.get())) {
                return SemanticPropertyKind.DATATYPE;
            }
            return SemanticPropertyKind.OBJECT;
        }
        Resource shape = fact.preferredShape();
        if (firstUri(shape, SH + "datatype").isPresent()) {
            return SemanticPropertyKind.DATATYPE;
        }
        if (firstUri(shape, SH + "class").isPresent()) {
            return SemanticPropertyKind.OBJECT;
        }
        return null;
    }

    private List<SemanticOption> options(
        Resource shape,
        Resource property,
        String rangeClass,
        String language
    ) {
        Resource range = property.getPropertyResourceValue(RDFS.range);
        Map<RDFNode, Resource> declaredChoices = choiceEntries(range, OWL.oneOf.getURI());
        Map<RDFNode, Resource> constrainedChoices = choiceEntries(shape, SH + "in");
        Map<RDFNode, Resource> values = declaredChoices;
        if (!constrainedChoices.isEmpty()) {
            values = constrainedChoices;
        }
        if (!values.isEmpty()) {
            return values
                .entrySet()
                .stream()
                .map(entry ->
                    semanticOption(
                        entry.getKey(),
                        constrainedChoices.get(entry.getKey()),
                        declaredChoices.get(entry.getKey()),
                        language
                    )
                )
                .toList();
        }
        if (rangeClass == null) {
            return List.of();
        }
        Resource target = ontology.getResource(rangeClass);
        LinkedHashSet<Resource> individuals = new LinkedHashSet<>();
        ontology.listResourcesWithProperty(RDF.type, target).forEachRemaining(individuals::add);
        ontology.listResourcesWithProperty(RDF.type, OWL.NamedIndividual).forEachRemaining(candidate -> {
            if (candidate.hasProperty(RDF.type, target)) {
                individuals.add(candidate);
            }
        });
        return individuals
            .stream()
            .filter(Resource::isURIResource)
            .map(resource ->
                new SemanticOption(
                    resource.getURI(),
                    labels.label(resource, language),
                    labels.description(resource, language),
                    resource.getURI()
                )
            )
            .sorted(Comparator.comparing(SemanticOption::label))
            .toList();
    }

    private Map<RDFNode, Resource> choiceEntries(Resource resource, String predicate) {
        Map<RDFNode, Resource> choices = new LinkedHashMap<>();
        if (resource == null) {
            return choices;
        }
        Statement list = resource.getProperty(union.createProperty(predicate));
        if (list == null || !list.getObject().canAs(RDFList.class)) {
            return choices;
        }
        Set<Resource> visited = new LinkedHashSet<>();
        RDFList entry = list.getObject().as(RDFList.class);
        while (!entry.isEmpty() && visited.add(entry)) {
            choices.putIfAbsent(entry.getHead(), entry);
            entry = entry.getTail();
        }
        return choices;
    }

    private SemanticOption semanticOption(
        RDFNode node,
        Resource shapeEntry,
        Resource owlEntry,
        String language
    ) {
        String value;
        String description;
        String iri = null;
        if (node.isURIResource()) {
            value = node.asResource().getURI();
            description = labels.description(node.asResource(), language);
            iri = value;
        } else {
            value = node.asLiteral().getLexicalForm();
            description = labels.text(owlEntry, RDFS.comment, language, null);
        }
        description = labels.text(shapeEntry, RDFS.comment, language, description);
        String label = labels.text(
            shapeEntry,
            RDFS.label,
            language,
            labels.text(owlEntry, RDFS.label, language, labels.nodeLabel(node, language))
        );
        return new SemanticOption(value, label, description, iri);
    }

    private List<SemanticClassOption> allowedClasses(String rangeClass, String language) {
        if (rangeClass == null || !isKnownClass(rangeClass)) {
            return List.of();
        }
        return allowedClassIris(rangeClass)
            .stream()
            .map(iri -> {
                Resource resource = union.getResource(iri);
                return new SemanticClassOption(
                    iri,
                    labels.label(resource, language),
                    labels.description(resource, language)
                );
            })
            .toList();
    }

    private List<String> allowedClassIris(String rangeClass) {
        List<String> descendants = namedClasses
            .stream()
            .filter(candidate -> !candidate.equals(rangeClass))
            .filter(candidate -> isSubclassOrSame(candidate, rangeClass))
            .sorted()
            .toList();
        if (descendants.isEmpty()) {
            return List.of(rangeClass);
        }
        return descendants;
    }

    private SemanticPropertyDescriptor withApplicableClasses(PropertyAggregation aggregation) {
        SemanticPropertyDescriptor property = aggregation.representative;
        return new SemanticPropertyDescriptor(
            property.iri(),
            property.label(),
            property.description(),
            property.kind(),
            property.datatype(),
            property.rangeClassIri(),
            property.minCount(),
            property.maxCount(),
            property.required(),
            property.multiple(),
            property.systemManaged(),
            property.editable(),
            property.editableOnCreate(),
            property.ownership(),
            property.suggestedWidget(),
            property.options(),
            property.allowedRenderModes(),
            property.allowedClasses(),
            List.copyOf(aggregation.applicableClassIris),
            property.catalogSource(),
            property.displayPropertyIri(),
            property.pattern(),
            property.minInclusive(),
            property.maxInclusive(),
            property.minLength(),
            property.maxLength()
        );
    }

    private SemanticOwnership ownership(
        String propertyIri,
        SemanticPropertyKind kind,
        List<SemanticOption> options,
        Resource shape
    ) {
        if (kind != SemanticPropertyKind.OBJECT) {
            return SemanticOwnership.UNSPECIFIED;
        }
        if (ownedPropertyIris.contains(propertyIri)) {
            return SemanticOwnership.OWNED;
        }
        if (referencePropertyIris.contains(propertyIri)) {
            return SemanticOwnership.REFERENCE;
        }
        String nodeKind = firstUri(shape, SH + "nodeKind").orElse(null);
        if (SH_BLANK_NODE.equals(nodeKind)) {
            return SemanticOwnership.OWNED;
        }
        if (SH_IRI.equals(nodeKind) || !options.isEmpty()) {
            return SemanticOwnership.REFERENCE;
        }
        return SemanticOwnership.UNSPECIFIED;
    }

    private String catalogSource(String propertyIri, SemanticOwnership ownership) {
        if (aggregatePropertyIris.contains(propertyIri)) {
            return "AGGREGATE";
        }
        if (ownership == SemanticOwnership.REFERENCE) {
            return "ONTOLOGY";
        }
        return null;
    }

    private String inferWidget(
        SemanticPropertyKind kind,
        String datatype,
        Integer maxCount,
        String propertyIri
    ) {
        if (kind == SemanticPropertyKind.OBJECT) {
            if (maxCount == null || maxCount > 1) {
                return "Cards";
            }
            return "Inline";
        }
        if (datatype == null) {
            return "Text";
        }
        if (datatype.endsWith("boolean")) {
            return "Checkbox";
        }
        if (datatype.endsWith("anyURI")) {
            return "Url";
        }
        if (
            datatype.endsWith("integer") ||
            datatype.endsWith("decimal") ||
            datatype.endsWith("double") ||
            datatype.endsWith("float")
        ) {
            return "Number";
        }
        String localName = localName(propertyIri).toLowerCase(Locale.ROOT);
        if (
            localName.contains("description") ||
            localName.contains("comment") ||
            localName.contains("summary") ||
            localName.contains("notes") ||
            localName.contains("observation") ||
            localName.contains("observacion") ||
            localName.contains("descripcion") ||
            localName.contains("comentario")
        ) {
            return "Textarea";
        }
        return "Text";
    }

    private String defaultDisplayProperty(String rangeClass) {
        if (rangeClass == null) {
            return null;
        }
        return displayPropertyIris.get(rangeClass);
    }

    private Set<String> resolveFormRoots() {
        if (!configuredRootClassIris.isEmpty()) {
            return configuredRootClassIris;
        }
        return namedClasses
            .stream()
            .filter(iri -> !iri.startsWith(OWL.getURI()))
            .filter(iri -> !iri.startsWith(RDFS.getURI()))
            .filter(iri -> !iri.startsWith(RDF.getURI()))
            .sorted()
            .collect(Collectors.toUnmodifiableSet());
    }

    private Map<String, String> resolveDisplayProperties() {
        Map<String, String> resolved = new LinkedHashMap<>();
        for (String classIri : namedClasses.stream().sorted().toList()) {
            Set<String> datatypeProperties = datatypePropertiesForClass(classIri);
            String classOverride = configuredDisplayPropertyIris.get(classIri);
            if (classOverride != null) {
                if (!datatypeProperties.contains(classOverride)) {
                    throw configurationFailure(
                        "Display property " +
                            classOverride +
                            " is not a datatype property of " +
                            classIri +
                            "."
                    );
                }
                resolved.put(classIri, classOverride);
                continue;
            }
            if (
                configuredDefaultDisplayPropertyIri != null &&
                datatypeProperties.contains(configuredDefaultDisplayPropertyIri)
            ) {
                resolved.put(classIri, configuredDefaultDisplayPropertyIri);
                continue;
            }
            inferDisplayProperty(datatypeProperties).ifPresent(property -> resolved.put(classIri, property));
        }
        return Map.copyOf(resolved);
    }

    private Optional<String> inferDisplayProperty(Set<String> datatypeProperties) {
        return datatypeProperties
            .stream()
            .filter(property -> !systemManagedPropertyIris.contains(property))
            .sorted(Comparator.comparingInt(this::displayPropertyRank).thenComparing(property -> property))
            .findFirst();
    }

    private int displayPropertyRank(String propertyIri) {
        String local = localName(propertyIri).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (DISPLAY_NAME_HINTS.contains(local)) {
            return 0;
        }
        for (String hint : DISPLAY_NAME_HINTS) {
            if (local.endsWith(hint) || local.startsWith(hint)) {
                return 10;
            }
        }
        return 100;
    }

    private Set<String> datatypePropertiesForClass(String classIri) {
        Map<String, PropertyFacts> facts = propertyFactsForClass(classIri);
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (PropertyFacts fact : facts.values()) {
            Resource declaration = union.getResource(fact.iri);
            if (resolveKind(declaration, fact) == SemanticPropertyKind.DATATYPE) {
                result.add(fact.iri);
            }
        }
        return Set.copyOf(result);
    }

    private Map<String, PropertyFacts> propertyFactsForClass(String classIri) {
        Map<String, PropertyFacts> facts = new LinkedHashMap<>();
        Set<String> contexts = ancestorsIncludingSelf(classIri);
        declaredProperties().forEach(property -> {
            if (domainAppliesTo(property, contexts)) {
                facts(facts, property.getURI()).declaration = property;
            }
        });
        for (String context : contexts) {
            Resource classResource = union.getResource(context);
            classResource
                .listProperties(RDFS.subClassOf)
                .forEachRemaining(statement ->
                    collectOwlRestrictions(statement.getObject(), false, facts, new HashSet<>())
                );
            classResource
                .listProperties(OWL.equivalentClass)
                .forEachRemaining(statement ->
                    collectOwlRestrictions(statement.getObject(), false, facts, new HashSet<>())
                );
            collectTargetShapes(classResource, facts);
        }
        return facts;
    }

    private boolean domainAppliesTo(Resource property, Set<String> contexts) {
        Statement domainStatement = property.getProperty(RDFS.domain);
        return (
            domainStatement != null &&
            domainIncludesContext(domainStatement.getObject(), contexts, new HashSet<>())
        );
    }

    private boolean domainIncludesContext(RDFNode domain, Set<String> contexts, Set<Resource> visited) {
        if (domain.isURIResource()) {
            return contexts.contains(domain.asResource().getURI());
        }
        if (!domain.isResource()) {
            return false;
        }
        Resource expression = domain.asResource();
        if (!visited.add(expression)) {
            return false;
        }
        return rdfList(expression, OWL.unionOf.getURI())
            .stream()
            .anyMatch(member -> domainIncludesContext(member, contexts, visited));
    }

    private void verifySemanticPolicy() {
        Set<String> knownProperties = knownPropertyIris();
        for (String root : configuredRootClassIris) {
            if (!namedClasses.contains(root)) {
                throw configurationFailure("Unknown configured form root " + root + ".");
            }
        }
        LinkedHashSet<String> configuredProperties = new LinkedHashSet<>();
        configuredProperties.addAll(ownedPropertyIris);
        configuredProperties.addAll(referencePropertyIris);
        configuredProperties.addAll(systemManagedPropertyIris);
        if (configuredDefaultDisplayPropertyIri != null) {
            configuredProperties.add(configuredDefaultDisplayPropertyIri);
        }
        configuredProperties.addAll(configuredDisplayPropertyIris.values());
        for (String property : configuredProperties) {
            if (!knownProperties.contains(property)) {
                throw configurationFailure("Unknown configured semantic property " + property + ".");
            }
        }
        for (String classIri : configuredDisplayPropertyIris.keySet()) {
            if (!namedClasses.contains(classIri)) {
                throw configurationFailure(
                    "Unknown class configured for a display property " + classIri + "."
                );
            }
        }
    }

    private Set<String> knownPropertyIris() {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        declaredProperties().stream().map(Resource::getURI).forEach(result::add);
        union.listStatements(null, OWL.onProperty, (RDFNode) null).forEachRemaining(statement -> {
            if (statement.getObject().isURIResource()) {
                result.add(statement.getObject().asResource().getURI());
            }
        });
        shapes
            .listStatements(null, shapes.createProperty(SH, "path"), (RDFNode) null)
            .forEachRemaining(statement -> {
                if (statement.getObject().isURIResource()) {
                    result.add(statement.getObject().asResource().getURI());
                }
            });
        return Set.copyOf(result);
    }

    private void requireKnownClass(String iri) {
        if (!isKnownClass(iri)) {
            throw new IllegalArgumentException("Unknown semantic class " + iri);
        }
    }

    private Set<String> loadNamedClasses() {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        ontology.listResourcesWithProperty(RDF.type, OWL.Class).forEachRemaining(resource -> {
            if (resource.isURIResource()) {
                result.add(resource.getURI());
            }
        });
        shapes
            .listStatements(null, shapes.createProperty(SH, "targetClass"), (RDFNode) null)
            .forEachRemaining(statement -> {
                if (statement.getObject().isURIResource()) {
                    result.add(statement.getResource().getURI());
                }
            });
        return Set.copyOf(result);
    }

    private Map<String, Set<String>> loadSuperclasses() {
        Map<String, Set<String>> result = new HashMap<>();
        for (String iri : namedClasses) {
            Resource resource = ontology.getResource(iri);
            resource.listProperties(RDFS.subClassOf).forEachRemaining(statement -> {
                collectNamedSuperclasses(iri, statement.getObject(), result, new HashSet<>());
            });
            resource.listProperties(OWL.equivalentClass).forEachRemaining(statement -> {
                collectNamedSuperclasses(iri, statement.getObject(), result, new HashSet<>());
                if (statement.getObject().isResource()) {
                    Resource equivalentExpression = statement.getObject().asResource();
                    addUnionMembersAsSubclasses(iri, equivalentExpression, OWL.unionOf.getURI(), result);
                    addUnionMembersAsSubclasses(
                        iri,
                        equivalentExpression,
                        OWL.disjointUnionOf.getURI(),
                        result
                    );
                }
                if (statement.getObject().isURIResource()) {
                    addSuperclass(result, statement.getResource().getURI(), iri);
                }
            });
            addUnionMembersAsSubclasses(iri, resource, OWL.unionOf.getURI(), result);
            addUnionMembersAsSubclasses(iri, resource, OWL.disjointUnionOf.getURI(), result);
        }
        Map<String, Set<String>> immutable = new HashMap<>();
        result.forEach((key, value) -> immutable.put(key, Set.copyOf(value)));
        return Map.copyOf(immutable);
    }

    private void collectNamedSuperclasses(
        String subclassIri,
        RDFNode expression,
        Map<String, Set<String>> superclasses,
        Set<Resource> visited
    ) {
        if (!expression.isResource()) {
            return;
        }
        Resource resource = expression.asResource();
        if (!visited.add(resource)) {
            return;
        }
        if (resource.isURIResource()) {
            addSuperclass(superclasses, subclassIri, resource.getURI());
            return;
        }
        for (RDFNode member : rdfList(resource, OWL.intersectionOf.getURI())) {
            collectNamedSuperclasses(subclassIri, member, superclasses, visited);
        }
    }

    private void addUnionMembersAsSubclasses(
        String superclassIri,
        Resource expression,
        String listPropertyIri,
        Map<String, Set<String>> superclasses
    ) {
        for (RDFNode member : rdfList(expression, listPropertyIri)) {
            if (member.isURIResource()) {
                addSuperclass(superclasses, member.asResource().getURI(), superclassIri);
            }
        }
    }

    private void addSuperclass(
        Map<String, Set<String>> superclasses,
        String subclassIri,
        String superclassIri
    ) {
        if (
            subclassIri == null ||
            superclassIri == null ||
            subclassIri.equals(superclassIri) ||
            !namedClasses.contains(subclassIri) ||
            !namedClasses.contains(superclassIri)
        ) {
            return;
        }
        superclasses.computeIfAbsent(subclassIri, ignored -> new LinkedHashSet<>()).add(superclassIri);
    }

    private Set<String> ancestorsIncludingSelf(String iri) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        queue.add(iri);
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            if (!result.add(current)) {
                continue;
            }
            queue.addAll(directSuperclasses.getOrDefault(current, Set.of()));
        }
        return result;
    }

    private PropertyFacts facts(Map<String, PropertyFacts> facts, String iri) {
        return facts.computeIfAbsent(iri, value -> {
            PropertyFacts created = new PropertyFacts(value);
            Resource declaration = ontology.getResource(value);
            if (
                declaration.hasProperty(RDF.type, OWL.DatatypeProperty) ||
                declaration.hasProperty(RDF.type, OWL.ObjectProperty)
            ) {
                created.declaration = declaration;
            }
            return created;
        });
    }

    private void mergeCardinalities(PropertyFacts fact, Integer min, Integer max) {
        if (min != null) {
            if (fact.minCount == null) {
                fact.minCount = min;
            } else {
                fact.minCount = Math.max(fact.minCount, min);
            }
        }
        if (max != null) {
            if (fact.maxCount == null) {
                fact.maxCount = max;
            } else {
                fact.maxCount = Math.min(fact.maxCount, max);
            }
        }
    }

    private Optional<String> rangeUri(Resource property) {
        if (property == null) {
            return Optional.empty();
        }
        Resource range = property.getPropertyResourceValue(RDFS.range);
        if (range != null && range.isURIResource()) {
            return Optional.of(range.getURI());
        }
        return Optional.empty();
    }

    private Optional<String> firstUri(Resource resource, String propertyIri) {
        if (resource == null) {
            return Optional.empty();
        }
        Resource result = resource.getPropertyResourceValue(union.createProperty(propertyIri));
        if (result != null && result.isURIResource()) {
            return Optional.of(result.getURI());
        }
        return Optional.empty();
    }

    private Integer integer(Resource resource, String propertyIri) {
        if (resource == null) {
            return null;
        }
        Statement statement = resource.getProperty(union.createProperty(propertyIri));
        if (statement == null || !statement.getObject().isLiteral()) {
            return null;
        }
        try {
            return statement.getInt();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private BigDecimal decimal(Resource resource, String propertyIri) {
        String lexical = lexical(resource, propertyIri);
        if (lexical == null) {
            return null;
        }
        try {
            return new BigDecimal(lexical);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private String lexical(Resource resource, String propertyIri) {
        if (resource == null) {
            return null;
        }
        Statement statement = resource.getProperty(union.createProperty(propertyIri));
        if (statement == null || !statement.getObject().isLiteral()) {
            return null;
        }
        return statement.getLiteral().getLexicalForm();
    }

    private Optional<String> literal(Resource resource, String propertyIri, String language) {
        if (resource == null) {
            return Optional.empty();
        }
        String value = labels.text(resource, union.createProperty(propertyIri), language, null);
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value);
    }

    private List<RDFNode> rdfList(Resource resource, String propertyIri) {
        if (resource == null) {
            return List.of();
        }
        Statement statement = resource.getProperty(union.createProperty(propertyIri));
        if (statement == null || !statement.getObject().isResource()) {
            return List.of();
        }
        Resource head = statement.getResource();
        if (head.canAs(RDFList.class)) {
            return head.as(RDFList.class).asJavaList();
        }
        return List.of();
    }

    private boolean isDatatype(String iri) {
        return (
            iri != null &&
            (iri.startsWith(XSDDatatype.XSD) ||
                iri.equals(RDF.langString.getURI()) ||
                iri.equals(RDF.dtRDFHTML.getURI()) ||
                iri.equals(RDF.dtRDFJSON.getURI()))
        );
    }

    private String localName(String iri) {
        if (iri == null) {
            return "";
        }
        int split = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        if (split < 0) {
            return iri;
        }
        return iri.substring(split + 1);
    }

    private void verifyOwnershipConfiguration() {
        LinkedHashSet<String> conflicts = new LinkedHashSet<>(ownedPropertyIris);
        conflicts.retainAll(referencePropertyIris);
        if (!conflicts.isEmpty()) {
            throw configurationFailure(
                "A semantic property cannot be both owned and referenced: " + conflicts + "."
            );
        }
    }

    private String requiredLocation(String location, String label) {
        String value = clean(location);
        if (value == null) {
            throw configurationFailure("ontology-formmaker.semantic." + label + " must be configured.");
        }
        return value;
    }

    private static Set<String> cleanSet(List<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String value : values) {
            String normalized = clean(value);
            if (normalized != null) {
                result.add(normalized);
            }
        }
        return Set.copyOf(result);
    }

    private static Map<String, String> cleanMap(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            String normalizedKey = clean(key);
            String normalizedValue = clean(value);
            if (normalizedKey != null && normalizedValue != null) {
                result.put(normalizedKey, normalizedValue);
            }
        });
        return Map.copyOf(result);
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static OntologyFormMakerProperties properties(String ontologyLocation, String shapesLocation) {
        OntologyFormMakerProperties properties = new OntologyFormMakerProperties();
        properties.getSemantic().setOntology(ontologyLocation);
        properties.getSemantic().setShapes(shapesLocation);
        return properties;
    }

    private FormMakerException configurationFailure(String message) {
        return new FormMakerException(
            FormMakerException.Category.BAD_REQUEST,
            "SEMANTIC_CONFIGURATION_INVALID",
            message
        );
    }

    private FormMakerException failure(String code, String message, Exception cause) {
        FormMakerException exception = new FormMakerException(
            FormMakerException.Category.SERVICE_UNAVAILABLE,
            code,
            message
        );
        exception.initCause(cause);
        return exception;
    }

    private byte[] readBytes(String location) throws IOException {
        try (InputStream stream = resourceLoader.getResource(location).getInputStream()) {
            return stream.readAllBytes();
        }
    }

    private Model readModel(byte[] data, String location) {
        Model model = ModelFactory.createDefaultModel();
        Lang language = RDFLanguages.filenameToLang(location);
        RDFDataMgr.read(model, new ByteArrayInputStream(data), null, language);
        return model;
    }

    private String checksum(byte[] ontologyBytes, byte[] shapeBytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(ontologyBytes);
            digest.update("\n--ONTOLOGY-FORMMAKER-SHAPES--\n".getBytes(StandardCharsets.UTF_8));
            digest.update(shapeBytes);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private static final class PropertyFacts {

        private final String iri;
        private Resource declaration;
        private final List<Resource> shapes = new ArrayList<>();
        private String datatype;
        private String rangeClass;
        private Integer minCount;
        private Integer maxCount;

        private PropertyFacts(String iri) {
            this.iri = iri;
        }

        private Resource preferredShape() {
            return shapes
                .stream()
                .sorted(Comparator.comparingInt(PropertyFacts::shapeRank))
                .findFirst()
                .orElse(null);
        }

        private static int shapeRank(Resource shape) {
            if (shape.isURIResource()) {
                return 0;
            }
            return 1;
        }
    }

    private static final class PropertyAggregation {

        private SemanticPropertyDescriptor representative;
        private final LinkedHashSet<String> applicableClassIris = new LinkedHashSet<>();

        private void add(String classIri, SemanticPropertyDescriptor property) {
            applicableClassIris.add(classIri);
            if (representative == null || property.minCount() > representative.minCount()) {
                representative = property;
            }
        }
    }
}
