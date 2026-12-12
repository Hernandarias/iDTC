package com.idtc.backend.shared.api;

import com.idtc.formmaker.error.FormMakerException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.util.DisconnectedClientHelper;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final DisconnectedClientHelper DISCONNECTED_CLIENTS = new DisconnectedClientHelper(
        GlobalExceptionHandler.class.getName()
    );

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.getStatus()).body(
            new ApiError(exception.getCode(), exception.getMessage(), Map.of(), exception.getIssues())
        );
    }

    @ExceptionHandler(FormMakerException.class)
    public ResponseEntity<ApiError> handleFormMakerException(FormMakerException exception) {
        var issues = exception
            .getIssues()
            .stream()
            .map(issue ->
                new ApiErrorIssue(
                    issue.code(),
                    issue.severity(),
                    issue.message(),
                    issue.nodeKey(),
                    issue.dataPath(),
                    issue.propertyIri()
                )
            )
            .toList();
        return ResponseEntity.status(status(exception.getCategory())).body(
            new ApiError(exception.getCode(), exception.getMessage(), Map.of(), issues)
        );
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiError> handleBadCredentials() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
            new ApiError("AUTH_INVALID_CREDENTIALS", "Invalid credentials")
        );
    }

    @ExceptionHandler(DisabledException.class)
    public ResponseEntity<ApiError> handleDisabledUser() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
            new ApiError("AUTH_USER_INACTIVE", "The user is inactive")
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
            new ApiError("ACCESS_DENIED", "Access denied")
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception
            .getBindingResult()
            .getFieldErrors()
            .forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.badRequest().body(new ApiError("VALIDATION_ERROR", "Invalid request", fields));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableMessage() {
        return ResponseEntity.badRequest().body(new ApiError("VALIDATION_ERROR", "Invalid request"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleMaxUploadSize(HttpServletRequest request) {
        String path = request.getPathInfo();
        if (path == null) {
            path = request.getServletPath();
        }
        if (
            "POST".equals(request.getMethod()) && path.matches("/teacher/developments/[^/]+/moodle/imports")
        ) {
            return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(
                new ApiError("MOODLE_UPLOAD_TOO_LARGE", "La carga de Moodle supera el límite configurado.")
            );
        }
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(
            new ApiError("AI_SOURCE_FILE_TOO_LARGE", "El archivo supera el limite configurado")
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(
            new ApiError("VALIDATION_ERROR", "Los datos enviados no son válidos.")
        );
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ApiError> handleRuntime(RuntimeException exception) {
        org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class).error("Error inesperado", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
            new ApiError("INTERNAL_ERROR", "Error interno del servidor.")
        );
    }

    @ExceptionHandler(HttpMessageNotWritableException.class)
    public ResponseEntity<ApiError> handleResponseWriteFailure(
        HttpMessageNotWritableException exception,
        HttpServletResponse response
    ) {
        //spring considera atendida la respuesta al recibir ServletResponse y devolver null;
        if (DISCONNECTED_CLIENTS.checkAndLogClientDisconnectedException(exception)) {
            return null;
        }
        return handleRuntime(exception);
    }

    private HttpStatus status(FormMakerException.Category category) {
        return switch (category) {
            case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case UNPROCESSABLE_ENTITY -> HttpStatus.UNPROCESSABLE_CONTENT;
            case SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }
}
