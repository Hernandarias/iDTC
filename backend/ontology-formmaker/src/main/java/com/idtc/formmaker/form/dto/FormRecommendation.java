package com.idtc.formmaker.form.dto;

public record FormRecommendation(
    String strategy,
    String targetClassIri,
    Boolean autoApply,
    Boolean allowManualOverride
) {}
