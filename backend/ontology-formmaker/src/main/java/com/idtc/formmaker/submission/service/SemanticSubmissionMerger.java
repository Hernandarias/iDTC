package com.idtc.formmaker.submission.service;

import static com.idtc.formmaker.form.service.FormNodeSemanticSettings.childNodes;
import static com.idtc.formmaker.form.service.FormNodeSemanticSettings.directNodes;

import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class SemanticSubmissionMerger {

    public SemanticResourceSubmission mergeForForm(
        SemanticResourceSubmission source,
        SemanticResourceSubmission submitted,
        List<FormNodeDto> formNodes
    ) {
        Map<String, String> sourceToSubmittedIds = new LinkedHashMap<>();
        indexMergeIdentifiers(source, submitted, formNodes, sourceToSubmittedIds);
        SemanticResourceSubmission merged = mergeForFormValues(source, submitted, formNodes);
        return remapReferences(merged, sourceToSubmittedIds);
    }

    public SemanticResourceSubmission restoreMissingForForm(
        SemanticResourceSubmission fallback,
        SemanticResourceSubmission current,
        List<FormNodeDto> formNodes
    ) {
        Map<String, String> fallbackToCurrentIds = new LinkedHashMap<>();
        if (fallback.id() != null && current.id() != null) {
            fallbackToCurrentIds.put(fallback.id(), current.id());
        }
        SemanticResourceSubmission restored = restoreMissingValues(
            fallback,
            current,
            formNodes,
            fallbackToCurrentIds
        );
        return remapReferences(restored, fallbackToCurrentIds);
    }

    private SemanticResourceSubmission restoreMissingValues(
        SemanticResourceSubmission fallback,
        SemanticResourceSubmission current,
        List<FormNodeDto> formNodes,
        Map<String, String> fallbackToCurrentIds
    ) {
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(current.properties());
        for (Map.Entry<String, FormNodeDto> entry : nodes.entrySet()) {
            FormNodeDto node = entry.getValue();
            if (Boolean.TRUE.equals(node.managedBySystem())) {
                continue;
            }
            List<SemanticValueSubmission> fallbackValues = fallback.properties().get(entry.getKey());
            if (fallbackValues == null || fallbackValues.isEmpty()) {
                continue;
            }
            List<SemanticValueSubmission> currentValues = properties.get(entry.getKey());
            if (currentValues == null || currentValues.isEmpty()) {
                properties.put(entry.getKey(), fallbackValues);
                continue;
            }
            if (node.type() != FormNodeType.RELATION) {
                continue;
            }
            properties.put(
                entry.getKey(),
                restoreMissingEmbeddedValues(
                    fallbackValues,
                    currentValues,
                    childNodes(node),
                    fallbackToCurrentIds
                )
            );
        }
        return new SemanticResourceSubmission(
            current.id(),
            current.classIri(),
            properties,
            current.sourceId()
        );
    }

    private List<SemanticValueSubmission> restoreMissingEmbeddedValues(
        List<SemanticValueSubmission> fallbackValues,
        List<SemanticValueSubmission> currentValues,
        List<FormNodeDto> childNodes,
        Map<String, String> fallbackToCurrentIds
    ) {
        List<SemanticResourceSubmission> fallbackResources = fallbackValues
            .stream()
            .map(this::embeddedResource)
            .filter(Objects::nonNull)
            .toList();
        if (fallbackResources.isEmpty()) {
            return currentValues;
        }
        Set<SemanticResourceSubmission> used = Collections.newSetFromMap(new IdentityHashMap<>());
        List<SemanticValueSubmission> restored = new ArrayList<>();
        for (int index = 0; index < currentValues.size(); index++) {
            SemanticValueSubmission value = currentValues.get(index);
            SemanticResourceSubmission currentChild = embeddedResource(value);
            if (currentChild == null) {
                restored.add(value);
                continue;
            }
            SemanticResourceSubmission fallbackChild = matchingFallbackChild(
                fallbackResources,
                currentChild,
                index,
                used
            );
            if (fallbackChild == null) {
                restored.add(value);
                continue;
            }
            used.add(fallbackChild);
            if (fallbackChild.id() != null && currentChild.id() != null) {
                fallbackToCurrentIds.put(fallbackChild.id(), currentChild.id());
            }
            restored.add(
                SemanticValueSubmission.ofResource(
                    restoreMissingValues(fallbackChild, currentChild, childNodes, fallbackToCurrentIds)
                )
            );
        }
        return List.copyOf(restored);
    }

    private SemanticResourceSubmission matchingFallbackChild(
        List<SemanticResourceSubmission> candidates,
        SemanticResourceSubmission current,
        int index,
        Set<SemanticResourceSubmission> used
    ) {
        SemanticResourceSubmission best = null;
        int bestScore = 0;
        for (SemanticResourceSubmission candidate : candidates) {
            if (used.contains(candidate)) {
                continue;
            }
            int score = semanticIdentityScore(candidate, current);
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        if (best != null) {
            return best;
        }
        if (index < candidates.size() && !used.contains(candidates.get(index))) {
            return candidates.get(index);
        }
        return candidates
            .stream()
            .filter(candidate -> !used.contains(candidate))
            .findFirst()
            .orElse(null);
    }

    private int semanticIdentityScore(SemanticResourceSubmission left, SemanticResourceSubmission right) {
        if (left.id() != null && left.id().equals(right.id())) {
            return 1000;
        }
        if (
            right.sourceId() != null &&
            (right.sourceId().equals(left.id()) || right.sourceId().equals(left.sourceId()))
        ) {
            return 1000;
        }
        int score;
        if (Objects.equals(left.classIri(), right.classIri())) {
            score = 1;
        } else {
            score = 0;
        }
        Set<String> leftLiterals = directLiteralLexicalForms(left);
        for (String literal : directLiteralLexicalForms(right)) {
            if (leftLiterals.contains(literal)) {
                score += 10;
            }
        }
        return score;
    }

    private Set<String> directLiteralLexicalForms(SemanticResourceSubmission resource) {
        Set<String> result = new LinkedHashSet<>();
        for (List<SemanticValueSubmission> values : resource.properties().values()) {
            for (SemanticValueSubmission value : values) {
                if (value != null && value.kind() == SemanticValueKind.LITERAL && value.literal() != null) {
                    result.add(String.valueOf(value.literal()));
                }
            }
        }
        return result;
    }

    private void indexMergeIdentifiers(
        SemanticResourceSubmission source,
        SemanticResourceSubmission submitted,
        List<FormNodeDto> formNodes,
        Map<String, String> sourceToSubmittedIds
    ) {
        if (source.id() != null && submitted.id() != null) {
            sourceToSubmittedIds.put(source.id(), submitted.id());
        }
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        for (Map.Entry<String, FormNodeDto> entry : nodes.entrySet()) {
            List<SemanticValueSubmission> sourceValues = source
                .properties()
                .getOrDefault(entry.getKey(), List.of());
            List<SemanticValueSubmission> submittedValues = submitted
                .properties()
                .getOrDefault(entry.getKey(), List.of());
            for (int index = 0; index < submittedValues.size(); index++) {
                SemanticResourceSubmission submittedChild = embeddedResource(submittedValues.get(index));
                SemanticResourceSubmission sourceChild = matchingSourceChild(
                    sourceValues,
                    submittedChild,
                    index
                );
                if (sourceChild == null || submittedChild == null) {
                    continue;
                }
                indexMergeIdentifiers(
                    sourceChild,
                    submittedChild,
                    childNodes(entry.getValue()),
                    sourceToSubmittedIds
                );
            }
        }
    }

    private SemanticResourceSubmission mergeForFormValues(
        SemanticResourceSubmission source,
        SemanticResourceSubmission submitted,
        List<FormNodeDto> formNodes
    ) {
        Map<String, FormNodeDto> nodes = directNodes(formNodes);
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(source.properties());
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : submitted.properties().entrySet()) {
            FormNodeDto node = nodes.get(entry.getKey());
            if (
                node == null ||
                Boolean.TRUE.equals(node.managedBySystem()) ||
                Boolean.TRUE.equals(node.readOnly())
            ) {
                continue;
            }
            properties.put(
                entry.getKey(),
                mergeSubmittedValues(
                    source.properties().get(entry.getKey()),
                    entry.getValue(),
                    childNodes(node)
                )
            );
        }
        String mergedId = source.id();
        if (submitted.id() != null) {
            mergedId = submitted.id();
        }
        return new SemanticResourceSubmission(
            mergedId,
            submitted.classIri(),
            properties,
            submitted.sourceId()
        );
    }

    private List<SemanticValueSubmission> mergeSubmittedValues(
        List<SemanticValueSubmission> source,
        List<SemanticValueSubmission> submitted,
        List<FormNodeDto> childNodes
    ) {
        if (submitted == null) {
            return List.of();
        }
        List<SemanticValueSubmission> merged = new ArrayList<>();
        for (int index = 0; index < submitted.size(); index++) {
            SemanticValueSubmission value = submitted.get(index);
            if (
                value == null ||
                value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                value.resource() == null
            ) {
                if (value != null) {
                    merged.add(value);
                }
                continue;
            }
            SemanticResourceSubmission sourceChild = matchingSourceChild(source, value.resource(), index);
            if (sourceChild == null) {
                merged.add(value);
                continue;
            }
            merged.add(
                SemanticValueSubmission.ofResource(
                    mergeForFormValues(sourceChild, value.resource(), childNodes)
                )
            );
        }
        return List.copyOf(merged);
    }

    private SemanticResourceSubmission matchingSourceChild(
        List<SemanticValueSubmission> source,
        SemanticResourceSubmission submitted,
        int index
    ) {
        if (source == null || submitted == null) {
            return null;
        }
        String submittedSourceId = submitted.sourceId();
        if (submittedSourceId != null) {
            for (SemanticValueSubmission candidate : source) {
                SemanticResourceSubmission resource = embeddedResource(candidate);
                if (resource != null && submittedSourceId.equals(resource.sourceId())) {
                    return resource;
                }
            }
            return null;
        }
        if (submitted.id() != null) {
            for (SemanticValueSubmission candidate : source) {
                SemanticResourceSubmission resource = embeddedResource(candidate);
                if (resource != null && submitted.id().equals(resource.id())) {
                    return resource;
                }
            }
        }
        boolean stableOriginsAvailable = source
            .stream()
            .map(this::embeddedResource)
            .filter(Objects::nonNull)
            .anyMatch(resource -> resource.sourceId() != null);
        if (stableOriginsAvailable) {
            return null;
        }
        if (index >= source.size()) {
            return null;
        }
        SemanticValueSubmission value = source.get(index);
        if (value == null || value.kind() != SemanticValueKind.EMBEDDED_RESOURCE) {
            return null;
        }
        return value.resource();
    }

    private SemanticResourceSubmission embeddedResource(SemanticValueSubmission value) {
        if (value == null || value.kind() != SemanticValueKind.EMBEDDED_RESOURCE) {
            return null;
        }
        return value.resource();
    }

    private SemanticResourceSubmission remapReferences(
        SemanticResourceSubmission source,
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
                            remapReferences(value.resource(), referenceRemapping)
                        )
                    );
                }
            }
            properties.put(entry.getKey(), List.copyOf(values));
        }
        return new SemanticResourceSubmission(source.id(), source.classIri(), properties, source.sourceId());
    }
}
