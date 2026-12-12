package com.idtc.formmaker.submission.dto;

public record SemanticValueSubmission(
    SemanticValueKind kind,
    Object literal,
    String referenceIri,
    SemanticResourceSubmission resource
) {
    public SemanticResourceSubmission embeddedResource() {
        return resource;
    }

    public String referenceId() {
        return referenceIri;
    }

    public static SemanticValueSubmission ofLiteral(Object value) {
        return new SemanticValueSubmission(SemanticValueKind.LITERAL, value, null, null);
    }

    public static SemanticValueSubmission ofReference(String iri) {
        return new SemanticValueSubmission(SemanticValueKind.REFERENCE, null, iri, null);
    }

    public static SemanticValueSubmission ofResource(SemanticResourceSubmission resource) {
        return new SemanticValueSubmission(SemanticValueKind.EMBEDDED_RESOURCE, null, null, resource);
    }
}
