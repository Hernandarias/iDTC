package com.idtc.formmaker.spi;

import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import java.util.Map;

public record SystemManagedFieldContext(
    String contextClassIri,
    SemanticPropertyDescriptor property,
    FormNodeDto node,
    String resourceId,
    Map<String, Object> attributes
) {
    public SystemManagedFieldContext {
        if (attributes == null) {
            attributes = Map.of();
        } else {
            attributes = Map.copyOf(attributes);
        }
    }
}
