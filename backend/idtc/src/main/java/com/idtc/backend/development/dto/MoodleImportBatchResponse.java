package com.idtc.backend.development.dto;

import com.idtc.backend.development.model.MoodleImportDatasetType;
import java.time.Instant;
import java.util.List;

public record MoodleImportBatchResponse(
    Long batchId,
    MoodleImportDatasetType datasetType,
    String fileName,
    String activityName,
    Instant importedAt,
    String importedBy,
    int rowCount,
    List<MoodleImportWarningResponse> warnings
) {
    public MoodleImportBatchResponse {
        if (warnings == null) {
            warnings = List.of();
        } else {
            warnings = List.copyOf(warnings);
        }
    }
}
