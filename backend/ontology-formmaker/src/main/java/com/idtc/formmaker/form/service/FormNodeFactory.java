package com.idtc.formmaker.form.service;

import com.idtc.formmaker.error.FormMakerException;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormNodeLayout;
import com.idtc.formmaker.form.dto.FormSystemExpression;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class FormNodeFactory {

    private static final Set<String> RENDER_MODES = Set.of("INLINE", "CARDS", "TABLE", "ACCORDION", "MODAL");

    private final SemanticModelRegistry semanticModel;

    public FormNodeFactory(SemanticModelRegistry semanticModel) {
        this.semanticModel = semanticModel;
    }

    public FormNodeDto create(
        String contextClassIri,
        String propertyIri,
        String language,
        FormOperation operation
    ) {
        if (
            contextClassIri == null ||
            contextClassIri.isBlank() ||
            propertyIri == null ||
            propertyIri.isBlank()
        ) {
            throw new FormMakerException(
                FormMakerException.Category.BAD_REQUEST,
                "FORM_NODE_SEMANTIC_PROPERTY_REQUIRED",
                "Debe indicarse la clase de contexto y la propiedad semántica."
            );
        }
        SemanticPropertyDescriptor descriptor = semanticModel
            .property(contextClassIri.trim(), propertyIri.trim(), language)
            .orElseThrow(() ->
                new FormMakerException(
                    FormMakerException.Category.NOT_FOUND,
                    "FORM_NODE_SEMANTIC_PROPERTY_NOT_FOUND",
                    "La propiedad no está disponible en el contexto del formulario."
                )
            );
        LinkedHashSet<String> classPath = new LinkedHashSet<>();
        classPath.add(contextClassIri.trim());
        return fromDescriptor(descriptor, language, operation, classPath, 0);
    }

    public FormNodeDto fromDescriptor(SemanticPropertyDescriptor descriptor) {
        return fromDescriptor(descriptor, null, FormOperation.EDIT);
    }

    public FormNodeDto fromDescriptor(
        SemanticPropertyDescriptor descriptor,
        String language,
        FormOperation operation
    ) {
        return fromDescriptor(descriptor, language, operation, new LinkedHashSet<>(), 0);
    }

    private FormNodeDto fromDescriptor(
        SemanticPropertyDescriptor source,
        String language,
        FormOperation operation,
        LinkedHashSet<String> classPath,
        int depth
    ) {
        if (source == null || source.iri() == null || source.iri().isBlank()) {
            throw new FormMakerException(
                FormMakerException.Category.BAD_REQUEST,
                "FORM_NODE_DESCRIPTOR_INVALID",
                "El descriptor semántico del nodo no es válido."
            );
        }
        FormOperation effectiveOperation = operation;
        if (effectiveOperation == null) {
            effectiveOperation = FormOperation.EDIT;
        }
        SemanticPropertyDescriptor descriptor = source;
        if (effectiveOperation == FormOperation.CREATE) {
            descriptor = source.forCreation();
        }

        FormNodeType type = FormNodeType.PROPERTY;
        if (descriptor.kind() == SemanticPropertyKind.OBJECT) {
            type = FormNodeType.RELATION;
        }
        SemanticOwnership ownership = configuredOwnership(type, descriptor);
        String catalogSource = catalogSource(ownership, descriptor);
        boolean managedBySystem = descriptor.systemManaged();
        Object defaultValue = defaultValue(descriptor, managedBySystem);
        List<FormNodeDto> children = children(
            type,
            ownership,
            descriptor,
            language,
            effectiveOperation,
            classPath,
            depth
        );

        return new FormNodeDto(
            nodeKey(type),
            type,
            descriptor.iri(),
            null,
            null,
            null,
            null,
            null,
            FormNodeLayout.fullWidth(),
            renderMode(type, ownership, descriptor),
            false,
            false,
            managedBySystem || !descriptor.editable(),
            managedBySystem,
            true,
            true,
            null,
            defaultValue,
            null,
            systemExpression(descriptor),
            ownership,
            catalogSource,
            type == FormNodeType.RELATION &&
                ownership == SemanticOwnership.OWNED &&
                descriptor.minCount() > 0,
            null,
            null,
            null,
            children
        );
    }

    private List<FormNodeDto> children(
        FormNodeType type,
        SemanticOwnership ownership,
        SemanticPropertyDescriptor descriptor,
        String language,
        FormOperation operation,
        LinkedHashSet<String> classPath,
        int depth
    ) {
        if (
            type != FormNodeType.RELATION ||
            ownership != SemanticOwnership.OWNED ||
            descriptor.rangeClassIri() == null ||
            depth >= FormTreeValidationService.MAX_DEPTH ||
            classPath.contains(descriptor.rangeClassIri())
        ) {
            return List.of();
        }
        LinkedHashSet<String> nestedPath = new LinkedHashSet<>(classPath);
        nestedPath.add(descriptor.rangeClassIri());
        return semanticModel
            .propertiesForClass(descriptor.rangeClassIri(), language)
            .stream()
            .filter(child -> child.kind() == SemanticPropertyKind.DATATYPE || child.rangeClassIri() != null)
            .filter(child -> !recursiveOwnedRelation(child, nestedPath))
            .map(child -> fromDescriptor(child, language, operation, nestedPath, depth + 1))
            .toList();
    }

    private boolean recursiveOwnedRelation(SemanticPropertyDescriptor descriptor, Set<String> classPath) {
        return (
            descriptor.kind() == SemanticPropertyKind.OBJECT &&
            descriptor.ownership() == SemanticOwnership.OWNED &&
            descriptor.rangeClassIri() != null &&
            classPath.contains(descriptor.rangeClassIri())
        );
    }

    private SemanticOwnership configuredOwnership(FormNodeType type, SemanticPropertyDescriptor descriptor) {
        if (
            type != FormNodeType.RELATION ||
            descriptor.ownership() == null ||
            descriptor.ownership() == SemanticOwnership.UNSPECIFIED
        ) {
            return null;
        }
        return descriptor.ownership();
    }

    private String catalogSource(SemanticOwnership ownership, SemanticPropertyDescriptor descriptor) {
        if (ownership != SemanticOwnership.REFERENCE) {
            return null;
        }
        String configured = upper(descriptor.catalogSource());
        if (configured != null) {
            return configured;
        }
        if (descriptor.options() != null && !descriptor.options().isEmpty()) {
            return "ONTOLOGY";
        }
        return null;
    }

    private String renderMode(
        FormNodeType type,
        SemanticOwnership ownership,
        SemanticPropertyDescriptor descriptor
    ) {
        if (type != FormNodeType.RELATION || ownership == SemanticOwnership.REFERENCE) {
            return null;
        }
        if (descriptor.allowedRenderModes() != null) {
            for (String allowed : descriptor.allowedRenderModes()) {
                String normalized = upper(allowed);
                if (normalized != null && RENDER_MODES.contains(normalized)) {
                    return normalized;
                }
            }
        }
        return "CARDS";
    }

    private Object defaultValue(SemanticPropertyDescriptor descriptor, boolean managedBySystem) {
        if (
            descriptor.kind() == SemanticPropertyKind.DATATYPE &&
            descriptor.required() &&
            !managedBySystem &&
            descriptor.editable() &&
            "boolean".equals(datatype(descriptor.datatype()))
        ) {
            return false;
        }
        return null;
    }

    private FormSystemExpression systemExpression(SemanticPropertyDescriptor descriptor) {
        if (!descriptor.systemManaged() || descriptor.kind() != SemanticPropertyKind.DATATYPE) {
            return null;
        }
        return switch (datatype(descriptor.datatype())) {
            case "datetime", "datetimestamp" -> new FormSystemExpression("CURRENT_DATETIME");
            case "date" -> new FormSystemExpression("CURRENT_DATE");
            case "gyear" -> new FormSystemExpression("CURRENT_YEAR");
            default -> null;
        };
    }

    private String nodeKey(FormNodeType type) {
        return type.name().toLowerCase(Locale.ROOT) + "-" + UUID.randomUUID();
    }

    private String datatype(String iri) {
        if (iri == null || iri.isBlank()) {
            return "";
        }
        int separator = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return iri.substring(separator + 1).toLowerCase(Locale.ROOT);
    }

    private String upper(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
