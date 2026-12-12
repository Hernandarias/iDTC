package com.idtc.formmaker.form.dto;

import com.idtc.formmaker.form.entity.FormOperation;
import java.util.List;

public record CompiledFormResponse(
    String formKey,
    Long formVersionId,
    String targetClassIri,
    FormOperation operation,
    String semanticModelChecksum,
    List<CompiledFormNode> nodes
) {}
