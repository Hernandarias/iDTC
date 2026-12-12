package com.idtc.formmaker.form.dto;

import com.idtc.formmaker.semantic.model.SemanticClassDescriptor;
import java.util.List;

public record SemanticRootResponse(List<SemanticClassDescriptor> roots) {}
