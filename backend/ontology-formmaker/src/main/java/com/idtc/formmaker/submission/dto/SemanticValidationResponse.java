package com.idtc.formmaker.submission.dto;

import java.util.List;

public record SemanticValidationResponse(String semanticRelease, boolean publishable, List<Result> results) {
    public record Result(
        String severity,
        String message,
        String path,
        String focusNode,
        String nodeKey,
        List<Object> dataPath
    ) {}
}
