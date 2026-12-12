package com.idtc.formmaker.form.dto;

import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.semantic.model.SemanticCondition;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import java.util.List;

public record CompiledFormNode(
    String key,
    FormNodeType type,
    String propertyIri,
    String title,
    String description,
    String icon,
    FormNodeLayout layout,
    String renderMode,
    Boolean collapsible,
    Boolean initiallyCollapsed,
    Boolean readOnly,
    Boolean managedBySystem,
    Boolean hiddenWhenManaged,
    Boolean visible,
    SemanticCondition condition,
    Object defaultValue,
    FormDefaultExpression defaultExpression,
    FormSystemExpression systemExpression,
    SemanticOwnership ownership,
    String catalogSource,
    Boolean autoCreate,
    FormRecommendation recommendation,
    String itemLabel,
    SemanticPropertyDescriptor semantic,
    String contextClassIri,
    List<CompiledFormNode> children
) {}
