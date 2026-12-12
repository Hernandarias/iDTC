package com.idtc.formmaker.form.dto;

import com.idtc.formmaker.form.entity.FormOperation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record FormDefinitionCreateRequest(
    @NotBlank @Size(max = 100) String formKey,
    @NotBlank @Size(max = 160) String name,
    @NotBlank @Size(max = 500) String targetClassIri,
    @NotNull FormOperation operation,
    List<@Valid FormNodeDto> nodes
) {
    public FormDefinitionCreateRequest {
        if (nodes == null) {
            nodes = List.of();
        } else {
            nodes = List.copyOf(nodes);
        }
    }
}
