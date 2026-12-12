package com.idtc.formmaker.form.dto;

import java.util.List;

public record FormIssue(
    String code,
    String severity,
    String message,
    String nodeKey,
    List<Object> dataPath,
    String propertyIri
) {
    public static FormIssue violation(String code, String message, String nodeKey, String propertyIri) {
        return new FormIssue(code, "VIOLATION", message, nodeKey, null, propertyIri);
    }
}
