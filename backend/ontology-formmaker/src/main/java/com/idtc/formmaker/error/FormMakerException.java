package com.idtc.formmaker.error;

import com.idtc.formmaker.form.dto.FormIssue;
import java.util.List;

public class FormMakerException extends RuntimeException {

    private final Category category;
    private final String code;
    private final List<FormIssue> issues;

    public FormMakerException(Category category, String code, String message) {
        this(category, code, message, List.of());
    }

    public FormMakerException(Category category, String code, String message, List<FormIssue> issues) {
        super(message);
        this.category = category;
        this.code = code;
        if (issues == null) {
            this.issues = List.of();
        } else {
            this.issues = List.copyOf(issues);
        }
    }

    public Category getCategory() {
        return category;
    }

    public String getCode() {
        return code;
    }

    public List<FormIssue> getIssues() {
        return issues;
    }

    public enum Category {
        BAD_REQUEST,
        NOT_FOUND,
        CONFLICT,
        UNPROCESSABLE_ENTITY,
        SERVICE_UNAVAILABLE,
    }
}
