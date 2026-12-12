package com.idtc.formmaker.semantic.service;

import com.idtc.formmaker.config.OntologyFormMakerProperties;
import com.idtc.formmaker.error.FormMakerException;
import com.idtc.formmaker.semantic.dto.OntologyRecommendationRequest;
import com.idtc.formmaker.semantic.dto.OntologyRecommendationResponse;
import com.idtc.formmaker.semantic.model.SemanticClassDescriptor;
import com.idtc.formmaker.semantic.model.SemanticOption;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import jakarta.annotation.PostConstruct;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import openllet.owlapi.OpenlletReasonerFactory;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDataHasValue;
import org.semanticweb.owlapi.model.OWLDatatype;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLNamedIndividual;
import org.semanticweb.owlapi.model.OWLObjectHasValue;
import org.semanticweb.owlapi.model.OWLObjectIntersectionOf;
import org.semanticweb.owlapi.model.OWLObjectUnionOf;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.semanticweb.owlapi.reasoner.InferenceType;
import org.semanticweb.owlapi.reasoner.OWLReasoner;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

@Service
public class OntologyRecommendationService {

    private static final int MAX_RESOURCE_DEPTH = 6;
    private static final String OPENLLET = "Openllet";
    private static final String NO_INFERENCE_ENGINE = "NONE";
    private static final String DECLARED_VALUE_CRITERIA = "DECLARED_VALUE_CRITERIA";
    private static final String SUBMITTED_VALUE_COVERAGE = "SUBMITTED_VALUE_COVERAGE";
    private static final String ONTOLOGY_SIMILARITY = "ONTOLOGY_SIMILARITY";

    private final ResourceLoader resourceLoader;
    private final SemanticModelRegistry semanticModel;
    private final String ontologyLocation;
    private final String ontologyRelease;
    private OWLOntology sourceOntology;

    public OntologyRecommendationService(
        ResourceLoader resourceLoader,
        SemanticModelRegistry semanticModel,
        OntologyFormMakerProperties properties
    ) {
        this.resourceLoader = resourceLoader;
        this.semanticModel = semanticModel;
        this.ontologyLocation = properties.getSemantic().getOntology();
        String release = properties.getSemantic().getRelease();
        if (release == null || release.isBlank()) {
            release = "unversioned";
        }
        this.ontologyRelease = release.trim();
    }

    @PostConstruct
    void load() {
        if (ontologyLocation == null || ontologyLocation.isBlank()) {
            throw failure(
                "SEMANTIC_RECOMMENDATION_MODEL_UNAVAILABLE",
                "ontology-formmaker.semantic.ontology must be configured.",
                null
            );
        }
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        try (InputStream stream = resourceLoader.getResource(ontologyLocation).getInputStream()) {
            sourceOntology = manager.loadOntologyFromOntologyDocument(stream);
        } catch (Exception exception) {
            throw failure(
                "SEMANTIC_RECOMMENDATION_MODEL_UNAVAILABLE",
                "The configured ontology could not be loaded for recommendations.",
                exception
            );
        }
    }

