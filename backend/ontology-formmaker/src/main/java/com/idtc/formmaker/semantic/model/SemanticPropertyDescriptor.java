package com.idtc.formmaker.semantic.model;

import java.math.BigDecimal;
import java.util.List;

public record SemanticPropertyDescriptor(
    String iri,
    String label,
    String description,
    SemanticPropertyKind kind,
    String datatype,
    String rangeClassIri,
    int minCount,
    Integer maxCount,
    boolean required,
    boolean multiple,
    boolean systemManaged,
    boolean editable,
    Boolean editableOnCreate,
    SemanticOwnership ownership,
    String suggestedWidget,
    List<SemanticOption> options,
    List<String> allowedRenderModes,
    List<SemanticClassOption> allowedClasses,
    List<String> applicableClassIris,
    String catalogSource,
    String displayPropertyIri,
    String pattern,
    BigDecimal minInclusive,
    BigDecimal maxInclusive,
    Integer minLength,
    Integer maxLength
) {
    public boolean appliesTo(String classIri) {
        return (
            classIri != null &&
            (applicableClassIris == null ||
                applicableClassIris.isEmpty() ||
                applicableClassIris.contains(classIri))
        );
    }

    public SemanticPropertyDescriptor forCreation() {
        if (systemManaged || editable || !Boolean.TRUE.equals(editableOnCreate)) {
            return this;
        }
        return new SemanticPropertyDescriptor(
            iri,
            label,
            description,
            kind,
            datatype,
            rangeClassIri,
            minCount,
            maxCount,
            required,
            multiple,
            systemManaged,
            true,
            editableOnCreate,
            ownership,
            suggestedWidget,
            options,
            allowedRenderModes,
            allowedClasses,
            applicableClassIris,
            catalogSource,
            displayPropertyIri,
            pattern,
            minInclusive,
            maxInclusive,
            minLength,
            maxLength
        );
    }
}
