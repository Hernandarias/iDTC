package com.idtc.formmaker.semantic.model;

import java.util.List;

public record SemanticCondition(
    String operator,
    List<SemanticCondition> conditions,
    SemanticCondition condition,
    String propertyIri,
    Object value
) {}
