package com.idtc.formmaker.form.runtime;

import com.idtc.formmaker.form.dto.CompiledFormNode;
import com.idtc.formmaker.form.dto.CompiledFormResponse;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormDefinition;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.entity.FormVersion;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public class FormCompiler {

    private final SemanticModelRegistry semanticModel;

    public FormCompiler(SemanticModelRegistry semanticModel) {
        this.semanticModel = semanticModel;
    }

    public CompiledFormResponse compile(
        FormDefinition definition,
        FormVersion version,
        List<FormNodeDto> nodes,
        String language
    ) {
        return new CompiledFormResponse(
            definition.getFormKey(),
            version.getId(),
            definition.getTargetClassIri(),
            definition.getOperation(),
            semanticModel.checksum(),
            compileNodes(nodes, definition.getTargetClassIri(), language, definition.getOperation())
        );
    }

    private List<CompiledFormNode> compileNodes(
        List<FormNodeDto> nodes,
        String contextClassIri,
        String language,
        FormOperation operation
    ) {
        List<FormNodeDto> safeNodes = List.of();
        if (nodes != null) {
            safeNodes = nodes;
        }
        return safeNodes
            .stream()
            .filter(Objects::nonNull)
            .map(node -> compileNode(node, contextClassIri, language, operation))
            .toList();
    }

    private CompiledFormNode compileNode(
        FormNodeDto node,
        String contextClassIri,
        String language,
        FormOperation operation
    ) {
        SemanticPropertyDescriptor semantic = null;
        String childContext = contextClassIri;
        if (
            (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) &&
            node.propertyIri() != null
        ) {
            semantic = semanticModel.property(contextClassIri, node.propertyIri(), language).orElse(null);
            if (semantic != null && operation == FormOperation.CREATE) {
                semantic = semantic.forCreation();
            }
            if (
                node.type() == FormNodeType.RELATION && semantic != null && semantic.rangeClassIri() != null
            ) {
                childContext = semantic.rangeClassIri();
            }
        }
        return new CompiledFormNode(
            node.key(),
            node.type(),
            node.propertyIri(),
            localized(node.titleTranslations(), node.title(), language),
            localized(node.descriptionTranslations(), node.description(), language),
            node.icon(),
            node.layout(),
            node.renderMode(),
            node.collapsible(),
            node.initiallyCollapsed(),
            node.readOnly(),
            node.managedBySystem(),
            node.hiddenWhenManaged(),
            node.visible() == null || node.visible(),
            node.condition(),
            node.defaultValue(),
            node.defaultExpression(),
            node.systemExpression(),
            node.ownership(),
            node.catalogSource(),
            node.autoCreate(),
            node.recommendation(),
            localized(node.itemLabelTranslations(), node.itemLabel(), language),
            semantic,
            contextClassIri,
            compileNodes(node.children(), childContext, language, operation)
        );
    }

    private String localized(Map<String, String> translations, String fallbackText, String language) {
        if (translations == null || translations.isEmpty()) {
            return fallbackText;
        }
        String preferred = canonicalLanguage(language);
        if (preferred != null && translations.get(preferred) != null) {
            return translations.get(preferred);
        }
        if (translations.get("es") != null) {
            return translations.get("es");
        }
        if (fallbackText != null) {
            return fallbackText;
        }
        return translations.values().stream().findFirst().orElse(null);
    }

    private String canonicalLanguage(String language) {
        if (language == null || language.isBlank()) {
            return null;
        }
        String primary = language.toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        if (primary.matches("[a-z]{2,8}")) {
            return primary;
        }
        return null;
    }
}
