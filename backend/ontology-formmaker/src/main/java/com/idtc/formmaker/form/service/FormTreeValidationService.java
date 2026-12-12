package com.idtc.formmaker.form.service;

import com.idtc.formmaker.form.dto.FormDefaultExpression;
import com.idtc.formmaker.form.dto.FormIssue;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.dto.FormRecommendation;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.semantic.model.SemanticCondition;
import com.idtc.formmaker.semantic.model.SemanticOwnership;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.model.SemanticPropertyKind;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class FormTreeValidationService {

    public static final int MAX_DEPTH = 8;
    private static final Set<String> FORM_RENDER_MODES = Set.of(
        "INLINE",
        "CARDS",
        "TABLE",
        "ACCORDION",
        "MODAL"
    );
    private static final Set<String> CATALOG_SOURCES = Set.of("ONTOLOGY", "AGGREGATE");

    private final SemanticModelRegistry semanticModel;
    private final SystemManagedValueService systemManagedValues;

    public FormTreeValidationService(
        SemanticModelRegistry semanticModel,
        SystemManagedValueService systemManagedValues
    ) {
        this.semanticModel = semanticModel;
        this.systemManagedValues = systemManagedValues;
    }

    public List<FormIssue> validate(String targetClassIri, List<FormNodeDto> nodes, boolean strict) {
        return validate(targetClassIri, nodes, strict, FormOperation.EDIT);
    }

    public List<FormIssue> validate(
        String targetClassIri,
        List<FormNodeDto> nodes,
        boolean strict,
        FormOperation operation
    ) {
        ArrayList<FormIssue> issues = new ArrayList<>();
        List<FormNodeDto> safeNodes = List.of();
        if (nodes != null) {
            safeNodes = nodes;
        }
        FormOperation effectiveOperation = FormOperation.EDIT;
        if (operation != null) {
            effectiveOperation = operation;
        }
        if (safeNodes.isEmpty()) {
            issues.add(
                FormIssue.violation(
                    "FORM_EMPTY",
                    "El formulario debe tener al menos una pestaña o sección visible.",
                    null,
                    null
                )
            );
            return List.copyOf(issues);
        }
        boolean visibleRoot = safeNodes
            .stream()
            .anyMatch(
                node ->
                    node != null && (node.type() == FormNodeType.TAB || node.type() == FormNodeType.SECTION)
            );
        if (!visibleRoot) {
            issues.add(
                FormIssue.violation(
                    "FORM_VISIBLE_CONTAINER_REQUIRED",
                    "El formulario debe comenzar con una pestaña o sección.",
                    null,
                    null
                )
            );
        }

        Set<String> keys = new HashSet<>();
        validateScope(
            targetClassIri,
            Set.of(targetClassIri),
            safeNodes,
            strict,
            new LinkedHashSet<>(Set.of(targetClassIri)),
            0,
            effectiveOperation,
            keys,
            issues
        );
        return List.copyOf(issues);
    }

    private void validateScope(
        String contextClassIri,
        Set<String> supportedClassIris,
        List<FormNodeDto> nodes,
        boolean strict,
        LinkedHashSet<String> classPath,
        int depth,
        FormOperation operation,
        Set<String> keys,
        List<FormIssue> issues
    ) {
        if (depth > MAX_DEPTH) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEPTH_EXCEEDED",
                    "La profundidad del formulario no puede superar " + MAX_DEPTH + " niveles.",
                    null,
                    null
                )
            );
            return;
        }
        Set<String> pathsInScope = new HashSet<>();
        List<FormNodeDto> scopedNodes = List.of();
        if (nodes != null) {
            scopedNodes = nodes;
        }
        for (FormNodeDto node : scopedNodes) {
            if (node == null) {
                continue;
            }
            String key = clean(node.key());
            if (key == null) {
                issues.add(
                    FormIssue.violation(
                        "FORM_NODE_KEY_REQUIRED",
                        "Cada nodo debe tener una clave estable.",
                        null,
                        null
                    )
                );
            } else if (!keys.add(key)) {
                issues.add(
                    FormIssue.violation(
                        "FORM_NODE_KEY_DUPLICATED",
                        "La clave de nodo está repetida.",
                        key,
                        node.propertyIri()
                    )
                );
            }
            if (node.type() == null) {
                issues.add(
                    FormIssue.violation(
                        "FORM_NODE_TYPE_REQUIRED",
                        "Cada nodo debe tener un tipo.",
                        key,
                        node.propertyIri()
                    )
                );
                continue;
            }
            validateLayout(node, issues);
            validateCondition(contextClassIri, supportedClassIris, node, issues);
            switch (node.type()) {
                case TAB, SECTION, GROUP -> validateContainerNode(
                    contextClassIri,
                    supportedClassIris,
                    node,
                    key,
                    strict,
                    classPath,
                    depth,
                    operation,
                    keys,
                    issues
                );
                case PROPERTY -> validatePropertyNode(
                    contextClassIri,
                    supportedClassIris,
                    node,
                    key,
                    operation,
                    pathsInScope,
                    issues
                );
                case RELATION -> validateRelationNode(
                    contextClassIri,
                    supportedClassIris,
                    node,
                    key,
                    strict,
                    classPath,
                    depth,
                    operation,
                    keys,
                    pathsInScope,
                    issues
                );
            }
        }
    }

    private void validateContainerNode(
        String contextClassIri,
        Set<String> supportedClassIris,
        FormNodeDto node,
        String key,
        boolean strict,
        LinkedHashSet<String> classPath,
        int depth,
        FormOperation operation,
        Set<String> keys,
        List<FormIssue> issues
    ) {
        if (node.type() == FormNodeType.TAB && depth > 0) {
            issues.add(
                FormIssue.violation(
                    "FORM_TAB_ROOT_ONLY",
                    "Las pestañas sólo pueden existir en la raíz del formulario.",
                    key,
                    null
                )
            );
        }
        if (clean(node.propertyIri()) != null) {
            issues.add(
                FormIssue.violation(
                    "FORM_CONTAINER_PROPERTY_FORBIDDEN",
                    "Una pestaña, sección o grupo no puede apuntar a una propiedad.",
                    key,
                    node.propertyIri()
                )
            );
        }
        validateContainerSettings(node, issues);
        validateScope(
            contextClassIri,
            supportedClassIris,
            safeChildren(node),
            strict,
            classPath,
            depth + 1,
            operation,
            keys,
            issues
        );
    }

    private void validatePropertyNode(
        String contextClassIri,
        Set<String> supportedClassIris,
        FormNodeDto node,
        String key,
        FormOperation operation,
        Set<String> pathsInScope,
        List<FormIssue> issues
    ) {
        SemanticPropertyDescriptor property = property(
            contextClassIri,
            supportedClassIris,
            node,
            issues,
            SemanticPropertyKind.DATATYPE
        );
        if (property != null) {
            boolean validManagedField = validateManagedBySystem(contextClassIri, node, property, issues);
            if (!validManagedField) {
                return;
            }
            if (!pathsInScope.add(property.iri())) {
                issues.add(
                    FormIssue.violation(
                        "FORM_PROPERTY_DUPLICATED",
                        "La misma propiedad no puede repetirse en el mismo contexto.",
                        key,
                        property.iri()
                    )
                );
            }
            validateEditable(property, node, operation, issues);
            validateDefaultValue(node, property, issues);
            validateDefaultExpression(contextClassIri, node, property, issues);
            validatePropertySettings(node, issues);
        }
        if (!safeChildren(node).isEmpty()) {
            issues.add(
                FormIssue.violation(
                    "FORM_PROPERTY_CHILDREN_FORBIDDEN",
                    "Un campo literal no puede tener hijos.",
                    key,
                    node.propertyIri()
                )
            );
        }
    }

    private void validateRelationNode(
        String contextClassIri,
        Set<String> supportedClassIris,
        FormNodeDto node,
        String key,
        boolean strict,
        LinkedHashSet<String> classPath,
        int depth,
        FormOperation operation,
        Set<String> keys,
        Set<String> pathsInScope,
        List<FormIssue> issues
    ) {
        SemanticPropertyDescriptor relation = property(
            contextClassIri,
            supportedClassIris,
            node,
            issues,
            SemanticPropertyKind.OBJECT
        );
        if (relation == null) {
            return;
        }
        if (!pathsInScope.add(relation.iri())) {
            issues.add(
                FormIssue.violation(
                    "FORM_PROPERTY_DUPLICATED",
                    "La misma relación no puede repetirse en el mismo contexto.",
                    key,
                    relation.iri()
                )
            );
        }
        boolean validManagedField = validateManagedBySystem(contextClassIri, node, relation, issues);
        if (!validManagedField) {
            return;
        }
        validateEditable(relation, node, operation, issues);
        validateRelationSettings(contextClassIri, node, relation, issues);
        if (relation.rangeClassIri() == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_RELATION_RANGE_REQUIRED",
                    "La relación no tiene una clase rango determinada.",
                    key,
                    relation.iri()
                )
            );
            return;
        }
        SemanticOwnership ownership = FormNodeSemanticSettings.ownership(node, relation);
        if (ownership == SemanticOwnership.UNSPECIFIED) {
            issues.add(
                FormIssue.violation(
                    "FORM_RELATION_OWNERSHIP_REQUIRED",
                    "La relación necesita una política de recurso embebido o referencia.",
                    key,
                    relation.iri()
                )
            );
        }
        validateRenderMode(relation, node, issues);
        if (ownership == SemanticOwnership.REFERENCE && !safeChildren(node).isEmpty()) {
            issues.add(
                FormIssue.violation(
                    "FORM_REFERENCE_CHILDREN_FORBIDDEN",
                    "Una referencia de catálogo no puede editar propiedades del recurso destino.",
                    key,
                    relation.iri()
                )
            );
            return;
        }
        boolean validateNestedScope =
            !safeChildren(node).isEmpty() || (strict && ownership == SemanticOwnership.OWNED);
        if (!validateNestedScope) {
            return;
        }
        if (classPath.contains(relation.rangeClassIri())) {
            issues.add(
                FormIssue.violation(
                    "FORM_RECURSIVE_CYCLE",
                    "La relación genera un ciclo recursivo.",
                    key,
                    relation.iri()
                )
            );
            return;
        }
        LinkedHashSet<String> nestedPath = new LinkedHashSet<>(classPath);
        nestedPath.add(relation.rangeClassIri());
        Set<String> nestedSupportedClasses;
        if (relation.allowedClasses().isEmpty()) {
            nestedSupportedClasses = Set.copyOf(semanticModel.supportedClassIris(relation.rangeClassIri()));
        } else {
            nestedSupportedClasses = relation
                .allowedClasses()
                .stream()
                .map(option -> option.iri())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        }
        validateScope(
            relation.rangeClassIri(),
            nestedSupportedClasses,
            safeChildren(node),
            strict,
            nestedPath,
            depth + 1,
            operation,
            keys,
            issues
        );
    }

    private SemanticPropertyDescriptor property(
        String contextClassIri,
        Set<String> supportedClassIris,
        FormNodeDto node,
        List<FormIssue> issues,
        SemanticPropertyKind expectedKind
    ) {
        String propertyIri = clean(node.propertyIri());
        if (propertyIri == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_PROPERTY_IRI_REQUIRED",
                    "El nodo debe apuntar a una propiedad semántica.",
                    node.key(),
                    null
                )
            );
            return null;
        }
        SemanticPropertyDescriptor descriptor = semanticModel
            .property(contextClassIri, propertyIri, "es")
            .orElse(null);
        if (descriptor == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_PROPERTY_CONTEXT_INVALID",
                    "La propiedad no pertenece al contexto semántico actual.",
                    node.key(),
                    propertyIri
                )
            );
            return null;
        }
        if (supportedClassIris.stream().noneMatch(descriptor::appliesTo)) {
            issues.add(
                FormIssue.violation(
                    "FORM_PROPERTY_CONTEXT_INVALID",
                    "La propiedad no aplica a ninguna clase concreta admitida en este contexto.",
                    node.key(),
                    propertyIri
                )
            );
            return null;
        }
        if (descriptor.kind() != expectedKind) {
            String code = "FORM_RELATION_KIND_INVALID";
            String message = "Un nodo RELATION debe apuntar a una object property.";
            if (expectedKind == SemanticPropertyKind.DATATYPE) {
                code = "FORM_PROPERTY_KIND_INVALID";
                message = "Un nodo PROPERTY debe apuntar a una datatype property.";
            }
            issues.add(FormIssue.violation(code, message, node.key(), propertyIri));
            return null;
        }
        return descriptor;
    }

    private void validateContainerSettings(FormNodeDto node, List<FormIssue> issues) {
        if (node.defaultValue() != null || node.defaultExpression() != null) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEFAULT_VALUE_CONTAINER_FORBIDDEN",
                    "Sólo un campo literal puede tener un valor inicial.",
                    node.key(),
                    null
                )
            );
        }
        if (
            node.ownership() != null ||
            clean(node.catalogSource()) != null ||
            Boolean.TRUE.equals(node.autoCreate()) ||
            Boolean.TRUE.equals(node.managedBySystem()) ||
            node.systemExpression() != null ||
            node.recommendation() != null
        ) {
            issues.add(
                FormIssue.violation(
                    "FORM_RELATION_SETTINGS_CONTAINER_FORBIDDEN",
                    "La configuración de relación sólo puede usarse en una relación.",
                    node.key(),
                    null
                )
            );
        }
    }

    private void validatePropertySettings(FormNodeDto node, List<FormIssue> issues) {
        if (
            node.ownership() != null ||
            clean(node.catalogSource()) != null ||
            Boolean.TRUE.equals(node.autoCreate()) ||
            node.recommendation() != null
        ) {
            issues.add(
                FormIssue.violation(
                    "FORM_RELATION_SETTINGS_PROPERTY_FORBIDDEN",
                    "La configuración de relación no puede usarse en un campo literal.",
                    node.key(),
                    node.propertyIri()
                )
            );
        }
    }

    private void validateDefaultValue(
        FormNodeDto node,
        SemanticPropertyDescriptor property,
        List<FormIssue> issues
    ) {
        Object defaultValue = node.defaultValue();
        if (defaultValue == null) {
            return;
        }
        if (property.multiple()) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEFAULT_VALUE_MULTIPLE_FORBIDDEN",
                    "Un valor inicial sólo se admite en campos de un valor.",
                    node.key(),
                    property.iri()
                )
            );
            return;
        }
        if (!validLiteralDefault(defaultValue, property)) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEFAULT_VALUE_DATATYPE_INVALID",
                    "El valor inicial no coincide con el tipo o las restricciones del campo.",
                    node.key(),
                    property.iri()
                )
            );
        }
    }

    private void validateDefaultExpression(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        List<FormIssue> issues
    ) {
        FormDefaultExpression expression = node.defaultExpression();
        if (expression == null) {
            return;
        }
        if (node.defaultValue() != null) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEFAULT_EXPRESSION_CONFLICT",
                    "El valor inicial debe ser fijo o dinámico, no ambos.",
                    node.key(),
                    target.iri()
                )
            );
            return;
        }
        if (target.multiple()) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEFAULT_EXPRESSION_MULTIPLE_FORBIDDEN",
                    "Un valor inicial dinámico sólo se admite en campos de un valor.",
                    node.key(),
                    target.iri()
                )
            );
            return;
        }
        String kind = upper(expression.kind());
        if (kind == null) {
            defaultExpressionIssue(node, target, issues, "Falta el tipo de valor inicial dinámico.");
            return;
        }
        switch (kind) {
            case "CURRENT_YEAR" -> requireNumericTarget(node, target, issues);
            case "CURRENT_DATE" -> requireDateTarget(node, target, false, issues);
            case "CURRENT_DATETIME" -> requireDateTarget(node, target, true, issues);
            case "UUID" -> {
                if (!isText(target)) {
                    defaultExpressionIssue(
                        node,
                        target,
                        issues,
                        "UUID sólo puede usarse en campos de texto."
                    );
                }
            }
            case "FIELD" -> validateCopyExpression(contextClassIri, node, target, expression, issues);
            case "NUMERIC_OPERATION" -> validateNumericExpression(
                contextClassIri,
                node,
                target,
                expression,
                issues
            );
            case "DATE_OPERATION" -> validateDateExpression(
                contextClassIri,
                node,
                target,
                expression,
                issues
            );
            default -> defaultExpressionIssue(
                node,
                target,
                issues,
                "La utilidad de valor inicial no es válida."
            );
        }
    }

    private void validateCopyExpression(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        FormDefaultExpression expression,
        List<FormIssue> issues
    ) {
        SemanticPropertyDescriptor source = expressionProperty(
            contextClassIri,
            expression.sourcePropertyIri()
        );
        if (source == null || target.iri().equals(source.iri()) || !compatibleDefaultType(source, target)) {
            defaultExpressionIssue(
                node,
                target,
                issues,
                "El campo de origen no existe o no tiene un tipo compatible."
            );
        }
    }

    private void validateNumericExpression(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        FormDefaultExpression expression,
        List<FormIssue> issues
    ) {
        if (!isNumeric(target)) {
            defaultExpressionIssue(
                node,
                target,
                issues,
                "Las operaciones numéricas sólo pueden aplicarse a campos numéricos."
            );
            return;
        }
        SemanticPropertyDescriptor source = expressionProperty(
            contextClassIri,
            expression.sourcePropertyIri()
        );
        if (source == null || target.iri().equals(source.iri()) || !isNumeric(source)) {
            defaultExpressionIssue(
                node,
                target,
                issues,
                "La operación necesita un campo numérico de origen."
            );
        }
        String operator = upper(expression.operator());
        if (operator == null || !Set.of("ADD", "SUBTRACT", "MULTIPLY", "DIVIDE").contains(operator)) {
            defaultExpressionIssue(node, target, issues, "El operador numérico no es válido.");
        }
        String mode = upper(expression.operandMode());
        if ("FIXED".equals(mode)) {
            if (expression.operandValue() == null) {
                defaultExpressionIssue(node, target, issues, "Falta el valor fijo de la operación.");
            }
        } else if ("FIELD".equals(mode)) {
            SemanticPropertyDescriptor operand = expressionProperty(
                contextClassIri,
                expression.operandPropertyIri()
            );
            if (operand == null || target.iri().equals(operand.iri()) || !isNumeric(operand)) {
                defaultExpressionIssue(
                    node,
                    target,
                    issues,
                    "El segundo operando debe ser un campo numérico."
                );
            }
        } else {
            defaultExpressionIssue(node, target, issues, "Falta indicar el segundo operando.");
        }
        String roundingMode = upper(expression.roundingMode());
        if (
            roundingMode != null &&
            !Set.of("NONE", "CEILING", "FLOOR", "HALF_UP", "DOWN").contains(roundingMode)
        ) {
            defaultExpressionIssue(node, target, issues, "El modo de redondeo no es válido.");
        }
    }

    private void validateDateExpression(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        FormDefaultExpression expression,
        List<FormIssue> issues
    ) {
        if (!isDate(target)) {
            defaultExpressionIssue(
                node,
                target,
                issues,
                "Las operaciones de fecha sólo pueden aplicarse a campos de fecha o fecha y hora."
            );
            return;
        }
        String sourceMode = upper(expression.dateSource());
        if ("FIELD".equals(sourceMode)) {
            SemanticPropertyDescriptor source = expressionProperty(
                contextClassIri,
                expression.sourcePropertyIri()
            );
            if (
                source == null || target.iri().equals(source.iri()) || !compatibleDefaultType(source, target)
            ) {
                defaultExpressionIssue(
                    node,
                    target,
                    issues,
                    "La fecha de origen no existe o no tiene un tipo compatible."
                );
            }
        } else if (!"CURRENT".equals(sourceMode)) {
            defaultExpressionIssue(node, target, issues, "Falta indicar la fecha de origen.");
        }
        String operator = upper(expression.operator());
        if (operator == null || !Set.of("ADD", "SUBTRACT").contains(operator)) {
            defaultExpressionIssue(node, target, issues, "El operador de fecha no es válido.");
        }
        String dateUnit = upper(expression.dateUnit());
        if (
            dateUnit == null ||
            !Set.of("MINUTES", "HOURS", "DAYS", "WEEKS", "MONTHS", "YEARS").contains(dateUnit)
        ) {
            defaultExpressionIssue(node, target, issues, "La unidad de fecha no es válida.");
        }
        if (isDateOnly(target) && dateUnit != null && Set.of("MINUTES", "HOURS").contains(dateUnit)) {
            defaultExpressionIssue(node, target, issues, "Una fecha sin hora no admite minutos u horas.");
        }
        String amountMode = upper(expression.amountMode());
        if ("FIXED".equals(amountMode)) {
            if (expression.amountValue() == null) {
                defaultExpressionIssue(node, target, issues, "Falta la cantidad a sumar o restar.");
            }
        } else if ("FIELD".equals(amountMode)) {
            SemanticPropertyDescriptor amount = expressionProperty(
                contextClassIri,
                expression.amountPropertyIri()
            );
            if (amount == null || target.iri().equals(amount.iri()) || !isNumeric(amount)) {
                defaultExpressionIssue(
                    node,
                    target,
                    issues,
                    "La cantidad debe provenir de un campo numérico."
                );
            }
        } else {
            defaultExpressionIssue(node, target, issues, "Falta indicar la cantidad de la operación.");
        }
    }

    private SemanticPropertyDescriptor expressionProperty(String contextClassIri, String propertyIri) {
        String iri = clean(propertyIri);
        if (iri == null) {
            return null;
        }
        SemanticPropertyDescriptor property = semanticModel.property(contextClassIri, iri, "es").orElse(null);
        if (property == null || property.kind() != SemanticPropertyKind.DATATYPE) {
            return null;
        }
        return property;
    }

    private boolean compatibleDefaultType(
        SemanticPropertyDescriptor source,
        SemanticPropertyDescriptor target
    ) {
        if (isNumeric(source) && isNumeric(target)) {
            return true;
        }
        if (isDateOnly(source) && isDateOnly(target)) {
            return true;
        }
        if (isDateTime(source) && isDateTime(target)) {
            return true;
        }
        if (isBoolean(source) && isBoolean(target)) {
            return true;
        }
        return isText(source) && isText(target);
    }

    private void requireNumericTarget(
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        List<FormIssue> issues
    ) {
        if (!isNumeric(target)) {
            defaultExpressionIssue(
                node,
                target,
                issues,
                "El año actual sólo puede usarse en un campo numérico."
            );
        }
    }

    private void requireDateTarget(
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        boolean dateTime,
        List<FormIssue> issues
    ) {
        if (dateTime && !isDateTime(target)) {
            defaultExpressionIssue(
                node,
                target,
                issues,
                "La fecha y hora actual requiere un campo dateTime."
            );
        }
        if (!dateTime && !isDateOnly(target)) {
            defaultExpressionIssue(node, target, issues, "La fecha actual requiere un campo date.");
        }
    }

    private void defaultExpressionIssue(
        FormNodeDto node,
        SemanticPropertyDescriptor target,
        List<FormIssue> issues,
        String message
    ) {
        issues.add(FormIssue.violation("FORM_DEFAULT_EXPRESSION_INVALID", message, node.key(), target.iri()));
    }

    private boolean isNumeric(SemanticPropertyDescriptor property) {
        String datatype = datatype(property);
        return Set.of(
            "byte",
            "decimal",
            "double",
            "float",
            "int",
            "integer",
            "long",
            "negativeinteger",
            "nonnegativeinteger",
            "nonpositiveinteger",
            "positiveinteger",
            "short",
            "unsignedbyte",
            "unsignedint",
            "unsignedlong",
            "unsignedshort"
        ).contains(datatype);
    }

    private boolean isDate(SemanticPropertyDescriptor property) {
        return isDateOnly(property) || isDateTime(property);
    }

    private boolean isDateOnly(SemanticPropertyDescriptor property) {
        return "date".equals(datatype(property));
    }

    private boolean isDateTime(SemanticPropertyDescriptor property) {
        return Set.of("datetime", "datetimestamp").contains(datatype(property));
    }

    private boolean isBoolean(SemanticPropertyDescriptor property) {
        return "boolean".equals(datatype(property));
    }

    private boolean isText(SemanticPropertyDescriptor property) {
        String datatype = datatype(property);
        return (
            datatype.isEmpty() || Set.of("string", "normalizedstring", "token", "anyuri").contains(datatype)
        );
    }

    private String datatype(SemanticPropertyDescriptor property) {
        String value = property.datatype();
        if (value == null) {
            return "";
        }
        String local = value.substring(Math.max(value.lastIndexOf('#'), value.lastIndexOf('/')) + 1);
        return local.toLowerCase(Locale.ROOT);
    }

    private String upper(String value) {
        String clean = clean(value);
        if (clean == null) {
            return null;
        }
        return clean.toUpperCase(Locale.ROOT);
    }

    private boolean validateManagedBySystem(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor property,
        List<FormIssue> issues
    ) {
        if (!Boolean.TRUE.equals(node.managedBySystem())) {
            if (node.systemExpression() != null) {
                issues.add(
                    FormIssue.violation(
                        "FORM_SYSTEM_EXPRESSION_MANAGED_REQUIRED",
                        "Una expresión del sistema sólo puede usarse en un campo gestionado por el sistema.",
                        node.key(),
                        property.iri()
                    )
                );
            }
            return true;
        }
        boolean supplied = systemManagedValues.supports(contextClassIri, node, property);
        if (!supplied) {
            issues.add(
                FormIssue.violation(
                    "FORM_MANAGED_BY_SYSTEM_UNSUPPORTED",
                    "No existe una expresión ni un proveedor capaz de generar este campo.",
                    node.key(),
                    property.iri()
                )
            );
        }
        if (node.defaultValue() != null || node.defaultExpression() != null) {
            issues.add(
                FormIssue.violation(
                    "FORM_MANAGED_BY_SYSTEM_DEFAULT_FORBIDDEN",
                    "Un campo gestionado por el sistema no puede tener un valor inicial del formulario.",
                    node.key(),
                    property.iri()
                )
            );
        }
        return supplied;
    }

    private boolean validLiteralDefault(Object value, SemanticPropertyDescriptor property) {
        String datatype = property.datatype();
        if (
            datatype == null ||
            datatype.endsWith("#string") ||
            datatype.endsWith("#normalizedString") ||
            datatype.endsWith("#token")
        ) {
            return value instanceof String text && validLiteralOption(text, property);
        }
        if (datatype.endsWith("#boolean")) {
            return value instanceof Boolean;
        }
        if (
            datatype.endsWith("#integer") ||
            datatype.endsWith("#int") ||
            datatype.endsWith("#long") ||
            datatype.endsWith("#nonNegativeInteger") ||
            datatype.endsWith("#positiveInteger")
        ) {
            BigDecimal number = decimal(value);
            if (number == null || number.stripTrailingZeros().scale() > 0) {
                return false;
            }
            if (datatype.endsWith("#positiveInteger") && number.signum() <= 0) {
                return false;
            }
            if (datatype.endsWith("#nonNegativeInteger") && number.signum() < 0) {
                return false;
            }
            return validNumericFacets(number, property);
        }
        if (datatype.endsWith("#decimal") || datatype.endsWith("#double") || datatype.endsWith("#float")) {
            BigDecimal number = decimal(value);
            return number != null && validNumericFacets(number, property);
        }
        if (datatype.endsWith("#anyURI")) {
            return value instanceof String text && !text.isBlank();
        }
        return value instanceof String;
    }

    private boolean validLiteralOption(String value, SemanticPropertyDescriptor property) {
        return (
            property.options().isEmpty() ||
            property
                .options()
                .stream()
                .anyMatch(option -> value.equals(option.value()))
        );
    }

    private boolean validNumericFacets(BigDecimal value, SemanticPropertyDescriptor property) {
        if (property.minInclusive() != null && value.compareTo(property.minInclusive()) < 0) {
            return false;
        }
        return property.maxInclusive() == null || value.compareTo(property.maxInclusive()) <= 0;
    }

    private BigDecimal decimal(Object value) {
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        return null;
    }

    private void validateRelationSettings(
        String contextClassIri,
        FormNodeDto node,
        SemanticPropertyDescriptor relation,
        List<FormIssue> issues
    ) {
        if (node.defaultValue() != null || node.defaultExpression() != null) {
            issues.add(
                FormIssue.violation(
                    "FORM_DEFAULT_VALUE_RELATION_FORBIDDEN",
                    "Las relaciones no pueden tener un valor inicial literal.",
                    node.key(),
                    relation.iri()
                )
            );
        }
        SemanticOwnership ownership = FormNodeSemanticSettings.ownership(node, relation);
        String catalogSource = FormNodeSemanticSettings.catalogSource(node, relation);
        if (ownership == SemanticOwnership.OWNED && catalogSource != null) {
            issues.add(
                FormIssue.violation(
                    "FORM_CATALOG_SOURCE_OWNED_FORBIDDEN",
                    "Un recurso embebido no puede usar una fuente de catálogo.",
                    node.key(),
                    relation.iri()
                )
            );
        }
        if (ownership == SemanticOwnership.REFERENCE && catalogSource == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_REFERENCE_CATALOG_SOURCE_REQUIRED",
                    "Una relación de referencia necesita una fuente de catálogo.",
                    node.key(),
                    relation.iri()
                )
            );
        }
        if (catalogSource != null && !CATALOG_SOURCES.contains(catalogSource)) {
            issues.add(
                FormIssue.violation(
                    "FORM_CATALOG_SOURCE_INVALID",
                    "La fuente de catálogo no está soportada por el formulario.",
                    node.key(),
                    relation.iri()
                )
            );
        }
        if (Boolean.TRUE.equals(node.autoCreate()) && ownership != SemanticOwnership.OWNED) {
            issues.add(
                FormIssue.violation(
                    "FORM_AUTO_CREATE_REFERENCE_FORBIDDEN",
                    "Sólo una relación de recurso embebido puede crear un valor inicial.",
                    node.key(),
                    relation.iri()
                )
            );
        }
        validateRecommendation(node, relation, issues);
    }

    private void validateRecommendation(
        FormNodeDto node,
        SemanticPropertyDescriptor relation,
        List<FormIssue> issues
    ) {
        FormRecommendation recommendation = node.recommendation();
        if (recommendation == null) {
            return;
        }
        String strategy = clean(recommendation.strategy());
        if (strategy == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_RECOMMENDATION_STRATEGY_REQUIRED",
                    "La recomendación necesita una estrategia.",
                    node.key(),
                    relation.iri()
                )
            );
        }
        String targetClassIri = clean(recommendation.targetClassIri());
        if (
            targetClassIri != null &&
            (!semanticModel.isKnownClass(targetClassIri) ||
                relation.rangeClassIri() == null ||
                !semanticModel.isSubclassOrSame(targetClassIri, relation.rangeClassIri()))
        ) {
            issues.add(
                FormIssue.violation(
                    "FORM_RECOMMENDATION_TARGET_INVALID",
                    "La clase objetivo de la recomendación no coincide con el rango de la relación.",
                    node.key(),
                    relation.iri()
                )
            );
        }
    }

    private void validateCondition(
        String contextClassIri,
        Set<String> supportedClassIris,
        FormNodeDto node,
        List<FormIssue> issues
    ) {
        if (node.condition() == null) {
            return;
        }
        validateConditionExpression(contextClassIri, supportedClassIris, node.condition(), node, issues);
    }

    private void validateConditionExpression(
        String contextClassIri,
        Set<String> supportedClassIris,
        SemanticCondition condition,
        FormNodeDto node,
        List<FormIssue> issues
    ) {
        String operator = clean(condition.operator());
        if (operator == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_CONDITION_OPERATOR_REQUIRED",
                    "La condición necesita un operador.",
                    node.key(),
                    node.propertyIri()
                )
            );
            return;
        }
        switch (operator.toUpperCase(Locale.ROOT)) {
            case "AND", "OR" -> {
                if (condition.conditions() == null || condition.conditions().isEmpty()) {
                    issues.add(
                        FormIssue.violation(
                            "FORM_CONDITION_CHILDREN_REQUIRED",
                            "La condición compuesta necesita al menos una condición.",
                            node.key(),
                            node.propertyIri()
                        )
                    );
                    return;
                }
                condition.conditions().forEach(child -> {
                    if (child == null) {
                        issues.add(
                            FormIssue.violation(
                                "FORM_CONDITION_INVALID",
                                "La condición contiene un valor inválido.",
                                node.key(),
                                node.propertyIri()
                            )
                        );
                    } else {
                        validateConditionExpression(contextClassIri, supportedClassIris, child, node, issues);
                    }
                });
            }
            case "NOT" -> {
                if (condition.condition() == null) {
                    issues.add(
                        FormIssue.violation(
                            "FORM_CONDITION_CHILD_REQUIRED",
                            "La negación necesita una condición.",
                            node.key(),
                            node.propertyIri()
                        )
                    );
                    return;
                }
                validateConditionExpression(
                    contextClassIri,
                    supportedClassIris,
                    condition.condition(),
                    node,
                    issues
                );
            }
            case "CLASS_EQUALS" -> {
                if (
                    !(condition.value() instanceof String classIri) ||
                    !semanticModel.isKnownClass(classIri) ||
                    !semanticModel.isSubclassOrSame(classIri, contextClassIri) ||
                    !supportedClassIris.contains(classIri) ||
                    clean(condition.propertyIri()) != null
                ) {
                    issues.add(
                        FormIssue.violation(
                            "FORM_CONDITION_CLASS_INVALID",
                            "La condición necesita un tipo permitido del mismo elemento.",
                            node.key(),
                            node.propertyIri()
                        )
                    );
                }
            }
            case "EQUALS", "NOT_EQUALS", "IN", "EXISTS", "NOT_EXISTS" -> validateConditionProperty(
                contextClassIri,
                supportedClassIris,
                condition,
                node,
                issues
            );
            default -> issues.add(
                FormIssue.violation(
                    "FORM_CONDITION_OPERATOR_INVALID",
                    "El operador de condición no está soportado.",
                    node.key(),
                    node.propertyIri()
                )
            );
        }
    }

    private void validateConditionProperty(
        String contextClassIri,
        Set<String> supportedClassIris,
        SemanticCondition condition,
        FormNodeDto node,
        List<FormIssue> issues
    ) {
        String propertyIri = clean(condition.propertyIri());
        if (propertyIri == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_CONDITION_PROPERTY_REQUIRED",
                    "La condición necesita una propiedad del mismo recurso.",
                    node.key(),
                    node.propertyIri()
                )
            );
            return;
        }
        if (propertyIri.equals(clean(node.propertyIri()))) {
            issues.add(
                FormIssue.violation(
                    "FORM_CONDITION_SELF_REFERENCE",
                    "Un campo no puede depender de sí mismo.",
                    node.key(),
                    propertyIri
                )
            );
            return;
        }
        SemanticPropertyDescriptor descriptor = semanticModel
            .property(contextClassIri, propertyIri, "es")
            .orElse(null);
        if (descriptor == null || supportedClassIris.stream().noneMatch(descriptor::appliesTo)) {
            issues.add(
                FormIssue.violation(
                    "FORM_CONDITION_PROPERTY_INVALID",
                    "La condición apunta a una propiedad fuera de su contexto.",
                    node.key(),
                    propertyIri
                )
            );
            return;
        }
        String operator = condition.operator().toUpperCase(Locale.ROOT);
        if (!(operator.equals("EQUALS") || operator.equals("NOT_EQUALS") || operator.equals("IN"))) {
            return;
        }
        if (condition.value() == null) {
            issues.add(
                FormIssue.violation(
                    "FORM_CONDITION_VALUE_REQUIRED",
                    "La condición necesita un valor de comparación.",
                    node.key(),
                    propertyIri
                )
            );
        } else if (!descriptor.options().isEmpty()) {
            List<?> values = List.of(condition.value());
            if (condition.value() instanceof List<?> list) {
                values = list;
            }
            if (values.stream().anyMatch(value -> !validLiteralOption(String.valueOf(value), descriptor))) {
                issues.add(
                    FormIssue.violation(
                        "FORM_CONDITION_VALUE_INVALID",
                        "La condición usa una opción que no existe en el modelo semántico.",
                        node.key(),
                        propertyIri
                    )
                );
            }
        }
    }

    private void validateEditable(
        SemanticPropertyDescriptor property,
        FormNodeDto node,
        FormOperation operation,
        List<FormIssue> issues
    ) {
        if (property.systemManaged() && !Boolean.TRUE.equals(node.readOnly())) {
            issues.add(
                FormIssue.violation(
                    "FORM_SYSTEM_MANAGED_EDITABLE",
                    "Una propiedad gestionada por el sistema sólo puede mostrarse como lectura.",
                    node.key(),
                    property.iri()
                )
            );
        }
        boolean editable = editableDuring(property, operation);
        if (!property.systemManaged() && !editable && !Boolean.TRUE.equals(node.readOnly())) {
            issues.add(
                FormIssue.violation(
                    "FORM_ONTOLOGY_READ_ONLY_EDITABLE",
                    "La ontología declara esta propiedad como sólo lectura.",
                    node.key(),
                    property.iri()
                )
            );
        }
    }

    private boolean editableDuring(SemanticPropertyDescriptor property, FormOperation operation) {
        if (property.systemManaged()) {
            return false;
        }
        if (property.editable()) {
            return true;
        }
        if (operation == FormOperation.CREATE) {
            return Boolean.TRUE.equals(property.editableOnCreate());
        }
        return false;
    }

    private void validateRenderMode(
        SemanticPropertyDescriptor relation,
        FormNodeDto node,
        List<FormIssue> issues
    ) {
        String renderMode = clean(node.renderMode());
        if (renderMode == null) {
            return;
        }
        if (!FORM_RENDER_MODES.contains(renderMode.toUpperCase(Locale.ROOT))) {
            issues.add(
                FormIssue.violation(
                    "FORM_RENDER_MODE_NOT_ALLOWED",
                    "El modo de presentación no está soportado por el formulario.",
                    node.key(),
                    relation.iri()
                )
            );
        }
    }

    private void validateLayout(FormNodeDto node, List<FormIssue> issues) {
        if (
            node.layout() == null ||
            invalidSpan(node.layout().desktop()) ||
            invalidSpan(node.layout().tablet()) ||
            invalidSpan(node.layout().mobile())
        ) {
            issues.add(
                FormIssue.violation(
                    "FORM_LAYOUT_INVALID",
                    "Los anchos responsive deben estar entre 1 y 12.",
                    node.key(),
                    node.propertyIri()
                )
            );
        }
    }

    private boolean invalidSpan(int value) {
        return value < 1 || value > 12;
    }

    private List<FormNodeDto> safeChildren(FormNodeDto node) {
        if (node.children() == null) {
            return List.of();
        }
        return node.children();
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
