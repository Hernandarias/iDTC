package com.idtc.formmaker.form.dto;

import java.math.BigDecimal;

public record FormDefaultExpression(
    String kind,
    String sourcePropertyIri,
    String operator,
    String operandMode,
    BigDecimal operandValue,
    String operandPropertyIri,
    String dateSource,
    String dateUnit,
    String amountMode,
    BigDecimal amountValue,
    String amountPropertyIri,
    String roundingMode
) {}
