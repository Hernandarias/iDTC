package com.idtc.backend.shared.api;

import java.util.List;

public record ApiErrorIssue(
    String code,
    String severity,
    String message,
    String nodeKey,
    List<Object> dataPath,
    String propertyIri
) {
    public ApiErrorIssue {
        if (dataPath == null) {
            dataPath = List.of();
        } else {
            dataPath = List.copyOf(dataPath);
        }
    }
}
