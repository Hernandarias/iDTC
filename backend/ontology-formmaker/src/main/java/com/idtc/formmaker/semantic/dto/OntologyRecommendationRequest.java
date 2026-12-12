package com.idtc.formmaker.semantic.dto;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record OntologyRecommendationRequest(
    String contextClassIri,
    String targetPropertyIri,
    String targetClassIri,
    @NotNull @Valid SemanticResourceSubmission resource,
    String language,
    String strategy
) {
    public OntologyRecommendationRequest(
        String contextClassIri,
        String targetPropertyIri,
        String targetClassIri,
        SemanticResourceSubmission resource,
        String language
    ) {
        this(contextClassIri, targetPropertyIri, targetClassIri, resource, language, null);
    }
}
