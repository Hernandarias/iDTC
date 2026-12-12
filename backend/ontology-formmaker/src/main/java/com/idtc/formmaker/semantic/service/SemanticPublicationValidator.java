package com.idtc.formmaker.semantic.service;

import com.idtc.formmaker.config.OntologyFormMakerProperties;
import com.idtc.formmaker.error.FormMakerException;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValidationResponse;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import jakarta.annotation.PostConstruct;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.Node;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.ValidationReport;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.shacl.validation.Severity;
import org.apache.jena.sparql.path.P_Link;
import org.apache.jena.vocabulary.RDF;
import org.springframework.stereotype.Service;

@Service
public class SemanticPublicationValidator {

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

    private final SemanticModelRegistry semanticModel;
    private final FormDefinitionService forms;
    private final String semanticRelease;
    private Model staticShapes;

    public SemanticPublicationValidator(
        SemanticModelRegistry semanticModel,
        FormDefinitionService forms,
        OntologyFormMakerProperties properties
    ) {
        this.semanticModel = semanticModel;
        this.forms = forms;
        String release = properties.getSemantic().getRelease();
        if (release == null || release.isBlank()) {
            release = "unversioned";
        }
        this.semanticRelease = release.trim();
    }

    @PostConstruct
    void loadShapes() {
        staticShapes = semanticModel.shapesModel();
    }

    public SemanticValidationResponse validate(
        SemanticResourceSubmission root,
        Long formVersionId,
        String language
    ) {
        Model data = ModelFactory.createDefaultModel();
        List<Resource> focusNodes = new ArrayList<>();
        writeResource(data, root, root.classIri(), focusNodes);
        Shapes shapes = Shapes.parse(validationShapes(language).getGraph());
        ValidationReport report = ShaclValidator.get().validate(shapes, data.getGraph());
        Set<Node> ownedNodes = focusNodes.stream().map(Resource::asNode).collect(Collectors.toSet());
        NavigationIndex navigation = navigation(root, formVersionId);
        List<SemanticValidationResponse.Result> results = new ArrayList<>();
        for (ReportEntry entry : report.getEntries()) {
            if (entry.focusNode() != null && !ownedNodes.contains(entry.focusNode())) {
                continue;
            }
            SemanticValidationResponse.Result result = result(entry, navigation, language);
            if (result != null && !results.contains(result)) {
                results.add(result);
            }
        }
        results.sort(
            Comparator.comparing(SemanticValidationResponse.Result::severity).thenComparing(
                SemanticValidationResponse.Result::message
            )
        );
        boolean publishable = true;
        for (SemanticValidationResponse.Result result : results) {
            if ("VIOLATION".equals(result.severity())) {
                publishable = false;
                break;
            }
        }
        return new SemanticValidationResponse(semanticRelease, publishable, List.copyOf(results));
    }

    public void requirePublishable(
        SemanticResourceSubmission root,
        Long formVersionId,
        String language,
        String spanishFallback,
        String englishFallback
    ) {
        SemanticValidationResponse validation = validate(root, formVersionId, language);
        if (validation.publishable()) {
            return;
        }
        String fallback = spanishFallback;
        if (primaryLanguage(language).equals("en")) {
            fallback = englishFallback;
        }
        List<String> messages = new ArrayList<>();
        for (SemanticValidationResponse.Result result : validation.results()) {
            if ("VIOLATION".equals(result.severity()) && !messages.contains(result.message())) {
                messages.add(result.message());
            }
            if (messages.size() == 5) {
                break;
            }
        }
        String details = fallback;
        if (!messages.isEmpty()) {
            details = String.join("; ", messages);
        }
        throw new FormMakerException(
            FormMakerException.Category.UNPROCESSABLE_ENTITY,
            "SEMANTIC_VALIDATION_FAILED",
            details
        );
    }

