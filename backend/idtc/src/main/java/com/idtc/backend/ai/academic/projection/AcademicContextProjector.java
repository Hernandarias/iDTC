package com.idtc.backend.ai.academic.projection;

import com.idtc.backend.ai.academic.model.AcademicContextDocument;
import com.idtc.backend.ai.academic.model.AcademicDocumentKind;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.formmaker.semantic.model.SemanticOption;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class AcademicContextProjector {

    private static final Set<String> WORKFLOW_REFERENCES = Set.of(
        Vocabulary.PLANS_PROGRAM,
        Vocabulary.HAS_PLANNING_REVISION,
        Vocabulary.BELONGS_TO_PLANNING,
        Vocabulary.DERIVES_FROM_REVISION,
        Vocabulary.ORIGINATED_BY_DEVELOPMENT,
        Vocabulary.DEVELOPS_PLANNING,
        Vocabulary.INITIAL_PLANNING_REVISION,
        Vocabulary.USES_PLANNING_REVISION
    );

    private final SemanticModelRegistry semanticModel;

    public AcademicContextProjector(SemanticModelRegistry semanticModel) {
        this.semanticModel = semanticModel;
    }

    public AcademicContextDocument project(
        String documentId,
        SemanticResourceSubmission root,
        AcademicDocumentKind kind,
        String title,
        boolean primary,
        String version,
        String language,
        Map<String, String> knownReferences,
        String lifecycleStatus
    ) {
        if (root == null || root.id() == null || root.id().isBlank()) {
            throw new IllegalArgumentException("La raiz academica es obligatoria");
        }
        String safeLanguage;
        if (language == null || language.isBlank()) {
            safeLanguage = "es";
        } else {
            safeLanguage = language.trim();
        }
        Map<String, String> referenceLabels = new LinkedHashMap<>();
        if (knownReferences != null) {
            referenceLabels.putAll(knownReferences);
        }
        collectReferenceLabels(root, referenceLabels);

        StringBuilder content = new StringBuilder();
        content
            .append("# ")
            .append(classLabel(root.classIri(), safeLanguage))
            .append(": ")
            .append(normalize(title))
            .append('\n');
        if (lifecycleStatus != null && !lifecycleStatus.isBlank()) {
            content
                .append("- Estado del recurso: ")
                .append(statusLabel(lifecycleStatus, safeLanguage))
                .append('\n');
        }
        appendProperties(content, root, safeLanguage, referenceLabels, 2);
        String projected = content.toString().strip();
        return new AcademicContextDocument(
            documentId,
            kind,
            title,
            primary,
            version,
            checksum(projected),
            projected
        );
    }

    private void appendProperties(
        StringBuilder target,
        SemanticResourceSubmission resource,
        String language,
        Map<String, String> referenceLabels,
        int level
    ) {
        List<PropertyValues> properties = resource
            .properties()
            .entrySet()
            .stream()
            .filter(entry -> !WORKFLOW_REFERENCES.contains(entry.getKey()))
            .filter(entry -> entry.getValue() != null && !entry.getValue().isEmpty())
            .map(entry ->
                new PropertyValues(
                    descriptor(resource.classIri(), entry.getKey(), language),
                    entry.getKey(),
                    entry.getValue()
                )
            )
            .sorted(Comparator.comparing(PropertyValues::label).thenComparing(PropertyValues::propertyIri))
            .toList();

        for (PropertyValues property : properties) {
            List<String> scalarValues = new ArrayList<>();
            for (SemanticValueSubmission value : property.values()) {
                if (value == null) {
                    continue;
                }
                if (value.kind() == SemanticValueKind.REFERENCE && value.referenceIri() != null) {
                    scalarValues.add(
                        referenceLabel(value.referenceIri(), property.descriptor(), referenceLabels)
                    );
                } else if (value.kind() == SemanticValueKind.LITERAL && value.literal() != null) {
                    scalarValues.add(normalize(String.valueOf(value.literal())));
                }
            }
            scalarValues.removeIf(String::isBlank);
            if (!scalarValues.isEmpty()) {
                target
                    .append("- ")
                    .append(property.label())
                    .append(": ")
                    .append(String.join("; ", scalarValues))
                    .append('\n');
            }
        }

        for (PropertyValues property : properties) {
            List<SemanticResourceSubmission> embedded = new ArrayList<>();
            for (SemanticValueSubmission value : property.values()) {
                if (
                    value != null &&
                    value.kind() == SemanticValueKind.EMBEDDED_RESOURCE &&
                    value.resource() != null
                ) {
                    embedded.add(value.resource());
                }
            }
            if (!embedded.isEmpty()) {
                appendHeading(target, level, property.label());
                for (int index = 0; index < embedded.size(); index++) {
                    SemanticResourceSubmission child = embedded.get(index);
                    String childTitle = displayName(child);
                    if (childTitle == null) {
                        childTitle = classLabel(child.classIri(), language);
                        if (embedded.size() > 1) {
                            childTitle += " " + (index + 1);
                        }
                    }
                    appendHeading(target, level + 1, childTitle);
                    int before = target.length();
                    appendProperties(target, child, language, referenceLabels, level + 2);
                    if (target.length() == before) {
                        target.append("- Sin datos cargados\n");
                    }
                }
            }
        }
    }

    private void appendHeading(StringBuilder target, int requestedLevel, String label) {
        int level = Math.min(Math.max(requestedLevel, 2), 6);
        target.append("\n").append("#".repeat(level)).append(' ').append(normalize(label)).append('\n');
    }

    private void collectReferenceLabels(SemanticResourceSubmission resource, Map<String, String> labels) {
        String displayName = displayName(resource);
        if (resource.id() != null && displayName != null) {
            labels.put(resource.id(), displayName);
        }
        for (List<SemanticValueSubmission> values : resource.properties().values()) {
            for (SemanticValueSubmission value : values) {
                if (value != null && value.resource() != null) {
                    collectReferenceLabels(value.resource(), labels);
                }
            }
        }
    }

    private String displayName(SemanticResourceSubmission resource) {
        for (String property : List.of(
            Vocabulary.NAME,
            Vocabulary.REVISION_NAME,
            Vocabulary.ASSESSMENT_NAME,
            Vocabulary.DESCRIPTION
        )) {
            for (SemanticValueSubmission value : resource.properties().getOrDefault(property, List.of())) {
                if (value != null && value.kind() == SemanticValueKind.LITERAL && value.literal() != null) {
                    String label = normalize(String.valueOf(value.literal()));
                    if (!label.isBlank()) {
                        return label;
                    }
                }
            }
        }
        return null;
    }

    private String referenceLabel(
        String iri,
        SemanticPropertyDescriptor descriptor,
        Map<String, String> knownReferences
    ) {
        String known = knownReferences.get(iri);
        if (known != null && !known.isBlank()) {
            return normalize(known);
        }
        if (descriptor != null && descriptor.options() != null) {
            for (SemanticOption option : descriptor.options()) {
                if (iri.equals(option.iri()) || iri.equals(option.value())) {
                    return normalize(option.label());
                }
            }
        }
        if (iri.startsWith(Vocabulary.DATA)) {
            return "Referencia academica";
        }
        return humanize(localName(iri));
    }

    private SemanticPropertyDescriptor descriptor(String classIri, String propertyIri, String language) {
        return semanticModel
            .property(classIri, propertyIri, language)
            .or(() -> semanticModel.property(null, propertyIri, language))
            .orElse(null);
    }

    private String classLabel(String classIri, String language) {
        if (semanticModel.isKnownClass(classIri)) {
            return semanticModel.classDescriptor(classIri, language).label();
        }
        return humanize(localName(classIri));
    }

    private String localName(String iri) {
        if (iri == null || iri.isBlank()) {
            return "Recurso academico";
        }
        int hash = iri.lastIndexOf('#');
        int slash = iri.lastIndexOf('/');
        int colon = iri.lastIndexOf(':');
        int split = Math.max(hash, Math.max(slash, colon));
        if (split < 0 || split == iri.length() - 1) {
            return iri;
        }
        return iri.substring(split + 1);
    }

    private String humanize(String value) {
        String spaced = value.replace('_', ' ').replace('-', ' ').replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");
        if (spaced.isBlank()) {
            return "Recurso academico";
        }
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    private String statusLabel(String status, String language) {
        if (language.startsWith("en")) {
            return switch (status) {
                case "DRAFT" -> "draft";
                case "PUBLISHED" -> "published";
                case "ACTIVE" -> "active";
                case "ARCHIVED" -> "archived";
                default -> normalize(status);
            };
        }
        if (language.startsWith("pt")) {
            return switch (status) {
                case "DRAFT" -> "rascunho";
                case "PUBLISHED" -> "publicado";
                case "ACTIVE" -> "ativo";
                case "ARCHIVED" -> "arquivado";
                default -> normalize(status);
            };
        }
        return switch (status) {
            case "DRAFT" -> "borrador";
            case "PUBLISHED" -> "publicado";
            case "ACTIVE" -> "activo";
            case "ARCHIVED" -> "archivado";
            default -> normalize(status);
        };
    }

    private String checksum(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no esta disponible", exception);
        }
    }

    private record PropertyValues(
        SemanticPropertyDescriptor descriptor,
        String propertyIri,
        List<SemanticValueSubmission> values
    ) {
        private String label() {
            if (descriptor != null && descriptor.label() != null && !descriptor.label().isBlank()) {
                return descriptor.label();
            }
            int split = Math.max(propertyIri.lastIndexOf('#'), propertyIri.lastIndexOf('/'));
            String local;
            if (split >= 0) {
                local = propertyIri.substring(split + 1);
            } else {
                local = propertyIri;
            }
            return local.replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");
        }
    }
}
