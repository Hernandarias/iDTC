package com.idtc.formmaker.semantic.dto;

import java.util.List;

public record OntologyRecommendationResponse(
    String ontologyRelease,
    String targetClassIri,
    String inferenceEngine,
    String scoringMethod,
    List<Recommendation> recommendations
) {
    public record Recommendation(
        String iri,
        String key,
        String label,
        String description,
        boolean inferredByReasoner,
        int applicationScorePercentage,
        List<Criterion> matchedCriteria,
        List<Criterion> missingCriteria
    ) {}

    public record Criterion(
        String propertyIri,
        String label,
        List<String> submittedValues,
        List<String> expectedValues,
        List<SemanticValue> submittedSemanticValues,
        List<SemanticValue> expectedSemanticValues
    ) {}

    public record SemanticValue(String kind, String value, String display) {}
}
