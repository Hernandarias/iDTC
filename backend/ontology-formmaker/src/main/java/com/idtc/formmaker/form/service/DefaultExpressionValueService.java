package com.idtc.formmaker.form.service;

import com.idtc.formmaker.form.dto.FormDefaultExpression;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class DefaultExpressionValueService {

    private static final Set<String> REACTIVE_KINDS = Set.of("FIELD", "NUMERIC_OPERATION", "DATE_OPERATION");

    private final SemanticModelRegistry semanticModel;
    private final Clock clock;

    public DefaultExpressionValueService(SemanticModelRegistry semanticModel, Clock clock) {
        this.semanticModel = semanticModel;
        this.clock = clock;
    }

    public boolean isReactive(FormDefaultExpression expression) {
        if (expression == null || expression.kind() == null) {
            return false;
        }
        String kind = expression.kind().trim().toUpperCase(Locale.ROOT);
        if (!REACTIVE_KINDS.contains(kind)) {
            return false;
        }
        if (!"DATE_OPERATION".equals(kind)) {
            return true;
        }
        return (
            "FIELD".equalsIgnoreCase(expression.dateSource()) ||
            "FIELD".equalsIgnoreCase(expression.amountMode())
        );
    }

    public List<SemanticValueSubmission> resolveReactive(
        String contextClassIri,
        FormNodeDto node,
        SemanticResourceSubmission resource,
        List<FormNodeDto> scope
    ) {
        if (
            node == null ||
            node.type() != FormNodeType.PROPERTY ||
            node.propertyIri() == null ||
            !isReactive(node.defaultExpression())
        ) {
            return List.of();
        }
        Map<String, FormNodeDto> fields = directFields(scope);
        Object value = evaluate(contextClassIri, node, resource, fields, new LinkedHashSet<>());
        if (value == null) {
            return List.of();
        }
        return List.of(SemanticValueSubmission.ofLiteral(value));
    }

    private Object evaluate(
        String contextClassIri,
        FormNodeDto node,
        SemanticResourceSubmission resource,
        Map<String, FormNodeDto> fields,
        Set<String> visiting
    ) {
        FormDefaultExpression expression = node.defaultExpression();
        if (expression == null || node.propertyIri() == null || !visiting.add(node.propertyIri())) {
            return null;
        }
        try {
            String kind = expression.kind().trim().toUpperCase(Locale.ROOT);
            return switch (kind) {
                case "FIELD" -> sourceLiteral(
                    contextClassIri,
                    expression.sourcePropertyIri(),
                    resource,
                    fields,
                    visiting
                );
                case "NUMERIC_OPERATION" -> numericValue(
                    contextClassIri,
                    node,
                    expression,
                    resource,
                    fields,
                    visiting
                );
                case "DATE_OPERATION" -> dateValue(
                    contextClassIri,
                    node,
                    expression,
                    resource,
                    fields,
                    visiting
                );
                default -> null;
            };
        } finally {
            visiting.remove(node.propertyIri());
        }
    }

    private Object numericValue(
        String contextClassIri,
        FormNodeDto node,
        FormDefaultExpression expression,
        SemanticResourceSubmission resource,
        Map<String, FormNodeDto> fields,
        Set<String> visiting
    ) {
        BigDecimal source = decimal(
            sourceLiteral(contextClassIri, expression.sourcePropertyIri(), resource, fields, visiting)
        );
        BigDecimal operand = expression.operandValue();
        if ("FIELD".equalsIgnoreCase(expression.operandMode())) {
            operand = decimal(
                sourceLiteral(contextClassIri, expression.operandPropertyIri(), resource, fields, visiting)
            );
        }
        if (source == null || operand == null || expression.operator() == null) {
            return null;
        }
        BigDecimal result;
        switch (expression.operator().trim().toUpperCase(Locale.ROOT)) {
            case "ADD" -> result = source.add(operand);
            case "SUBTRACT" -> result = source.subtract(operand);
            case "MULTIPLY" -> result = source.multiply(operand);
            case "DIVIDE" -> {
                if (operand.compareTo(BigDecimal.ZERO) == 0) {
                    return null;
                }
                result = source.divide(operand, MathContext.DECIMAL128);
            }
            default -> {
                return null;
            }
        }
        result = round(result, expression.roundingMode());
        SemanticPropertyDescriptor target = semanticModel
            .property(contextClassIri, node.propertyIri(), "en")
            .orElse(null);
        if (target != null && integerDatatype(target.datatype())) {
            try {
                BigInteger integer = result.stripTrailingZeros().toBigIntegerExact();
                String datatype = target.datatype().toLowerCase(Locale.ROOT);
                if (datatype.endsWith("#int")) {
                    return integer.intValueExact();
                }
                if (datatype.endsWith("#long")) {
                    return integer.longValueExact();
                }
                return integer;
            } catch (ArithmeticException exception) {
                return null;
            }
        }
        return result.stripTrailingZeros();
    }

    private BigDecimal round(BigDecimal value, String mode) {
        if (mode == null || mode.isBlank() || "NONE".equalsIgnoreCase(mode)) {
            return value;
        }
        RoundingMode roundingMode = switch (mode.trim().toUpperCase(Locale.ROOT)) {
            case "CEILING" -> RoundingMode.CEILING;
            case "FLOOR" -> RoundingMode.FLOOR;
            case "HALF_UP" -> RoundingMode.HALF_UP;
            case "DOWN" -> RoundingMode.DOWN;
            default -> null;
        };
        if (roundingMode == null) {
            return value;
        }
        return value.setScale(0, roundingMode);
    }

    private Object dateValue(
        String contextClassIri,
        FormNodeDto node,
        FormDefaultExpression expression,
        SemanticResourceSubmission resource,
        Map<String, FormNodeDto> fields,
        Set<String> visiting
    ) {
        OffsetDateTime source;
        if ("CURRENT".equalsIgnoreCase(expression.dateSource())) {
            source = OffsetDateTime.now(clock);
        } else {
            source = date(
                sourceLiteral(contextClassIri, expression.sourcePropertyIri(), resource, fields, visiting)
            );
        }
        BigDecimal amount = expression.amountValue();
        if ("FIELD".equalsIgnoreCase(expression.amountMode())) {
            amount = decimal(
                sourceLiteral(contextClassIri, expression.amountPropertyIri(), resource, fields, visiting)
            );
        }
        if (
            source == null || amount == null || expression.operator() == null || expression.dateUnit() == null
        ) {
            return null;
        }
        int signedAmount;
        try {
            signedAmount = amount.intValueExact();
        } catch (ArithmeticException exception) {
            return null;
        }
        if ("SUBTRACT".equalsIgnoreCase(expression.operator())) {
            signedAmount = -signedAmount;
        } else if (!"ADD".equalsIgnoreCase(expression.operator())) {
            return null;
        }
        OffsetDateTime result = addDateAmount(source, signedAmount, expression.dateUnit());
        if (result == null) {
            return null;
        }
        SemanticPropertyDescriptor target = semanticModel
            .property(contextClassIri, node.propertyIri(), "en")
            .orElse(null);
        if (
            target != null &&
            target.datatype() != null &&
            target.datatype().toLowerCase(Locale.ROOT).endsWith("#date")
        ) {
            return result.toLocalDate().toString();
        }
        return result.toString();
    }

    private OffsetDateTime addDateAmount(OffsetDateTime source, int amount, String unit) {
        return switch (unit.trim().toUpperCase(Locale.ROOT)) {
            case "MINUTES" -> source.plus(amount, ChronoUnit.MINUTES);
            case "HOURS" -> source.plus(amount, ChronoUnit.HOURS);
            case "DAYS" -> source.plus(amount, ChronoUnit.DAYS);
            case "WEEKS" -> source.plus(amount, ChronoUnit.WEEKS);
            case "MONTHS" -> source.plus(amount, ChronoUnit.MONTHS);
            case "YEARS" -> source.plus(amount, ChronoUnit.YEARS);
            default -> null;
        };
    }

    private Object sourceLiteral(
        String contextClassIri,
        String propertyIri,
        SemanticResourceSubmission resource,
        Map<String, FormNodeDto> fields,
        Set<String> visiting
    ) {
        if (propertyIri == null) {
            return null;
        }
        FormNodeDto sourceNode = fields.get(propertyIri);
        if (
            sourceNode != null &&
            Boolean.TRUE.equals(sourceNode.readOnly()) &&
            isReactive(sourceNode.defaultExpression())
        ) {
            return evaluate(contextClassIri, sourceNode, resource, fields, visiting);
        }
        for (SemanticValueSubmission value : resource.properties().getOrDefault(propertyIri, List.of())) {
            if (value != null && value.kind() == SemanticValueKind.LITERAL) {
                return value.literal();
            }
        }
        return null;
    }

    private BigDecimal decimal(Object value) {
        if (!(value instanceof Number) && !(value instanceof String)) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private OffsetDateTime date(Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            if (text.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return LocalDate.parse(text).atStartOfDay().atOffset(ZoneOffset.UTC);
            }
            return OffsetDateTime.parse(text);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private boolean integerDatatype(String datatype) {
        if (datatype == null) {
            return false;
        }
        String value = datatype.toLowerCase(Locale.ROOT);
        return (
            value.endsWith("#integer") ||
            value.endsWith("#int") ||
            value.endsWith("#long") ||
            value.endsWith("#nonnegativeinteger") ||
            value.endsWith("#positiveinteger")
        );
    }

    private Map<String, FormNodeDto> directFields(List<FormNodeDto> nodes) {
        Map<String, FormNodeDto> result = new LinkedHashMap<>();
        collectDirectFields(nodes, result);
        return result;
    }

    private void collectDirectFields(List<FormNodeDto> nodes, Map<String, FormNodeDto> result) {
        if (nodes == null) {
            return;
        }
        for (FormNodeDto node : nodes) {
            if (node == null) {
                continue;
            }
            if (
                (node.type() == FormNodeType.PROPERTY || node.type() == FormNodeType.RELATION) &&
                node.propertyIri() != null
            ) {
                result.putIfAbsent(node.propertyIri(), node);
                continue;
            }
            collectDirectFields(node.children(), result);
        }
    }
}