    public OntologyRecommendationResponse recommend(OntologyRecommendationRequest request) {
        String language = language(request.language());
        ResolvedTarget target = resolveTarget(request, language);
        SemanticResourceSubmission criteria = resolveCriteriaResource(request, target.classIri());
        List<OWLClass> candidates = candidateClasses(target.classIri());

        if (ONTOLOGY_SIMILARITY.equals(request.strategy())) {
            SubmissionFacts submitted = collectSubmittedFacts(criteria, target.classIri(), language);
            List<OntologyRecommendationResponse.Recommendation> recommendations = candidates
                .stream()
                .map(candidate -> similarityRecommendation(candidate, submitted.values(), language))
                .sorted(recommendationOrder())
                .toList();
            return new OntologyRecommendationResponse(
                ontologyRelease,
                target.classIri(),
                NO_INFERENCE_ENGINE,
                SUBMITTED_VALUE_COVERAGE,
                recommendations
            );
        }

        OWLOntologyManager requestManager = OWLManager.createOWLOntologyManager();
        try {
            OWLOntology requestOntology = requestManager.createOntology(
                reasoningAxioms(target.classIri(), candidates)
            );
            OWLDataFactory dataFactory = requestManager.getOWLDataFactory();
            OWLNamedIndividual subject = dataFactory.getOWLNamedIndividual(
                IRI.create("urn:ontology-formmaker:recommendation:" + UUID.randomUUID())
            );
            Set<OWLAxiom> assertions = new LinkedHashSet<>();
            assertions.add(
                dataFactory.getOWLClassAssertionAxiom(
                    dataFactory.getOWLClass(IRI.create(target.classIri())),
                    subject
                )
            );
            SubmissionFacts submitted = new SubmissionFacts();
            assertResourceValues(
                dataFactory,
                assertions,
                subject,
                criteria,
                target.classIri(),
                language,
                0,
                true,
                submitted
            );
            requestManager.addAxioms(requestOntology, assertions);

            OWLReasoner reasoner = OpenlletReasonerFactory.getInstance().createReasoner(requestOntology);
            try {
                reasoner.precomputeInferences(InferenceType.CLASS_HIERARCHY, InferenceType.CLASS_ASSERTIONS);
                boolean ontologyConsistent = reasoner.isConsistent();
                List<OntologyRecommendationResponse.Recommendation> recommendations = candidates
                    .stream()
                    .map(candidate ->
                        recommendation(
                            candidate,
                            subject,
                            reasoner,
                            ontologyConsistent,
                            submitted.values(),
                            language
                        )
                    )
                    .sorted(recommendationOrder())
                    .toList();
                return new OntologyRecommendationResponse(
                    ontologyRelease,
                    target.classIri(),
                    OPENLLET,
                    DECLARED_VALUE_CRITERIA,
                    recommendations
                );
            } finally {
                reasoner.dispose();
            }
        } catch (OWLOntologyCreationException exception) {
            throw failure(
                "SEMANTIC_RECOMMENDATION_FAILED",
                "The ontology recommendation model could not be prepared.",
                exception
            );
        }
    }

    private SubmissionFacts collectSubmittedFacts(
        SemanticResourceSubmission resource,
        String targetClassIri,
        String language
    ) {
        OWLDataFactory dataFactory = sourceOntology.getOWLOntologyManager().getOWLDataFactory();
        SubmissionFacts submitted = new SubmissionFacts();
        assertResourceValues(
            dataFactory,
            new LinkedHashSet<>(),
            dataFactory.getOWLNamedIndividual(
                IRI.create("urn:ontology-formmaker:comparison:" + UUID.randomUUID())
            ),
            resource,
            targetClassIri,
            language,
            0,
            true,
            submitted
        );
        return submitted;
    }

    private Set<OWLAxiom> reasoningAxioms(String targetClassIri, List<OWLClass> candidates) {
        OWLDataFactory dataFactory = sourceOntology.getOWLOntologyManager().getOWLDataFactory();
        Set<OWLAxiom> axioms = new LinkedHashSet<>();
        OWLClass target = dataFactory.getOWLClass(IRI.create(targetClassIri));
        axioms.add(dataFactory.getOWLDeclarationAxiom(target));
        for (OWLClass candidate : candidates) {
            axioms.add(dataFactory.getOWLDeclarationAxiom(candidate));
            axioms.addAll(sourceOntology.getEquivalentClassesAxioms(candidate));
            axioms.addAll(sourceOntology.getSubClassAxiomsForSubClass(candidate));
        }
        return axioms;
    }

