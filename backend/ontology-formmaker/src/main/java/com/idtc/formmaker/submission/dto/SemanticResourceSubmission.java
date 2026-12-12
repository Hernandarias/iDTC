package com.idtc.formmaker.submission.dto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record SemanticResourceSubmission(
    String id,
    String classIri,
    Map<String, List<SemanticValueSubmission>> properties,
    String sourceId
) {
    public SemanticResourceSubmission(
        String id,
        String classIri,
        Map<String, List<SemanticValueSubmission>> properties
    ) {
        this(id, classIri, properties, null);
    }

    public SemanticResourceSubmission {
        if (properties == null) {
            properties = Map.of();
        } else {
            properties = immutableCopy(properties);
        }
    }

    private static Map<String, List<SemanticValueSubmission>> immutableCopy(
        Map<String, List<SemanticValueSubmission>> source
    ) {
        Map<String, List<SemanticValueSubmission>> copy = new LinkedHashMap<>();
        source.forEach((key, values) -> {
            List<SemanticValueSubmission> safeValues = List.of();
            if (values != null) {
                safeValues = List.copyOf(values);
            }
            copy.put(key, safeValues);
        });
        return Map.copyOf(copy);
    }
}