    private Resource writeResource(
        Model data,
        SemanticResourceSubmission source,
        String expectedClass,
        List<Resource> focusNodes
    ) {
        Resource target = data.createResource(source.id());
        focusNodes.add(target);
        target.addProperty(RDF.type, data.createResource(source.classIri()));
        if (expectedClass != null && !expectedClass.equals(source.classIri())) {
            target.addProperty(RDF.type, data.createResource(expectedClass));
        }
        String semanticContext;
        if (expectedClass != null) {
            semanticContext = expectedClass;
        } else {
            semanticContext = source.classIri();
        }
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : source.properties().entrySet()) {
            Property predicate = data.createProperty(entry.getKey());
            SemanticPropertyDescriptor descriptor = semanticModel
                .property(source.classIri(), entry.getKey(), "es")
                .or(() -> semanticModel.property(semanticContext, entry.getKey(), "es"))
                .or(() -> semanticModel.property(null, entry.getKey(), "es"))
                .orElse(null);
            addTypeImpliedByProperty(data, target, descriptor, entry.getValue(), semanticContext);
            for (SemanticValueSubmission value : entry.getValue()) {
                writeValue(data, target, predicate, descriptor, value, focusNodes);
            }
        }
        return target;
    }

    private void addTypeImpliedByProperty(
        Model data,
        Resource target,
        SemanticPropertyDescriptor descriptor,
        List<SemanticValueSubmission> values,
        String expectedClass
    ) {
        if (
            descriptor == null ||
            values == null ||
            values.isEmpty() ||
            expectedClass == null ||
            descriptor.applicableClassIris() == null
        ) {
            return;
        }
        List<String> implied = descriptor
            .applicableClassIris()
            .stream()
            .filter(type -> !type.equals(expectedClass))
            .filter(type -> semanticModel.isSubclassOrSame(type, expectedClass))
            .distinct()
            .toList();
        if (implied.size() == 1) {
            target.addProperty(RDF.type, data.createResource(implied.getFirst()));
        }
    }

    private void writeValue(
        Model data,
        Resource target,
        Property predicate,
        SemanticPropertyDescriptor descriptor,
        SemanticValueSubmission value,
        List<Resource> focusNodes
    ) {
        if (value == null || value.kind() == null) {
            return;
        }
        if (value.kind() == SemanticValueKind.LITERAL) {
            if (value.literal() == null) {
                return;
            }
            if (descriptor != null && descriptor.datatype() != null) {
                target.addLiteral(
                    predicate,
                    data.createTypedLiteral(
                        lexicalForm(value.literal(), descriptor.datatype()),
                        TypeMapper.getInstance().getSafeTypeByName(descriptor.datatype())
                    )
                );
            } else {
                target.addLiteral(predicate, value.literal());
            }
            return;
        }
        if (value.kind() == SemanticValueKind.REFERENCE) {
            if (value.referenceIri() == null) {
                return;
            }
            Resource reference = data.createResource(value.referenceIri());
            if (descriptor != null && descriptor.rangeClassIri() != null) {
                reference.addProperty(RDF.type, data.createResource(descriptor.rangeClassIri()));
            }
            target.addProperty(predicate, reference);
            return;
        }
        if (value.resource() == null) {
            return;
        }
        String expectedClass = null;
        if (descriptor != null) {
            expectedClass = descriptor.rangeClassIri();
        }
        Resource child = writeResource(data, value.resource(), expectedClass, focusNodes);
        target.addProperty(predicate, child);
    }

    private String lexicalForm(Object value, String datatype) {
        String lexical = String.valueOf(value);
        if (datatype.endsWith("dateTimeStamp") || datatype.endsWith("dateTime")) {
            try {
                return XSD_DATE_TIME.format(OffsetDateTime.parse(lexical));
            } catch (RuntimeException ignored) {
                return lexical;
            }
        }
        return lexical;
    }

    private SemanticValidationResponse.Result result(
        ReportEntry entry,
        NavigationIndex navigation,
        String language
    ) {
        String generatedMessage = "";
        if (entry.message() != null) {
            generatedMessage = entry.message().trim();
        }
        String severity = "VIOLATION";
        if (entry.severity().equals(Severity.Warning)) {
            severity = "WARNING";
        } else if (entry.severity().equals(Severity.Info)) {
            severity = "INFO";
        }
        String path = resultPath(entry);
        String focus = null;
        if (entry.focusNode() != null) {
            if (entry.focusNode().isURI()) {
                focus = entry.focusNode().getURI();
            } else {
                focus = entry.focusNode().toString();
            }
        }
        String message = shaclMessage(entry, language);
        if (message.isBlank() && !isTechnicalMessage(generatedMessage)) {
            message = generatedMessage;
        }
        ResourceLocation location = navigation.root();
        if (focus != null && navigation.resources().containsKey(focus)) {
            location = navigation.resources().get(focus);
        }
        FormNodeDto field = null;
        if (location != null && path != null) {
            field = directPropertyNodes(location.scope()).get(path);
        }
        String nodeKey = null;
        if (field != null) {
            nodeKey = field.key();
        } else if (location != null) {
            nodeKey = location.ownerNodeKey();
        }
        if (message.isBlank() || isTechnicalMessage(message)) {
            message = fallbackMessage(language);
        }
        List<Object> dataPath = null;
        if (location != null) {
            dataPath = location.dataPath();
            if (path != null) {
                dataPath = append(dataPath, path);
            }
        }
        return new SemanticValidationResponse.Result(severity, message, path, focus, nodeKey, dataPath);
    }

    private boolean isTechnicalMessage(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        return (
            message.contains("focusNode") ||
            message.contains("sourceShape") ||
            message.contains("Node[") ||
            message.contains("Path[") ||
            message.contains("Constraint[") ||
            message.contains("<http://") ||
            message.contains("<https://") ||
            message.contains("<urn:")
        );
    }

    private String fallbackMessage(String language) {
        if (primaryLanguage(language).equals("en")) {
            return "Review this information and try again.";
        }
        return "Revisá esta información y volvé a intentarlo.";
    }

    private String shaclMessage(ReportEntry entry, String language) {
        List<Node> messages = new ArrayList<>();
        if (entry.source() != null) {
            RDFNode source = staticShapes.asRDFNode(entry.source());
            if (source.isResource()) {
                source
                    .asResource()
                    .listProperties(staticShapes.createProperty(SemanticModelRegistry.SH, "message"))
                    .forEachRemaining(statement -> messages.add(statement.getObject().asNode()));
            }
        }
        if (messages.isEmpty()) {
            messages.addAll(entry.messages());
        }
        Node selected = localizedMessageNode(messages, language);
        if (selected == null) {
            return "";
        }
        return selected.getLiteralLexicalForm();
    }

    private Model validationShapes(String language) {
        Model validation = ModelFactory.createDefaultModel().add(staticShapes);
        Property message = validation.createProperty(SemanticModelRegistry.SH, "message");
        List<Resource> sources = validation.listResourcesWithProperty(message).toList();
        for (Resource source : sources) {
            List<Node> messages = source
                .listProperties(message)
                .mapWith(statement -> statement.getObject().asNode())
                .toList();
            if (messages.size() <= 1) {
                continue;
            }
            Node selected = localizedMessageNode(messages, language);
            if (selected != null) {
                source.removeAll(message);
                source.addProperty(message, validation.asRDFNode(selected));
            }
        }
        return validation;
    }

    private Node localizedMessageNode(List<Node> messages, String language) {
        String preferred = primaryLanguage(language);
        for (Node message : messages) {
            if (message.isLiteral() && preferred.equals(message.getLiteralLanguage())) {
                return message;
            }
        }
        for (Node message : messages) {
            if (message.isLiteral() && "es".equals(message.getLiteralLanguage())) {
                return message;
            }
        }
        for (Node message : messages) {
            if (message.isLiteral() && message.getLiteralLanguage().isBlank()) {
                return message;
            }
        }
        for (Node message : messages) {
            if (message.isLiteral()) {
                return message;
            }
        }
        return null;
    }

    private String primaryLanguage(String language) {
        if (language == null || language.isBlank()) {
            return "es";
        }
        String primary = language.toLowerCase(Locale.ROOT).split("[-_,;]", 2)[0].trim();
        if (primary.matches("[a-z]{2,8}")) {
            return primary;
        }
        return "es";
    }

    private String resultPath(ReportEntry entry) {
        if (entry.resultPath() == null) {
            return null;
        }
        if (entry.resultPath() instanceof P_Link link && link.getNode().isURI()) {
            return link.getNode().getURI();
        }
        String value = entry.resultPath().toString();
        if (value.length() > 2 && value.startsWith("<") && value.endsWith(">")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private NavigationIndex navigation(SemanticResourceSubmission root, Long formVersionId) {
        FormDefinitionService.FormTree tree = forms.findTreeByVersionId(formVersionId).orElse(null);
        if (tree == null || !root.classIri().equals(tree.targetClassIri())) {
            return NavigationIndex.empty();
        }
        ResourceLocation rootLocation = new ResourceLocation(tree.nodes(), List.of("root"), null);
        Map<String, ResourceLocation> resources = new LinkedHashMap<>();
        Set<SemanticResourceSubmission> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        indexNavigation(root, rootLocation, resources, visited, 0);
        return new NavigationIndex(Map.copyOf(resources), rootLocation);
    }

    private void indexNavigation(
        SemanticResourceSubmission resource,
        ResourceLocation location,
        Map<String, ResourceLocation> resources,
        Set<SemanticResourceSubmission> visited,
        int depth
    ) {
        if (resource == null || depth > 12 || !visited.add(resource)) {
            return;
        }
        if (resource.id() != null) {
            resources.putIfAbsent(resource.id(), location);
        }
        Map<String, FormNodeDto> nodes = directPropertyNodes(location.scope());
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : resource.properties().entrySet()) {
            FormNodeDto relation = nodes.get(entry.getKey());
            if (relation == null || relation.type() != FormNodeType.RELATION) {
                continue;
            }
            for (int index = 0; index < entry.getValue().size(); index++) {
                SemanticValueSubmission value = entry.getValue().get(index);
                if (
                    value == null ||
                    value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                    value.resource() == null
                ) {
                    continue;
                }
                List<Object> childPath = append(
                    append(append(location.dataPath(), entry.getKey()), index),
                    "resource"
                );
                List<FormNodeDto> childScope = relation.children();
                if (childScope == null) {
                    childScope = List.of();
                }
                indexNavigation(
                    value.resource(),
                    new ResourceLocation(childScope, childPath, relation.key()),
                    resources,
                    visited,
                    depth + 1
                );
            }
        }
    }

    private Map<String, FormNodeDto> directPropertyNodes(List<FormNodeDto> nodes) {
        Map<String, FormNodeDto> result = new LinkedHashMap<>();
        collectPropertyNodes(nodes, result);
        return result;
    }

    private void collectPropertyNodes(List<FormNodeDto> nodes, Map<String, FormNodeDto> target) {
        if (nodes == null) {
            return;
        }
        for (FormNodeDto node : nodes) {
            if (node == null || node.type() == null) {
                continue;
            }
            if (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) {
                if (node.propertyIri() != null) {
                    target.putIfAbsent(node.propertyIri(), node);
                }
            } else {
                collectPropertyNodes(node.children(), target);
            }
        }
    }

    private List<Object> append(List<Object> source, Object value) {
        List<Object> result = new ArrayList<>(source);
        result.add(value);
        return List.copyOf(result);
    }

    private record NavigationIndex(Map<String, ResourceLocation> resources, ResourceLocation root) {
        private static NavigationIndex empty() {
            return new NavigationIndex(Map.of(), null);
        }
    }

    private record ResourceLocation(List<FormNodeDto> scope, List<Object> dataPath, String ownerNodeKey) {}
}