    private ResolvedTarget resolveTarget(OntologyRecommendationRequest request, String language) {
        String explicitTarget = trimToNull(request.targetClassIri());
        String context = trimToNull(request.contextClassIri());
        String property = trimToNull(request.targetPropertyIri());
        String relationTarget = null;

        if ((context == null) != (property == null)) {
            throw badRequest(
                "SEMANTIC_RECOMMENDATION_TARGET_INVALID",
                "Para identificar una relación se requieren la clase de contexto y la propiedad."
            );
        }
        if (context != null) {
            SemanticPropertyDescriptor descriptor;
            try {
                descriptor = semanticModel.requireProperty(context, property, language);
            } catch (IllegalArgumentException exception) {
                throw badRequest(
                    "SEMANTIC_RECOMMENDATION_TARGET_INVALID",
                    "La relación indicada no pertenece al contexto semántico."
                );
            }
            if (descriptor.kind() != SemanticPropertyKind.OBJECT || descriptor.rangeClassIri() == null) {
                throw badRequest(
                    "SEMANTIC_RECOMMENDATION_TARGET_INVALID",
                    "La relación indicada no tiene una clase objetivo recomendable."
                );
            }
            relationTarget = descriptor.rangeClassIri();
        }

        String targetClassIri = explicitTarget;
        if (targetClassIri == null) {
            targetClassIri = relationTarget;
        }
        if (targetClassIri == null && request.resource() != null) {
            targetClassIri = trimToNull(request.resource().classIri());
        }
        if (targetClassIri == null || !semanticModel.isKnownClass(targetClassIri)) {
            throw badRequest(
                "SEMANTIC_RECOMMENDATION_TARGET_INVALID",
                "La clase objetivo de la recomendación no existe en la ontología activa."
            );
        }
        if (explicitTarget != null && relationTarget != null && !explicitTarget.equals(relationTarget)) {
            throw badRequest(
                "SEMANTIC_RECOMMENDATION_TARGET_INVALID",
                "La clase objetivo no coincide con el rango de la relación indicada."
            );
        }
        return new ResolvedTarget(targetClassIri, property);
    }

    private SemanticResourceSubmission resolveCriteriaResource(
        OntologyRecommendationRequest request,
        String targetClassIri
    ) {
        SemanticResourceSubmission resource = request.resource();
        if (resource == null) {
            throw badRequest(
                "SEMANTIC_RECOMMENDATION_RESOURCE_REQUIRED",
                "Falta el recurso con los criterios de recomendación."
            );
        }
        if (
            resource.classIri() != null &&
            semanticModel.isKnownClass(resource.classIri()) &&
            semanticModel.isSubclassOrSame(resource.classIri(), targetClassIri)
        ) {
            return resource;
        }

        String relation = trimToNull(request.targetPropertyIri());
        if (relation == null) {
            throw badRequest(
                "SEMANTIC_RECOMMENDATION_RESOURCE_INVALID",
                "El recurso de criterios no corresponde a la clase objetivo."
            );
        }
        List<SemanticResourceSubmission> matches = resource
            .properties()
            .getOrDefault(relation, List.of())
            .stream()
            .filter(
                value ->
                    value != null &&
                    value.kind() == SemanticValueKind.EMBEDDED_RESOURCE &&
                    value.resource() != null
            )
            .map(SemanticValueSubmission::resource)
            .filter(
                child ->
                    child.classIri() != null &&
                    semanticModel.isKnownClass(child.classIri()) &&
                    semanticModel.isSubclassOrSame(child.classIri(), targetClassIri)
            )
            .toList();
        if (matches.size() != 1) {
            throw badRequest(
                "SEMANTIC_RECOMMENDATION_RESOURCE_INVALID",
                "La relación objetivo debe contener exactamente un recurso de criterios."
            );
        }
        return matches.getFirst();
    }

