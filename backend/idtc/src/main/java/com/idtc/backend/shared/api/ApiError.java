package com.idtc.backend.shared.api;

import java.util.List;
import java.util.Map;

public record ApiError(
    String code,
    String message,
    Map<String, String> fieldErrors,
    List<ApiErrorIssue> issues
) {
    public ApiError {
        if (fieldErrors == null) {
            fieldErrors = Map.of();
        } else {
            fieldErrors = Map.copyOf(fieldErrors);
        }
        if (issues == null) {
            issues = List.of();
        } else {
            issues = List.copyOf(issues);
        }
    }

    public ApiError(String code, String message) {
        this(code, message, Map.of(), List.of());
    }

    public ApiError(String code, String message, Map<String, String> fieldErrors) {
        this(code, message, fieldErrors, List.of());
    }
}
