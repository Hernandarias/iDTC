package com.idtc.formmaker.submission.service;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.net.URI;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public final class SemanticSubmissionCloner {

    public SemanticResourceSubmission clone(SemanticResourceSubmission source, URI targetRoot) {
        Map<SemanticResourceSubmission, String> clonedIds = new IdentityHashMap<>();
        Map<String, String> referenceRemapping = new LinkedHashMap<>();
        indexIds(source, targetRoot, true, clonedIds, referenceRemapping);
        return cloneResource(source, clonedIds, referenceRemapping);
    }

    private void indexIds(
        SemanticResourceSubmission source,
        URI targetRoot,
        boolean root,
        Map<SemanticResourceSubmission, String> clonedIds,
        Map<String, String> referenceRemapping
    ) {
        if (clonedIds.containsKey(source)) {
            return;
        }
        String clonedId = targetRoot.toString();
        if (!root) {
            clonedId = targetRoot + "/owned/" + localName(source.classIri()) + "/" + UUID.randomUUID();
        }
        clonedIds.put(source, clonedId);
        if (source.id() != null) {
            referenceRemapping.put(source.id(), clonedId);
        }
        for (List<SemanticValueSubmission> values : source.properties().values()) {
            for (SemanticValueSubmission value : values) {
                if (
                    value == null ||
                    value.kind() != SemanticValueKind.EMBEDDED_RESOURCE ||
                    value.resource() == null
                ) {
                    continue;
                }
                indexIds(value.resource(), targetRoot, false, clonedIds, referenceRemapping);
            }
        }
    }

    private SemanticResourceSubmission cloneResource(
        SemanticResourceSubmission source,
        Map<SemanticResourceSubmission, String> clonedIds,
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
                            cloneResource(value.resource(), clonedIds, referenceRemapping)
                        )
                    );
                }
            }
            properties.put(entry.getKey(), List.copyOf(values));
        }
        String sourceId = source.sourceId();
        if (sourceId == null) {
            sourceId = source.id();
        }
        return new SemanticResourceSubmission(clonedIds.get(source), source.classIri(), properties, sourceId);
    }

    private String localName(String iri) {
        int hash = iri.lastIndexOf('#');
        int slash = iri.lastIndexOf('/');
        int split = Math.max(hash, slash);
        if (split >= 0 && split + 1 < iri.length()) {
            return iri.substring(split + 1);
        }
        return "resource";
    }
}