    private List<OWLClass> candidateClasses(String targetClassIri) {
        return semanticModel
            .supportedClassIris(targetClassIri)
            .stream()
            .filter(candidate -> !candidate.equals(targetClassIri))
            .map(IRI::create)
            .map(iri -> sourceOntology.getOWLOntologyManager().getOWLDataFactory().getOWLClass(iri))
            .filter(candidate -> !expectedValues(candidate).isEmpty())
            .sorted(Comparator.comparing(candidate -> candidate.getIRI().toString()))
            .toList();
    }

    private void assertResourceValues(
        OWLDataFactory dataFactory,
        Set<OWLAxiom> assertions,
        OWLNamedIndividual subject,
        SemanticResourceSubmission resource,
        String contextClassIri,
        String language,
        int depth,
        boolean collectRootFacts,
        SubmissionFacts submitted
    ) {
        if (depth > MAX_RESOURCE_DEPTH || resource == null) {
            return;
        }
        String resourceClassIri = resource.classIri();
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : resource.properties().entrySet()) {
            SemanticPropertyDescriptor descriptor = descriptor(
                contextClassIri,
                resourceClassIri,
                entry.getKey(),
                language
            );
            if (descriptor == null) {
                continue;
            }
            List<SemanticValueSubmission> values = entry.getValue();
            if (values == null) {
                values = List.of();
            }
            for (SemanticValueSubmission value : values) {
                assertValue(
                    dataFactory,
                    assertions,
                    subject,
                    descriptor,
                    value,
                    language,
                    depth,
                    collectRootFacts,
                    submitted
                );
            }
        }
    }

    private SemanticPropertyDescriptor descriptor(
        String contextClassIri,
        String resourceClassIri,
        String propertyIri,
        String language
    ) {
        if (resourceClassIri != null && semanticModel.isKnownClass(resourceClassIri)) {
            var concrete = semanticModel.concreteProperty(resourceClassIri, propertyIri, language);
            if (concrete.isPresent()) {
                return concrete.get();
            }
        }
        return semanticModel.property(contextClassIri, propertyIri, language).orElse(null);
    }

    private void assertValue(
        OWLDataFactory dataFactory,
        Set<OWLAxiom> assertions,
        OWLNamedIndividual subject,
        SemanticPropertyDescriptor descriptor,
        SemanticValueSubmission value,
        String language,
        int depth,
        boolean collectRootFacts,
        SubmissionFacts submitted
    ) {
        if (value == null) {
            return;
        }
        IRI propertyIri = IRI.create(descriptor.iri());
        if (
            descriptor.kind() == SemanticPropertyKind.DATATYPE &&
            value.kind() == SemanticValueKind.LITERAL &&
            value.literal() != null
        ) {
            OWLLiteral literal = literal(dataFactory, value.literal(), descriptor.datatype());
            assertions.add(
                dataFactory.getOWLDataPropertyAssertionAxiom(
                    dataFactory.getOWLDataProperty(propertyIri),
                    subject,
                    literal
                )
            );
            if (collectRootFacts) {
                submitted.add(descriptor.iri(), CriterionValue.literal(literal));
            }
            return;
        }
        if (descriptor.kind() != SemanticPropertyKind.OBJECT) {
            return;
        }
        if (value.kind() == SemanticValueKind.REFERENCE && validIri(value.referenceIri())) {
            IRI objectIri = IRI.create(value.referenceIri());
            assertions.add(
                dataFactory.getOWLObjectPropertyAssertionAxiom(
                    dataFactory.getOWLObjectProperty(propertyIri),
                    subject,
                    dataFactory.getOWLNamedIndividual(objectIri)
                )
            );
            if (collectRootFacts) {
                submitted.add(descriptor.iri(), CriterionValue.iri(objectIri.toString()));
            }
            return;
        }
        if (value.kind() != SemanticValueKind.EMBEDDED_RESOURCE || value.resource() == null) {
            return;
        }
        SemanticResourceSubmission child = value.resource();
        OWLNamedIndividual childIndividual = dataFactory.getOWLNamedIndividual(
            IRI.create("urn:ontology-formmaker:recommendation:resource:" + UUID.randomUUID())
        );
        assertions.add(
            dataFactory.getOWLObjectPropertyAssertionAxiom(
                dataFactory.getOWLObjectProperty(propertyIri),
                subject,
                childIndividual
            )
        );
        String childClassIri = child.classIri();
        if (
            childClassIri != null &&
            semanticModel.isKnownClass(childClassIri) &&
            descriptor.rangeClassIri() != null &&
            semanticModel.isSubclassOrSame(childClassIri, descriptor.rangeClassIri())
        ) {
            assertions.add(
                dataFactory.getOWLClassAssertionAxiom(
                    dataFactory.getOWLClass(IRI.create(childClassIri)),
                    childIndividual
                )
            );
        } else if (descriptor.rangeClassIri() != null) {
            assertions.add(
                dataFactory.getOWLClassAssertionAxiom(
                    dataFactory.getOWLClass(IRI.create(descriptor.rangeClassIri())),
                    childIndividual
                )
            );
        }
        assertResourceValues(
            dataFactory,
            assertions,
            childIndividual,
            child,
            descriptor.rangeClassIri(),
            language,
            depth + 1,
            false,
            submitted
        );
    }

    private OWLLiteral literal(OWLDataFactory dataFactory, Object value, String datatypeIri) {
        String lexical = String.valueOf(value);
        if (datatypeIri == null || datatypeIri.isBlank()) {
            return dataFactory.getOWLLiteral(lexical);
        }
        try {
            OWLDatatype datatype = dataFactory.getOWLDatatype(IRI.create(datatypeIri));
            return dataFactory.getOWLLiteral(lexical, datatype);
        } catch (IllegalArgumentException exception) {
            return dataFactory.getOWLLiteral(lexical);
        }
    }

    private OntologyRecommendationResponse.Recommendation recommendation(
        OWLClass candidate,
        OWLNamedIndividual subject,
        OWLReasoner reasoner,
        boolean ontologyConsistent,
        Map<String, Set<CriterionValue>> submitted,
        String language
    ) {
        Map<String, Set<CriterionValue>> expected = expectedValues(candidate);
        List<OntologyRecommendationResponse.Criterion> matched = new ArrayList<>();
        List<OntologyRecommendationResponse.Criterion> missing = new ArrayList<>();
        for (Map.Entry<String, Set<CriterionValue>> entry : expected.entrySet()) {
            Set<CriterionValue> actual = submitted.getOrDefault(entry.getKey(), Set.of());
            OntologyRecommendationResponse.Criterion criterion = criterion(
                entry.getKey(),
                actual,
                entry.getValue(),
                candidate.getIRI().toString(),
                language
            );
            boolean matches = actual.stream().anyMatch(entry.getValue()::contains);
            if (matches) {
                matched.add(criterion);
            } else {
                missing.add(criterion);
            }
        }
        int percentage = 0;
        if (!expected.isEmpty()) {
            percentage = Math.round((matched.size() * 100f) / expected.size());
        }
        SemanticClassDescriptor descriptor = semanticModel.classDescriptor(
            candidate.getIRI().toString(),
            language
        );
        boolean inferred = false;
        if (ontologyConsistent) {
            inferred = reasoner.isEntailed(
                reasoner
                    .getRootOntology()
                    .getOWLOntologyManager()
                    .getOWLDataFactory()
                    .getOWLClassAssertionAxiom(candidate, subject)
            );
        }
        return new OntologyRecommendationResponse.Recommendation(
            candidate.getIRI().toString(),
            candidate.getIRI().getShortForm(),
            descriptor.label(),
            descriptor.description(),
            inferred,
            percentage,
            List.copyOf(matched),
            List.copyOf(missing)
        );
    }

    private OntologyRecommendationResponse.Recommendation similarityRecommendation(
        OWLClass candidate,
        Map<String, Set<CriterionValue>> submitted,
        String language
    ) {
        Map<String, Set<CriterionValue>> expected = expectedValues(candidate);
        List<OntologyRecommendationResponse.Criterion> matched = new ArrayList<>();
        List<OntologyRecommendationResponse.Criterion> missing = new ArrayList<>();
        double accumulatedCoverage = 0;
        for (Map.Entry<String, Set<CriterionValue>> entry : expected.entrySet()) {
            Set<CriterionValue> actual = submitted.getOrDefault(entry.getKey(), Set.of());
            OntologyRecommendationResponse.Criterion criterion = criterion(
                entry.getKey(),
                actual,
                entry.getValue(),
                candidate.getIRI().toString(),
                language
            );
            long matchingSubmittedValues = actual.stream().filter(entry.getValue()::contains).count();
            if (matchingSubmittedValues > 0) {
                matched.add(criterion);
                accumulatedCoverage += (double) matchingSubmittedValues / actual.size();
            } else {
                missing.add(criterion);
            }
        }
        int percentage;
        if (expected.isEmpty()) {
            percentage = 0;
        } else {
            percentage = (int) Math.round((accumulatedCoverage * 100d) / expected.size());
        }
        SemanticClassDescriptor descriptor = semanticModel.classDescriptor(
            candidate.getIRI().toString(),
            language
        );
        return new OntologyRecommendationResponse.Recommendation(
            candidate.getIRI().toString(),
            candidate.getIRI().getShortForm(),
            descriptor.label(),
            descriptor.description(),
            false,
            percentage,
            List.copyOf(matched),
            List.copyOf(missing)
        );
    }

    private Comparator<OntologyRecommendationResponse.Recommendation> recommendationOrder() {
        return Comparator.comparing(OntologyRecommendationResponse.Recommendation::inferredByReasoner)
            .reversed()
            .thenComparing(
                Comparator.comparingInt(
                    OntologyRecommendationResponse.Recommendation::applicationScorePercentage
                ).reversed()
            )
            .thenComparing(OntologyRecommendationResponse.Recommendation::label)
            .thenComparing(OntologyRecommendationResponse.Recommendation::iri);
    }

    private Map<String, Set<CriterionValue>> expectedValues(OWLClass candidate) {
        Map<String, Set<CriterionValue>> result = new LinkedHashMap<>();
        sourceOntology
            .getEquivalentClassesAxioms(candidate)
            .forEach(axiom ->
                axiom
                    .getClassExpressionsMinus(candidate)
                    .forEach(expression -> collectExpectedValues(expression, result))
            );
        sourceOntology
            .getSubClassAxiomsForSubClass(candidate)
            .forEach(axiom -> collectExpectedValues(axiom.getSuperClass(), result));
        return result;
    }

    private void collectExpectedValues(
        OWLClassExpression expression,
        Map<String, Set<CriterionValue>> result
    ) {
        if (expression instanceof OWLDataHasValue restriction && !restriction.getProperty().isAnonymous()) {
            result
                .computeIfAbsent(restriction.getProperty().asOWLDataProperty().getIRI().toString(), ignored ->
                    new LinkedHashSet<>()
                )
                .add(CriterionValue.literal(restriction.getFiller()));
            return;
        }
        if (
            expression instanceof OWLObjectHasValue restriction &&
            !restriction.getProperty().isAnonymous() &&
            !restriction.getFiller().isAnonymous()
        ) {
            result
                .computeIfAbsent(
                    restriction.getProperty().asOWLObjectProperty().getIRI().toString(),
                    ignored -> new LinkedHashSet<>()
                )
                .add(CriterionValue.iri(restriction.getFiller().asOWLNamedIndividual().getIRI().toString()));
            return;
        }
        if (expression instanceof OWLObjectIntersectionOf intersection) {
            intersection.operands().forEach(item -> collectExpectedValues(item, result));
            return;
        }
        if (expression instanceof OWLObjectUnionOf union) {
            union.operands().forEach(item -> collectExpectedValues(item, result));
        }
    }

    private OntologyRecommendationResponse.Criterion criterion(
        String propertyIri,
        Set<CriterionValue> actual,
        Set<CriterionValue> expected,
        String candidateClassIri,
        String language
    ) {
        SemanticPropertyDescriptor descriptor = semanticModel
            .propertiesForClass(candidateClassIri, language)
            .stream()
            .filter(property -> property.iri().equals(propertyIri))
            .findFirst()
            .orElse(null);
        String label;
        if (descriptor == null) {
            label = localName(propertyIri);
        } else {
            label = descriptor.label();
        }
        Map<String, String> valueLabels = new LinkedHashMap<>();
        if (descriptor != null && descriptor.options() != null) {
            for (SemanticOption option : descriptor.options()) {
                valueLabels.put(option.value(), option.label());
                if (option.iri() != null) {
                    valueLabels.put(option.iri(), option.label());
                }
            }
        }
        return new OntologyRecommendationResponse.Criterion(
            propertyIri,
            label,
            actual
                .stream()
                .map(value -> valueLabels.getOrDefault(value.value(), value.display()))
                .sorted()
                .toList(),
            expected
                .stream()
                .map(value -> valueLabels.getOrDefault(value.value(), value.display()))
                .sorted()
                .toList(),
            actual
                .stream()
                .sorted(Comparator.comparing(CriterionValue::key))
                .map(value -> value.responseValue(valueLabels))
                .toList(),
            expected
                .stream()
                .sorted(Comparator.comparing(CriterionValue::key))
                .map(value -> value.responseValue(valueLabels))
                .toList()
        );
    }

    private String language(String language) {
        if (language == null || language.isBlank()) {
            return "es";
        }
        int separator = language.indexOf('-');
        if (separator < 0) {
            return language;
        }
        return language.substring(0, separator);
    }

    private boolean validIri(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            return IRI.create(value).isAbsolute();
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String localName(String iri) {
        int split = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        if (split < 0) {
            return iri;
        }
        return iri.substring(split + 1);
    }

    private FormMakerException badRequest(String code, String message) {
        return new FormMakerException(FormMakerException.Category.BAD_REQUEST, code, message);
    }

    private FormMakerException failure(String code, String message, Exception cause) {
        FormMakerException exception = new FormMakerException(
            FormMakerException.Category.SERVICE_UNAVAILABLE,
            code,
            message
        );
        if (cause != null) {
            exception.initCause(cause);
        }
        return exception;
    }

    private record ResolvedTarget(String classIri, String propertyIri) {}

    private record CriterionValue(String key, String kind, String value, String display) {
        private static CriterionValue literal(OWLLiteral value) {
            return new CriterionValue(
                "literal|" + value.getLiteral() + "|" + value.getDatatype().getIRI() + "|" + value.getLang(),
                "LITERAL",
                value.getLiteral(),
                value.getLiteral()
            );
        }

        private static CriterionValue iri(String value) {
            return new CriterionValue("iri|" + value, "REFERENCE", value, value);
        }

        private OntologyRecommendationResponse.SemanticValue responseValue(Map<String, String> labels) {
            return new OntologyRecommendationResponse.SemanticValue(
                kind,
                value,
                labels.getOrDefault(value, display)
            );
        }
    }

    private static final class SubmissionFacts {

        private final Map<String, Set<CriterionValue>> values = new LinkedHashMap<>();

        private void add(String propertyIri, CriterionValue value) {
            values.computeIfAbsent(propertyIri, ignored -> new LinkedHashSet<>()).add(value);
        }

        private Map<String, Set<CriterionValue>> values() {
            Map<String, Set<CriterionValue>> immutable = new LinkedHashMap<>();
            values.forEach((property, criteria) -> immutable.put(property, Set.copyOf(criteria)));
            return Map.copyOf(immutable);
        }
    }
}
