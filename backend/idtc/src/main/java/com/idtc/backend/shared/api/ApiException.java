package com.idtc.backend.shared.api;

import java.util.List;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final List<ApiErrorIssue> issues;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, List.of());
    }

    public ApiException(HttpStatus status, String code, String message, List<ApiErrorIssue> issues) {
        super(message);
        this.status = status;
        this.code = code;
        if (issues == null) {
            this.issues = List.of();
        } else {
            this.issues = List.copyOf(issues);
        }
    }
}
