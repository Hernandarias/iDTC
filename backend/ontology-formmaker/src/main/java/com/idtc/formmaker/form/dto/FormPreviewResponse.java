package com.idtc.formmaker.form.dto;

import java.util.List;

public record FormPreviewResponse(CompiledFormResponse form, List<FormIssue> issues) {}
