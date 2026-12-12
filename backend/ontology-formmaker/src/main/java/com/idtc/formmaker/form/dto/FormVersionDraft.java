package com.idtc.formmaker.form.dto;

import com.idtc.formmaker.form.entity.FormStatus;
import java.time.Instant;
import java.util.List;

public record FormVersionDraft(
    Long id,
    int versionNumber,
    FormStatus status,
    String semanticModelChecksum,
    Instant createdAt,
    Instant updatedAt,
    Instant publishedAt,
    List<FormNodeDto> nodes
) {}
