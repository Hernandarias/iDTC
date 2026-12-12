package com.idtc.formmaker.form.service;

import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class FormNodeSemanticSettings {

    private FormNodeSemanticSettings() {}

    public static SemanticOwnership ownership(FormNodeDto node, SemanticPropertyDescriptor relation) {
        if (node != null && node.ownership() != null && node.ownership() != SemanticOwnership.UNSPECIFIED) {
            return node.ownership();
        }
        if (relation == null) {
            return SemanticOwnership.UNSPECIFIED;
        }
        return relation.ownership();
    }

    public static String catalogSource(FormNodeDto node, SemanticPropertyDescriptor relation) {
        String configured = null;
        if (node != null) {
            configured = normalized(node.catalogSource());
        }
        if (configured != null) {
            return configured;
        }
        String semanticSource = null;
        if (relation != null) {
            semanticSource = normalized(relation.catalogSource());
        }
        if (semanticSource != null) {
            return semanticSource;
        }
        if (
            ownership(node, relation) == SemanticOwnership.REFERENCE &&
            relation != null &&
            !relation.options().isEmpty()
        ) {
            return "ONTOLOGY";
        }
        return null;
    }

    public static boolean isReadOnly(FormNodeDto node) {
        return (
            node != null &&
            (Boolean.TRUE.equals(node.readOnly()) || Boolean.TRUE.equals(node.managedBySystem()))
        );
    }

    public static boolean isManagedBySystem(FormNodeDto node) {
        return node != null && Boolean.TRUE.equals(node.managedBySystem());
    }

    private static String normalized(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    public static Map<String, FormNodeDto> directNodes(List<FormNodeDto> formNodes) {
        Map<String, FormNodeDto> result = new LinkedHashMap<>();
        collectDirectNodes(formNodes, result);
        return result;
    }

    private static void collectDirectNodes(List<FormNodeDto> formNodes, Map<String, FormNodeDto> target) {
        if (formNodes == null) {
            return;
        }
        for (FormNodeDto node : formNodes) {
            if (node == null || node.type() == null) {
                continue;
            }
            if (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) {
                if (node.propertyIri() != null) {
                    target.putIfAbsent(node.propertyIri(), node);
                }
                continue;
            }
            collectDirectNodes(node.children(), target);
        }
    }

    public static List<FormNodeDto> childNodes(FormNodeDto node) {
        if (node == null || node.children() == null) {
            return List.of();
        }
        return node.children();
    }
}
