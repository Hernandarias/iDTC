package com.idtc.formmaker.semantic.model;

import java.util.List;

public record SemanticClassDescriptor(
    String iri,
    String label,
    String description,
    boolean formRoot,
    List<SemanticPropertyDescriptor> properties
) {}
