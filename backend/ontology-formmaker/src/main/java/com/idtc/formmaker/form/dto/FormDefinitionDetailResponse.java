package com.idtc.formmaker.form.dto;

import com.idtc.formmaker.form.entity.FormOperation;
import java.time.Instant;

public record FormDefinitionDetailResponse(
    Long id,
    String formKey,
    String name,
    String targetClassIri,
    FormOperation operation,
    Long activeVersionId,
    Integer activeVersionNumber,
    FormVersionMetadata activeVersion,
    FormVersionDraft draftVersion,
    boolean hasDraft,
    Instant updatedAt
) {}
