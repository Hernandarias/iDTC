package com.idtc.backend.ai.dto;

import java.util.List;

public record SourceDetailResponse(SourceResponse source, List<SourceRevisionResponse> revisions) {
    public SourceDetailResponse {
        revisions = List.copyOf(revisions);
    }
}
